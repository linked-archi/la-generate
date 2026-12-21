package archi.linked.generate

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import java.time.LocalDate
import java.io.StringWriter
import java.io.Writer

/** Stable output for integrations. The inspection is the exact selection and input lock used here. */
internal data class DocumentRun(
    val state: String, val format: String, val section: Int?, val inspection: InspectionReport,
    val context: RenderContext, val version: Int = 1,
    /** Whose approvals let a review ask its questions, where a module's did. In the receipt and the
     * issue block, not in the result: rendering it works them out again from the same modules. */
    @get:JsonIgnore val approvals: List<String> = emptyList()
) {
    val policy = if (inspection.scope.wholeModel) "whole-model" else "review-v1"
    val unavailable = context.answers.values.flatMap { it.questions }.count { it.status == AnswerStatus.NOT_ASKED }
    val questions = context.answers.values.sumOf { it.questions.size }
    val runId = with(inspection) {
        val template = templates.single()
        DocumentIds.run(
            format = format, policy = policy, excerpt = section,
            modelDigest = modelDigest, bindings = bindings, indexDigest = scope.indexDigest,
            review = scope.selected?.let { listOf(it.project, it.cycle, it.membershipHash, it.evidenceHash) },
            manifests = manifests, explicitManifest = explicitManifest, inventory = inventory,
            revisions = revisions, assets = assets, template = template.iri,
            plan = template.sections.map { it.sectionId to it.occurrences },
            date = context.meta.getValue("date") as String, author = context.meta["author"] as String?,
            documentVersion = context.meta.getValue("version") as String, modules = modules
        )
    }

    /** The build that asked the questions. It is no part of the request: another build can repeat it. */
    val generator = GENERATOR

    fun facts() = with(inspection) {
        val template = templates.single()
        IssueFacts(state, section, model, modelDigest, template.iri, scope.selected, template.gaps, runId, inventory,
            generator, excluded = template.exclusions.size, modules = modules, approvals = approvals)
    }
}

/** How a build names itself in a result and in an issued document. */
internal const val GENERATOR = "la-generate $VERSION"

/**
 * What every issue states about itself, whichever layout renders the body and whether the run
 * that asked the questions writes it or a later one writes it from the saved result: the
 * selection, the locks a rerun needs and who produced it. [renderer] is the build that wrote the
 * document, where it is not the one that asked. [excluded] counts the questions that no review
 * asks: they are among those not asked, and they do not make the issue a draft. [modules] are the
 * organization's modules the request read, each with the digest a reader can compare with the one
 * its organization published. [approvals] names whose approvals let a review ask its questions,
 * where a module's did.
 */
internal data class IssueFacts(
    val state: String, val section: Int?, val model: String, val modelDigest: String, val template: String,
    val review: Review?, val gaps: List<Gap>, val runId: String, val inventory: String,
    val generator: String?, val renderer: String? = null, val excluded: Int = 0,
    val modules: List<RecordedModule> = emptyList(), val approvals: List<String> = emptyList()
) {
    /** [linked] says that the body gives each section an anchor of its result key, as the
     * bundled HTML layout does. */
    fun header(context: RenderContext, linked: Boolean): Map<String, Any?> {
        val all = context.answers.values.flatMap { it.questions }
        return mapOf(
            "partial" to (state == "partial"), "section" to section, "model" to model, "digest" to modelDigest,
            "template" to template, "review" to review, "questions" to all.size,
            "unavailable" to all.count { it.status == AnswerStatus.NOT_ASKED }, "excluded" to excluded,
            "gaps" to gaps, "date" to context.meta["date"], "runId" to runId, "inventory" to inventory,
            "generator" to generator, "renderer" to renderer, "linked" to linked,
            "modules" to modules.map { mapOf("id" to it.id, "version" to it.version, "sha256" to it.sha256) },
            "approvals" to approvals.joinToString(", ").ifEmpty { null },
            // Coverage counts questions. A document that asks none has no such table.
            "contents" to if (all.isEmpty()) emptyList() else context.sections.map { section ->
                val answers = context.answers[section.resultKey]?.questions.orEmpty()
                val missing = answers.count { it.status == AnswerStatus.NOT_ASKED }
                val findings = answers.count { it.isFinding && it.status == AnswerStatus.ANSWERED }
                mapOf("title" to section.title, "key" to section.resultKey, "asked" to answers.size - missing,
                    "notAsked" to missing, "findings" to findings,
                    "cells" to listOf(section.title, answers.size - missing, missing, findings))
            }
        )
    }
}

/**
 * Whether an answer is missing that the plan did not declare. A question the policy keeps out of
 * every review is one of [exclusions]: declared, and not missing. A question that could not be
 * asked for any other reason is missing, and so are rows that a limit cut off. Either makes the
 * issue a draft.
 */
internal fun RenderContext.lacksAnswers(exclusions: Set<String>) = answers.values.any { section ->
    section.questions.any { (it.status == AnswerStatus.NOT_ASKED && it.occurrenceId !in exclusions) || it.truncated }
}

/** One document to write: the facts of its request, its answers and the layout verified for it. */
internal class Issue(
    val format: String, val template: DeliverableTemplate, val layoutText: String?,
    val context: RenderContext, val facts: IssueFacts
)

