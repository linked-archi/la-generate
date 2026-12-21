package archi.linked.generate

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.InputStream
import java.time.LocalDate

/** A typed projection of a saved version 1 document. No model, templates or query evaluation required.
 * IDs identify the recorded request and its slots, independent of the file path or display text. */
internal data class RecordedRun(
    val id: String, val state: String, val sections: List<Section>, val gaps: List<Gap>, val diagnostics: List<Diagnostic>,
    /** The build that wrote the document, where it says. Earlier documents do not. */
    val generator: String? = null
) {
    val questions get() = sections.sumOf { section -> section.results.count { it.question != null } }
    val unavailable get() = sections.sumOf { section -> section.results.count { it.status == AnswerStatus.NOT_ASKED } }
    /** Of those, the questions that no review asks. They do not make the document a draft. */
    val excluded get() = diagnostics.count { it.excluded }

    data class Section(val id: String, val key: String, val order: Int, val results: List<Result>)
    data class Result(
        val id: String, val table: Table, val question: String? = null, val queryDigest: String? = null,
        val status: AnswerStatus? = null, val reason: String? = null, val truncated: Boolean = false
    )
}

/**
 * A saved document with what its layouts show: the same run, the text of its answers as they were
 * named when the questions were asked, and the locks that say which assets it was made from.
 * Enough to write it in another format without the model.
 */
internal class SavedResult(
    val run: RecordedRun, val section: Int?, val template: String, val manifests: List<String>,
    val inventory: String, val assets: Map<String, String>, val context: RenderContext,
    private val model: String, private val modelDigest: String, private val review: Review?,
    /** The organization's modules the run read. Rendering needs each of them with the same digest. */
    val modules: List<RecordedModule> = emptyList()
) {
    val policy = if (review == null) "whole-model" else "review-v1"

    /** The questions the run asked, and the digests of the inline SELECTs it ran: what a review's
     * approvals had to allow. */
    val asked get() = run.sections.flatMap { it.results }
        .filter { it.status != AnswerStatus.NOT_ASKED }.mapNotNull { it.question }
    val selects get() = run.sections.flatMap { it.results }.mapNotNull { it.queryDigest }

    fun facts(renderer: String, approvals: List<String> = emptyList()) = IssueFacts(run.state, section, model,
        modelDigest, template, review, run.gaps, run.id, inventory, run.generator,
        renderer.takeIf { it != run.generator }, run.excluded, modules, approvals)
}

/** Read the document itself. A CLI receipt, error, or later major version is not a document.
 * This checks consistency, not authenticity. A caller still needs to verify the artifact checksum. */
internal object DocumentReader {
    private val json = ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
    private val sha = Regex("[a-f0-9]{64}")
    private val build = Regex("\\S+( \\S+)*")

    private fun JsonNode.text(name: String) = requireNotNull(required(name).textValue()) { "Expected $name." }
    private fun JsonNode.number(name: String) = required(name).also { require(it.isInt) }.intValue()
    private fun JsonNode.flag(name: String) = required(name).also { require(it.isBoolean) }.booleanValue()
    private fun JsonNode.hash(name: String) = text(name).also { require(sha.matches(it)) { "Invalid $name." } }
    private fun JsonNode.items(name: String) = required(name).also { require(it.isArray) { "Expected a list in $name." } }
    private fun JsonNode.entries(name: String) = required(name).also { require(it.isObject) { "Expected a map in $name." } }
    private fun JsonNode.keys() = properties().map { it.key }.toSet()
    private fun JsonNode.strings() = properties().associate { it.key to requireNotNull(it.value.textValue()) }
    private fun JsonNode.texts(name: String) = items(name).map { requireNotNull(it.textValue()) { "Expected text in $name." } }
    private fun JsonNode.textOrNull(name: String) = get(name)?.takeUnless { it.isNull }?.let {
        requireNotNull(it.textValue()) { "Expected text in $name." }
    }
    private fun JsonNode.grid(name: String, width: Int) = items(name).map { row ->
        require(row.isArray && row.size() == width) { "Row width differs from the columns in $name." }
        row.map { requireNotNull(it.textValue()) { "Expected text in $name." } }
    }
    private fun JsonNode.term() = Term(text("iri"), text("label"), text("curie"))