/** Local generation from one pinned catalogue and one in-memory revision. No path or endpoint fallback. */
internal class DocumentEngine(private val inspector: Inspector) {
    private val json = ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

    private fun metadata(text: String?): String? {
        if (text == null) return null
        val node = json.readTree(text)
        require(node.isObject && node.properties().all { (name, value) ->
            name in setOf("date", "author", "version") && value.isTextual && value.asText().isNotBlank() &&
                value.asText().none { it.isISOControl() }
        }) { "Use --meta with a date, author or version as plain text." }
        node.get("date")?.let { LocalDate.parse(it.asText()) }
        return node.toString()
    }

    fun execute(
        selection: Selection, requested: String, params: Map<String, String>, format: String,
        section: Int?, allowPartial: Boolean, meta: String?
    ): DocumentRun {
        val budget = RunBudget()
        val report = inspector.inspect(selection, requested, params, format, section, budget)
        val checked = report.templates.single()
        if (checked.readiness != "ready" && !(allowPartial && checked.readiness == "incomplete")) {
            val message = if (checked.readiness == "incomplete") {
                buildString {
                    append("Incomplete evidence.")
                    reasons(checked.diagnostics, checked.gaps).forEach { append(" $it") }
                    append(" Use --allow-partial for a marked draft.")
                }
            } else reasons(checked.diagnostics, checked.gaps.filterNot { it.draftEligible }).joinToString(" ")
            throw GenerationFailure(checked.diagnostics, message)
        }
        val metadata = checkedStep("invalid-metadata", "Check --meta. Use a valid date, author or version.") {
            metadata(meta)
        }
        val assembly = checkedStep("query-failed", Diagnostic.QUERY_FAILED) {
            val definitions = inspector.definitions
            val dataset = inspector.model.dataset(selection, definitions.graph)
            val policy = inspector.policy(!selection.wholeModel, checked.iri)
            Sources.local(dataset, definitions, policy, budget).use { sources ->
                val template = requireNotNull(checked.template)
                ContextAssembler.assemble(template, sources, metadata, report.bindings, section)
            }
        }
        val context = assembly.context.withIdentities(checked.sections)
        val partial = checked.readiness != "ready" || context.lacksAnswers(checked.exclusions)
        if (partial && !allowPartial) {
            val message = "Some answers are unavailable. Use --allow-partial for a marked draft."
            throw GenerationFailure(listOf(Diagnostic(Gap("incomplete", "incomplete-answer", message))), message)
        }
        val status = if (partial) "Partial draft" else "Complete"
        val approvals = inspector.policy(!selection.wholeModel, checked.iri).named(
            context.answers.values.flatMap { it.questions }.filter { it.status != AnswerStatus.NOT_ASKED }.map { it.question.iri },
            checked.sections.mapNotNull { it.queryDigest })
        return DocumentRun(if (partial) "partial" else "complete", format, section, report,
            context.copy(meta = context.meta + mapOf("status" to status, "review" to !selection.wholeModel)),
            approvals = approvals)
    }

    /** Attach the inspected slots to the results, including questions that could not be asked.
     * The same question IRI can appear more than once. Its position distinguishes the answers. */
    private fun RenderContext.withIdentities(plan: List<Step>): RenderContext {
        require(sections.size == plan.size) { "Section count differs from the inspected plan." }
        val identified = answers.toMutableMap()
        val metadata = sections.mapIndexed { index, section ->
            val step = plan[index]
            require(step.order == section.order && step.key == section.resultKey) {
                "Section order differs from the inspected plan."
            }
            if (step.queryDigest == null) {
                val answer = answers.getValue(step.key)
                require(answer.questions.map { it.question.iri } == step.questions) {
                    "Question order differs from the inspected plan."
                }
                identified[step.key] = answer.copy(questions = answer.questions.mapIndexed { i, question ->
                    question.copy(occurrenceId = step.occurrences[i])
                })
            } else {
                require(step.key in queryTerms) { "Missing inline results for ${step.key}." }
            }
            section.copy(sectionId = step.sectionId, occurrenceId = step.occurrenceId)
        }
        return copy(sections = metadata, answers = identified)
    }

    fun render(run: DocumentRun): String = StringWriter().also { write(run, it) }.toString()

    fun write(run: DocumentRun, writer: Writer) {
        checkCancellation()
        if (run.format == "json") {
            json.documentWriter().without(JsonGenerator.Feature.AUTO_CLOSE_TARGET)
                .writeValue(writer, run)
            writer.write("\n")
        } else {
            RendererPipeline.writeDocument(run, writer)
        }
        checkCancellation()
    }
}

/** Each reason once, in the order it was found, with the number of questions it concerns when it
 * concerns more than one: one parameter of the wrong class stops every question that takes it. */
internal fun reasons(diagnostics: List<Diagnostic>, gaps: List<Gap>): List<String> =
    gaps.map { it.message }.distinct().map { message ->
        val questions = diagnostics.filter { it.gap.message == message && it.question != null }
            .map { it.occurrenceId ?: it.question }.distinct().size
        if (questions > 1) "${message.removeSuffix(".")} (for $questions questions)." else message
    }