    // Earlier v1 documents omitted IDs. An explicitly supplied value must match the plan.
    private fun JsonNode.verifyId(name: String, expected: String?) {
        if (has(name)) require(expected != null && get(name).textValue() == expected) {
            "The supplied $name does not match the recorded request."
        }
    }

    fun read(bytes: ByteArray): RecordedRun = read(json.readTree(bytes))

    private fun read(document: JsonNode): RecordedRun {
        require(document.isObject && document.number("version") == 1 && document.text("format") == "json") {
            "Expected a version 1 JSON document."
        }
        val state = document.text("state")
        require(state in setOf("complete", "partial")) { "Expected a generated document." }
        val inspection = document.entries("inspection")
        require(inspection.number("version") == 1)
        val template = requireNotNull(inspection.items("templates").singleOrNull()) { "Expected one template." }
        val context = document.entries("context")
        val plan = template.items("sections")
        val sections = context.items("sections")
        val excerpt = if (document.required("section").isNull) null else document.number("section")
        require(!plan.isEmpty && plan.size() == sections.size()) { "Missing section." }
        if (excerpt != null) require(plan.singleOrNull()?.number("order") == excerpt) { "Wrong excerpt." }

        val answers = context.entries("answers")
        val columns = context.entries("queryColumns")
        val terms = context.entries("queryTerms")
        val data = context.entries("data")
        val keys = plan.map { it.text("key") }
        val inline = plan.filterNot { it.required("queryDigest").isNull }.map { it.text("key") }.toSet()
        require(keys.distinct().size == keys.size && answers.keys() == keys.toSet() - inline &&
            listOf(columns, terms, data).all { it.keys() == inline }) { "Result keys differ from the section plan." }

        val loaded = plan.mapIndexed { index, step ->
            val key = step.text("key")
            val order = step.number("order")
            require(order == sections[index].number("order") && key == sections[index].text("resultKey")) {
                "Wrong section or order."
            }
            val sectionId = DocumentIds.section(template.text("iri"), key)
            step.verifyId("sectionId", sectionId)
            sections[index].verifyId("sectionId", sectionId)
            val questions = step.items("questions")
            val digest = if (key in inline) step.hash("queryDigest") else null
            val inlineId = digest?.let { DocumentIds.inline(sectionId, it) }
            step.verifyId("occurrenceId", inlineId)
            sections[index].verifyId("occurrenceId", inlineId)
            val results = if (inlineId != null) {
                require(questions.isEmpty) { "Ambiguous section." }
                val table = readTable(columns[key], terms[key])
                require(data.items(key).size() == table.rows.size)
                listOf(RecordedRun.Result(inlineId, table, queryDigest = digest))
            } else {
                val rows = answers[key].items("questions")
                require(questions.size() == rows.size()) { "Missing question occurrence." }
                rows.mapIndexed { position, answer ->
                    val question = answer.entries("question").text("iri")
                    require(question == questions[position].textValue()) { "Wrong question or order." }
                    val occurrence = DocumentIds.question(sectionId, position, question)
                    answer.verifyId("occurrenceId", occurrence)
                    readAnswer(answer, occurrence, question)
                }
            }
            RecordedRun.Section(sectionId, key, order, results)
        }
        require(loaded.zipWithNext().all { (a, b) -> a.order < b.order })
        val results = loaded.flatMap { it.results }
        val unavailable = results.count { it.status == AnswerStatus.NOT_ASKED }
        require(document.number("questions") == results.count { it.question != null } &&
            document.number("unavailable") == unavailable) { "Question counts differ from the recorded answers." }
        val gaps = template.items("gaps").map { gap ->
            require(gap.text("state") == "incomplete" && (!gap.has("draftEligible") || gap.flag("draftEligible"))) {
                "A blocking gap cannot produce a document."
            }
            Gap("incomplete", gap.text("code"), gap.text("message"),
                if (gap.path("section").isNull || !gap.has("section")) null else gap.number("section"))
        }
        val diagnostics = readDiagnostics(template, loaded, gaps)
        val incomplete = diagnostics.any { !it.excluded }
        require(template.text("readiness") == if (incomplete) "incomplete" else "ready")
        val declared = diagnostics.filter { it.excluded }.map { it.occurrenceId }.toSet()
        val partial = incomplete || results.any {
            (it.status == AnswerStatus.NOT_ASKED && it.id !in declared) || it.truncated
        }
        require((state == "partial") == partial) { "Document state disagrees with its evidence." }
        val runId = requestId(document, inspection, template, context, excerpt, loaded)
        document.verifyId("runId", runId)
        val generator = document.get("generator")?.let { name ->
            requireNotNull(name.textValue()?.takeIf { it.length <= 100 && build.matches(it) }) { "Invalid generator." }
        }
        return RecordedRun(runId, state, loaded, gaps, diagnostics, generator)
    }

    /** The document with the text its layouts show. Every check of [read] applies, and the text
     * has to fit the typed result: one displayed row for each typed row, cells for each column,
     * and a status line that agrees with the state. A view carries no image: a model command
     * never embeds one. */
    fun saved(input: InputStream): SavedResult {
        val document = json.readTree(input)
        val run = read(document)
        val inspection = document.entries("inspection")
        val scope = inspection.entries("scope")
        val review = if (scope.flag("wholeModel")) null else scope.entries("selected").let { selected ->
            // Shown in the issue block. The catalogues and the edges behind the roles are not.
            Review(selected.text("project"), selected.text("cycle"), selected.text("owner"), selected.text("approver"),
                selected.textOrNull("changeCatalog").orEmpty(), selected.textOrNull("contextCatalog"),
                selected.texts("change"), selected.texts("context"), selected.texts("views"),
                selected.hash("membershipHash"), selected.hash("evidenceHash"), emptyList())
        }
        val context = document.entries("context")
        val meta = context.entries("meta")
        val status = if (run.state == "partial") "Partial draft" else "Complete"
        require(meta.text("status") == status && meta.flag("review") == (review != null)) {
            "Document metadata disagrees with its state."
        }
        LocalDate.parse(meta.text("date"))
        val shown = buildMap<String, Any?> {
            put("title", meta.text("title"))
            put("description", meta.textOrNull("description"))
            put("date", meta.text("date"))
            put("version", meta.text("version"))
            put("status", status)
            put("review", review != null)
            meta.textOrNull("author")?.let { put("author", it) }
            if (meta.has("model")) put("model", meta.entries("model").term().toMap())
            if (meta.has("parameters")) put("parameters", meta.items("parameters").map {
                it.term().toMap() + mapOf("name" to it.text("name"), "variable" to it.text("variable"))
            })
        }
        val sections = context.items("sections")
        val answers = context.entries("answers")
        val columns = context.entries("queryColumns")
        val data = context.entries("data")
        val shownAnswers = linkedMapOf<String, SectionAnswers>()
        val shownColumns = linkedMapOf<String, List<String>>()
        val shownRows = linkedMapOf<String, List<Map<String, String?>>>()
        val metadata = run.sections.mapIndexed { index, section ->
            val inline = section.results.singleOrNull()?.takeIf { it.queryDigest != null }
            if (inline != null) {
                val names = columns.texts(section.key)
                shownColumns[section.key] = names
                shownRows[section.key] = data.items(section.key).map { row ->
                    require(row.isObject && names.containsAll(row.keys())) { "Unknown column in ${section.key}." }
                    row.properties().associate { (name, _) -> name to row.textOrNull(name) }
                }
            } else {
                val shownSection = answers.entries(section.key)
                val views = shownSection.items("views").map { view ->
                    require(view.path("image").isNull) { "A saved view cannot embed an image." }
                    ViewSummary(view.entries("view").term(), null, view.items("elements").map { it.term() },
                        view.number("relationshipCount"))
                }
                val questions = shownSection.items("questions")
                shownAnswers[section.key] = SectionAnswers(
                    shownSection.get("viewpoint")?.takeUnless { it.isNull }?.term(),
                    shownSection.items("concerns").map { it.term() }, views,
                    section.results.mapIndexed { position, result -> shown(questions[position], result) })
            }
            val entry = sections[index]
            SectionMeta(section.order, entry.text("title"), entry.textOrNull("description"), section.key,
                entry.textOrNull("renderer"), section.id, inline?.id)
        }
        return SavedResult(run, if (document.required("section").isNull) null else document.number("section"),
            inspection.items("templates").single().text("iri").also { iri(it) },
            inspection.texts("manifests").onEach { iri(it) },
            inspection.hash("inventory"), inspection.entries("assets").strings(),
            RenderContext(shown, metadata, shownRows, shownAnswers, shownColumns),
            inspection.text("model"), inspection.hash("modelDigest"), review,
            modules(inspection, inspection.entries("assets").strings()))
    }

    /** The answer as its layout shows it. The typed cells were read with the run and stay there. */
    private fun shown(answer: JsonNode, result: RecordedRun.Result): Answer {
        val columns = answer.texts("columns")
        val displayColumns = answer.texts("displayColumns")
        val rows = answer.grid("rows", columns.size)
        val displayRows = answer.grid("displayRows", displayColumns.size)
        require(rows.size == result.table.rows.size && displayRows.size == rows.size) {
            "Displayed rows differ from the typed result."
        }
        val limit = if (answer.required("limit").isNull) null else answer.number("limit")
        require(!result.truncated || limit != null) { "A truncated answer needs its limit." }
        return Answer(
            question = answer.entries("question").term(), identifier = answer.textOrNull("identifier"),
            description = answer.textOrNull("description"), answers = answer.textOrNull("answers"),
            doesNotProve = answer.textOrNull("doesNotProve"), isFinding = answer.flag("isFinding"),
            severity = answer.textOrNull("severity"), resultKey = answer.textOrNull("resultKey"),
            concerns = answer.items("concerns").map { it.term() }, status = requireNotNull(result.status),
            reason = result.reason, columns = columns, rows = rows, displayColumns = displayColumns,
            displayRows = displayRows, limit = limit, truncated = result.truncated,
            repeated = answer.flag("repeated"), occurrenceId = result.id)
    }

    /** Earlier files have only gap and question lists. Derive their locations without
     * consulting current policy. If diagnostics are supplied, verify them against the file.
     * A restricted question is a declared exclusion where the file says so. An earlier file
     * calls it incomplete, and its document stays the draft it was written as. */
    private fun readDiagnostics(template: JsonNode, plan: List<RecordedRun.Section>, gaps: List<Gap>): List<Diagnostic> {
        val unavailable = template.items("unavailableQuestions").map { requireNotNull(it.textValue()) }
        val supplied = if (template.has("diagnostics")) template.items("diagnostics") else null
        val expected = gaps.map { gap ->
            val section = gap.section?.let { order -> requireNotNull(plan.find { it.order == order }) }
            Diagnostic(gap, section?.id, section?.results?.singleOrNull()?.takeIf { it.queryDigest != null }?.id)
        }.toMutableList()
        val found = linkedSetOf<String>()
        for (section in plan) for (result in section.results) {
            val question = result.question ?: continue
            if (question !in unavailable) continue
            require(result.status == AnswerStatus.NOT_ASKED) { "A restricted question has a result." }
            found.add(question)
            val state = supplied?.get(expected.size)?.get("state")?.textValue().takeIf { it == Gap.EXCLUDED } ?: "incomplete"
            expected.add(Diagnostic(Gap(state, "query-policy", requireNotNull(result.reason), section.order),
                section.id, result.id, question))
        }
        require(found.toList() == unavailable) { "Unavailable questions differ from the section plan." }
        if (supplied != null) {
            require(supplied.size() == expected.size)
            for ((index, diagnostic) in expected.withIndex()) {
                val item = supplied[index]
                val fields = json.valueToTree<JsonNode>(diagnostic)
                require(fields.properties().all { (key, value) -> item.get(key) == value } &&
                    listOf("sectionId", "occurrenceId", "question").all { item.get(it) == fields.get(it) }) {
                    "Diagnostic differs from the recorded evidence."
                }
            }
        }
        return expected
    }

    private fun readAnswer(answer: JsonNode, id: String, question: String): RecordedRun.Result {
        val status = requireNotNull(AnswerStatus.entries.singleOrNull { it.code() == answer.text("status") })
        val table = readTable(answer.items("columns"), answer.items("terms"))
        val reason = if (answer.required("reason").isNull) null else answer.text("reason")
        val finding = answer.flag("isFinding")
        require(answer.items("rows").size() == table.rows.size)
        require(when (status) {
            AnswerStatus.ANSWERED -> table.rows.isNotEmpty()
            AnswerStatus.EMPTY -> !finding && table.rows.isEmpty()
            AnswerStatus.NONE_FOUND -> finding && table.rows.isEmpty()
            AnswerStatus.NOT_ASKED -> !reason.isNullOrBlank() && table.rows.isEmpty()
        }) { "Answer status disagrees with the result." }
        return RecordedRun.Result(id, table, question, status = status, reason = reason,
            truncated = answer.flag("truncated"))
    }

    private fun requestId(
        document: JsonNode, inspection: JsonNode, template: JsonNode, context: JsonNode,
        excerpt: Int?, sections: List<RecordedRun.Section>
    ): String {
        val policy = document.text("policy")
        val scope = inspection.entries("scope")
        val whole = scope.flag("wholeModel")
        require(policy == if (whole) "whole-model" else "review-v1")
        require(scope.items("choices").isEmpty && scope.items("overlaps").isEmpty)
        val index = if (scope.required("indexDigest").isNull) null else scope.hash("indexDigest")
        val selection = if (whole) {
            require(scope.required("selected").isNull)
            null
        } else {
            require(index != null)
            val review = scope.entries("selected")
            listOf(review.text("project"), review.text("cycle"), review.hash("membershipHash"), review.hash("evidenceHash"))
        }
        val meta = context.entries("meta")
        val bindings = inspection.entries("bindings").strings()
        val assets = inspection.entries("assets").strings()
        require(assets.isNotEmpty() && assets.values.all(sha::matches)) { "Invalid asset lock." }
        require(bindings["model"] == inspection.text("model")) { "Model binding disagrees with the lock." }
        val modules = modules(inspection, assets)
        return DocumentIds.run(
            format = "json", policy = policy, excerpt = excerpt,
            modelDigest = inspection.hash("modelDigest"), bindings = bindings, indexDigest = index, review = selection,
            manifests = inspection.items("manifests").map { requireNotNull(it.textValue()) },
            explicitManifest = inspection.flag("explicitManifest"), inventory = inspection.hash("inventory"),
            revisions = inspection.entries("revisions").strings(), assets = assets, template = template.text("iri"),
            plan = sections.map { section -> section.id to section.results.map { it.id } },
            date = meta.text("date"), author = if (meta.has("author")) meta.text("author") else null,
            documentVersion = meta.text("version"), modules = modules
        )
    }

    /** The modules a run read, in the order of their ids. A run that read none does not name the
     * field. They are the modules whose files the asset lock holds, no more and no fewer. */
    private fun modules(inspection: JsonNode, assets: Map<String, String>): List<RecordedModule> {
        val modules = if (!inspection.has("modules")) emptyList() else inspection.items("modules").map { module ->
            require(module.isObject && module.keys() == setOf("id", "version", "sha256")) { "Invalid module." }
            RecordedModule(module.text("id").also { require(Module.NAME.matches(it)) { "Invalid module id." } },
                module.text("version").also { require(Module.VERSION.matches(it)) { "Invalid module version." } },
                module.hash("sha256"))
        }.also { require(it.isNotEmpty()) { "Expected a module in modules." } }
        val ids = modules.map { it.id }
        require(ids == ids.distinct().sorted()) { "Expected each module once, in the order of their ids." }
        val read = assets.keys.filter { it.startsWith("modules/") }
            .map { it.removePrefix("modules/").substringBefore('/') }.toSortedSet()
        require(read == ids.toSortedSet()) { "The modules differ from the files the run read." }
        return modules
    }
}
