package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationFeature
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import java.util.concurrent.CancellationException

/** The assembled context and any question or inline query failures. */
data class Assembly(val context: RenderContext, val failures: List<String>)

/**
 * Executes section queries and asks section questions, and assembles the context for rendering.
 */
object ContextAssembler {

    private data class FailedQuery(
        val section: TemplateSection, val position: Int?, val message: String, val limit: QueryLimit?
    )

    private val json = ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

    private const val ARCH = "https://meta.linked.archi/core#"
    private const val PREFIXES = """
        PREFIX arch: <https://meta.linked.archi/core#>
        PREFIX schema: <http://schema.org/>
    """

    fun assemble(
        template: DeliverableTemplate,
        sources: Sources,
        metaJson: String?,
        params: Map<String, String>,
        sectionFilter: Int?,
        debug: Boolean = false
    ): Assembly {
        if (debug && params.isNotEmpty()) println("[debug] Query params: $params")

        // The values the deliverable is produced for, checked before anything is asked.
        val values = resolveParameters(template, sources, params, debug).toMutableMap()
        if (sources.policy != null) params["model"]?.let { values["model"] = it }

        // Filter sections if requested
        val activeSections = if (sectionFilter != null) {
            template.sections.filter { it.order == sectionFilter }
        } else {
            template.sections
        }

        require(activeSections.isNotEmpty()) { "${template.label} has no section with order $sectionFilter" }
        val questions = Questions.load(sources, activeSections.flatMap { it.asks })
        if (sources.policy == null) checkClasses(template, activeSections.flatMap { it.asks }.mapNotNull(questions::get), values, sources)
        val labels = Labels(sources, sources.data.namespaces() + questions.values.flatMap { it.prefixes.entries }.associate { it.key to it.value })
        val meta = buildMeta(template, metaJson, values, labels)

        // Execute each section's query
        val data = mutableMapOf<String, List<Map<String, String?>>>()
        val columns = mutableMapOf<String, List<String>>()
        val terms = mutableMapOf<String, List<List<Map<String, Any>?>>>()
        val answers = mutableMapOf<String, SectionAnswers>()
        val sectionMetas = mutableListOf<SectionMeta>()
        val failures = mutableListOf<FailedQuery>()
        val asked = mutableSetOf<String>()
        // A model whose members are not stated with arch:inModel would answer every question
        // restricted to it with nothing — read as "none found" — so those are not asked.
        val unmembered = values["model"]?.takeIf { model ->
            activeSections.any { it.asks.isNotEmpty() } && !sources.data.ask("$PREFIXES ASK { ?member arch:inModel <$model> }")
        }

        for (section in activeSections) {
            if (sources.policy != null) checkCancellation()
            sectionMetas.add(SectionMeta(
                order = section.order,
                title = section.label,
                description = section.description,
                resultKey = section.resultKey,
                renderer = section.renderer
            ))

            // A section without a query can present its own narrative, viewpoint and views.
            if (section.query.isBlank()) {
                answers[section.resultKey] = askSection(section, questions, values, unmembered, sources, labels, failures, debug)
                    .let { it.copy(questions = it.questions.map { a -> a.copy(repeated = !asked.add(a.question.iri)) }) }
                continue
            }

            sources.policy?.checkInline(section.query)
            val sectionParams = if (sources.policy == null) params.toMutableMap() else values.toMutableMap()
            if (section.viewpoint != null && "viewpoint" !in sectionParams) {
                sectionParams["viewpoint"] = section.viewpoint
            }
            try {
                val bindings = inlineBindings(section.query, sectionParams, sources.policy != null)
                val result = sources.data.table(section.query, bindings)
                val table = if (sources.policy == null) result else result.localBlankNodes()
                val records = table.records()
                if (sources.policy != null) terms[section.resultKey] = table.rows.map { row -> row.map { it.cell() } }
                columns[section.resultKey] = records.columns
                data[section.resultKey] = records.rows
                if (debug) println("[debug] Section ${section.order} '${section.resultKey}': ${records.rows.size} rows")
            } catch (e: Exception) {
                if (e is CancellationException || e is GenerationFailure) throw e
                failures.add(FailedQuery(section, null,
                    "Section ${section.order} '${section.resultKey}' query failed: ${e.message}", e as? QueryLimit))
                if (debug) e.printStackTrace()
            }
        }

        if (sources.policy != null && failures.isNotEmpty()) {
            val details = failures.map { failure ->
                val message = failure.limit?.let { "${it.explanation} Narrow the question or its input." }
                    ?: Diagnostic.QUERY_FAILED
                failure.section.step(template.iri).diagnostic("blocked", "query-failed", message, failure.position)
            }
            throw GenerationFailure(details, Diagnostic.QUERY_FAILED)
        }
        return Assembly(RenderContext(meta, sectionMetas, data, answers, columns, terms), failures.map { it.message })
    }

    // -------------------------------------------------------------------------
    // Template parameters
    // -------------------------------------------------------------------------

    /**
     * The value of each arch:templateParameter, by the variable it binds. A required one without a
     * value is an error, except ?model, which is the data's only arch:Model when there is one; a
     * value must be an IRI the data mentions, or every question about it would answer "none".
     */
    fun resolveParameters(
        template: DeliverableTemplate,
        sources: Sources,
        params: Map<String, String>,
        debug: Boolean = false
    ): Map<String, String> {
        val values = linkedMapOf<String, String>()
        for (p in template.parameters) {
            var value = params[p.variable] ?: if (sources.policy == null) params[p.name] else null
            if (value == null && p.variable == "model") {
                val models = sources.data.table("$PREFIXES SELECT DISTINCT ?m WHERE { ?m a arch:Model } ORDER BY ?m")
                    .rows.mapNotNull { it.firstOrNull()?.stringValue() }
                if (models.size == 1) {
                    value = models.single()
                    if (debug) println("[debug] model: the data's only arch:Model, <$value>")
                } else if (!p.optional) {
                    require(models.isNotEmpty()) { "${template.label} is produced from a model, and the data has no arch:Model" }
                    throw IllegalArgumentException(
                        "${template.label} is produced from one model, and the data has ${models.size}: " +
                            "pick one with --param model=<IRI>\n  " + models.joinToString("\n  ")
                    )
                }
            }
            if (value == null) {
                require(p.optional) {
                    "${template.label} needs --param ${p.variable}=<IRI>" + (p.description?.let { ": $it" } ?: "")
                }
                continue
            }
            require(Labels.isIri(value)) { "--param ${p.variable} must be an absolute IRI, not '$value'" }
            require(sources.data.ask("ASK { { <$value> ?p ?o } UNION { ?s ?p <$value> } }")) {
                "--param ${p.variable}=<$value> is not in the data"
            }
            values[p.variable] = value
        }
        return values
    }

    /**
     * With explicit files nothing has inspected the request, so a value given for a parameter that
     * names a class is held to that class here, as the model commands hold it: by its types in the
     * data and the class axioms of the data and the definitions. One reason for each value, with the
     * number of questions that take it.
     */
    private fun checkClasses(template: DeliverableTemplate, asked: List<Question>, values: Map<String, String>, sources: Sources) {
        val takers = template.parameters.map { null to it } + asked.distinct().flatMap { q -> q.parameters.map { q.iri to it } }
        val wrong = takers
            .filter { (_, p) -> p.requiredClass != null && p.variable != "viewpoint" && values[p.variable] != null }
            .groupBy { (_, p) -> p.variable to p.requiredClass!! }
            .filterKeys { (variable, required) -> !hasClass(values.getValue(variable), required, sources) }
        require(wrong.isEmpty()) {
            wrong.entries.joinToString(" ") { (key, takers) ->
                val (variable, required) = key
                val questions = takers.mapNotNull { it.first }.distinct().size
                "--param $variable=<${values[variable]}> is not of class <$required>" +
                    if (questions > 1) " (for $questions questions)." else "."
            }
        }
    }

    private fun hasClass(value: String, required: String, sources: Sources): Boolean {
        val graphs = listOfNotNull(sources.data, sources.definitions)
        fun objects(subject: String, predicate: String) = graphs.flatMap { graph ->
            graph.table("SELECT DISTINCT ?o WHERE { <$subject> <$predicate> ?o FILTER(isIRI(?o)) }")
                .rows.mapNotNull { it.firstOrNull()?.stringValue() }
        }
        val pending = ArrayDeque(objects(value, RDF_TYPE))
        val seen = mutableSetOf<String>()
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (type == required) return true
            if (seen.add(type)) pending.addAll(objects(type, SUBCLASS_OF))
        }
        return false
    }

    private const val RDF_TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type"
    private const val SUBCLASS_OF = "http://www.w3.org/2000/01/rdf-schema#subClassOf"

    // -------------------------------------------------------------------------
    // Sections that ask questions
    // -------------------------------------------------------------------------

    private fun askSection(
        section: TemplateSection,
        questions: Map<String, Question>,
        values: Map<String, String>,
        unmembered: String?,
        sources: Sources,
        labels: Labels,
        failures: MutableList<FailedQuery>,
        debug: Boolean
    ): SectionAnswers {
        labels.prefetch(section.concerns + listOfNotNull(section.viewpoint))
        val viewpoint = section.viewpoint?.let { labels.term(it) }
        val concerns = labels.terms(section.concerns)
        val views = section.viewpoint?.let { views(it, values["model"], sources, labels) } ?: emptyList()

        val answered = section.asks.mapIndexed { position, iri ->
            val question = questions[iri]
            if (question == null) {
                val load = Questions.publishedTurtle(Questions.namespaceOf(iri))
                if (sources.policy == null) notice(section, iri, "not in the loaded question sets")
                return@mapIndexed notAsked(labels.term(iri), "the question is not in the question sets given; load $load.")
            }
            ask(question, section, values, unmembered, sources, labels, failures, position, debug)
        }
        return SectionAnswers(viewpoint, concerns, views, answered)
    }

    private fun ask(
        question: Question,
        section: TemplateSection,
        values: Map<String, String>,
        unmembered: String?,
        sources: Sources,
        labels: Labels,
        failures: MutableList<FailedQuery>,
        position: Int,
        debug: Boolean
    ): Answer {
        val term = Term(question.iri, question.label, labels.curie(question.iri))
        val concernIris = question.concerns.filter { it in section.concerns }.ifEmpty { question.concerns }
        val base = Answer(
            question = term,
            identifier = question.identifier,
            description = question.description,
            answers = question.answers,
            doesNotProve = question.doesNotProve,
            isFinding = question.isFinding,
            severity = question.severity?.let { Questions.localName(it) },
            resultKey = question.resultKey,
            concerns = labels.terms(concernIris),
            status = AnswerStatus.NOT_ASKED
        )

        if (sources.policy?.unavailable(question) == true) {
            return base.copy(reason = Diagnostic.REVIEW_REQUIRED)
        }

        // Pre-bind what the question declares: the section's viewpoint, the template's values.
        val bindings = linkedMapOf<String, String>()
        val missing = mutableListOf<Parameter>()
        for (p in question.parameters) {
            val value = if (p.variable == "viewpoint" && section.viewpoint != null) section.viewpoint else values[p.variable]
            when {
                value != null -> bindings[p.variable] = value
                !p.optional -> missing.add(p)
            }
        }
        if (missing.isNotEmpty()) {
            val needs = missing.joinToString(" and ") { p ->
                "?${p.variable}" + (p.description?.let { " (${it.trimEnd('.').replaceFirstChar { c -> c.lowercase() }})" } ?: "")
            }
            if (sources.policy == null) notice(section, question.iri, "needs $needs")
            return base.copy(reason = "it needs $needs; none was given.")
        }

        if (unmembered != null && "model" in bindings) {
            if (sources.policy == null) notice(section, question.iri, "nothing is arch:inModel <$unmembered>")
            return base.copy(
                reason = "nothing in the data is arch:inModel ${labels.label(unmembered)}, so it would find nothing; " +
                    "a model that states its members otherwise (dcterms:isPartOf) needs converting again."
            )
        }

        // A question that reads the metamodel answers wrongly without it, rather than failing.
        val dataset = sources.forQuestion(question)
        for (probe in Questions.metamodelProbes(question)) {
            if (!dataset.ask(probe.query)) {
                if (sources.policy == null) notice(section, question.iri, "the data does not include ${probe.needs}")
                val load = if (probe.load.isNotEmpty()) "; load ${probe.load}" else ""
                return base.copy(reason = "the data does not include ${probe.needs}$load.")
            }
        }

        val limit = if (sources.policy == null) question.defaultLimit else null
        val query = Questions.buildQuery(question, bindings, limit?.plus(1))
        if (debug) println("[debug] ${question.identifier ?: question.iri}:\n$query")
        val table = try {
            val result = dataset.questionTable(query)
            if (sources.policy == null) result else result.localBlankNodes()
        } catch (e: Exception) {
            if (e is CancellationException || e is GenerationFailure) throw e
            val message = e.message?.lineSequence()?.firstOrNull() ?: e.javaClass.simpleName
            failures.add(FailedQuery(section, position, "${question.identifier ?: question.iri}: $message", e as? QueryLimit))
            if (sources.policy == null) System.err.println("Error: ${question.iri} failed: $message")
            return base.copy(reason = "the query failed: $message")
        }

        val truncated = limit != null && table.rows.size > limit
        val rows = if (truncated) table.rows.take(limit) else table.rows
        val (displayColumns, displayRows) = display(table.columns, rows, labels)
        val status = when {
            rows.isNotEmpty() -> AnswerStatus.ANSWERED
            question.isFinding -> AnswerStatus.NONE_FOUND
            else -> AnswerStatus.EMPTY
        }
        if (debug) println("[debug] ${question.identifier ?: question.iri}: ${rows.size} rows")
        return base.copy(
            status = status,
            columns = table.columns,
            terms = if (sources.policy != null) rows.map { row -> row.map { it.cell() } } else emptyList(),
            rows = rows.map { row -> row.map { labels.raw(it) } },
            displayColumns = displayColumns,
            displayRows = displayRows,
            limit = limit,
            truncated = truncated
        )
    }

    private fun notAsked(term: Term, reason: String) = Answer(
        question = term, identifier = null, description = null, answers = null, doesNotProve = null,
        isFinding = false, severity = null, resultKey = null, concerns = emptyList(),
        status = AnswerStatus.NOT_ASKED, reason = reason
    )

    private fun notice(section: TemplateSection, question: String, why: String) =
        System.err.println("Not asked in '${section.label}': ${Questions.localName(question)} — $why")

    /**
     * The rows as a reader sees them. An IRI column with a label column beside it (`xLabel` for
     * `x`, or `label` right after it) shows the label, and the label column goes; any other IRI
     * shows its name. Column names become words: `relationshipType` is "Relationship type".
     */
    fun display(columns: List<String>, rows: List<List<Value?>>, labels: Labels): Pair<List<String>, List<List<String>>> {
        val companion = columns.indices.associateWith { i ->
            val c = columns[i]
            columns.indexOf("${c}Label").takeIf { it >= 0 }
                ?: (i + 1).takeIf { it < columns.size && columns[it] == "label" && c != "label" }
        }.filterValues { it != null }.mapValues { it.value!! }
        val folded = companion.values.toSet()
        labels.prefetch(rows.flatMap { row -> row.filterIsInstance<IRI>().map { it.stringValue() } })

        val kept = columns.indices.filter { it !in folded }
        val displayRows = rows.map { row ->
            kept.map { i ->
                val value = row[i]
                val label = companion[i]?.let { row[it] as? Literal }?.label?.takeIf { it.isNotBlank() }
                when {
                    label != null -> label
                    value is IRI -> labels.label(value.stringValue())
                    else -> labels.raw(value)
                }
            }
        }
        return kept.map { words(columns[it]) } to displayRows
    }

    /** `relationshipType` → "Relationship type". */
    fun words(name: String): String =
        name.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").lowercase().replaceFirstChar { it.uppercase() }

    /** The model's views that follow the viewpoint, each with the elements it shows. */
    private fun views(viewpoint: String, model: String?, sources: Sources, labels: Labels): List<ViewSummary> {
        val inModel = model?.let { "?view arch:inModel <$it> ." } ?: ""
        val views = sources.data.table("""$PREFIXES
            SELECT DISTINCT ?view WHERE { ?view arch:viewConformsToViewpoint <$viewpoint> . $inModel }""")
            .rows.mapNotNull { it.first()?.stringValue() }
        if (views.isEmpty()) return emptyList()
        val valuesClause = "VALUES ?view { ${views.joinToString(" ") { "<$it>" }} }"
        val members = sources.data.table("""$PREFIXES
            SELECT DISTINCT ?view ?member ?isRelationship WHERE {
                $valuesClause
                ?member arch:inView ?view .
                BIND(EXISTS { ?member arch:source ?anySource } AS ?isRelationship)
            }""").rows
        // Model-driven documents require an approved image resolver before any image can be embedded.
        val images = if (sources.policy != null) emptyMap() else sources.data.table("""$PREFIXES
            SELECT ?view (MIN(STR(?image)) AS ?src) WHERE { $valuesClause ?view schema:image ?image } GROUP BY ?view""")
            .rows.associate { it[0]!!.stringValue() to it[1]?.stringValue() }
        labels.prefetch(views + members.mapNotNull { it[1]?.stringValue() })

        return views.map { view ->
            val shown = members.filter { it[0]?.stringValue() == view }
            val relationships = shown.count { it[2]?.stringValue() == "true" }
            val elements = shown.filter { it[2]?.stringValue() != "true" }.mapNotNull { it[1]?.stringValue() }
            ViewSummary(labels.term(view), images[view], labels.terms(elements), relationships)
        }.sortedWith(compareBy({ it.view.label.lowercase() }, { it.view.iri }))
    }

    // -------------------------------------------------------------------------
    // Section queries
    // -------------------------------------------------------------------------

    /** Both $name and ?name are SPARQL variables. Bind terms without editing the SELECT. */
    private fun inlineBindings(query: String, params: Map<String, String>, verified: Boolean): Map<String, Value> {
        val placeholders = Regex("""\$(\w+)""").findAll(Questions.mask(query)).map { it.groupValues[1] }.toSet()
        require(params.keys.containsAll(placeholders)) { "Unbound query inputs: ${placeholders - params.keys}" }
        return params.filterKeys { verified || it in placeholders }.mapValues { (_, value) ->
            if (verified || Labels.isIri(value)) iri(value) else SimpleValueFactory.getInstance().createLiteral(value)
        }
    }

    fun parseParams(paramsJson: String?, arguments: List<String> = emptyList()): Map<String, String> {
        val result = linkedMapOf<String, String>()
        if (paramsJson != null) {
            val node = json.readTree(paramsJson)
            require(node.isObject) { "Expected a JSON object for --params." }
            for ((key, value) in node.properties()) {
                require(key.isNotBlank() && value.isValueNode && !value.isNull) { "Expected a scalar parameter value." }
                result[key] = value.asText()
            }
        }
        for (argument in arguments) {
            val key = argument.substringBefore('=')
            val value = argument.substringAfter('=', "")
            require(key.isNotBlank() && value.isNotBlank()) { "Expected --param name=value." }
            require(result.putIfAbsent(key, value) == null) { "Supply $key only once across --param and --params." }
        }
        return result
    }

    @Suppress("UNCHECKED_CAST")
    private fun buildMeta(
        template: DeliverableTemplate,
        metaJson: String?,
        values: Map<String, String>,
        labels: Labels
    ): Map<String, Any?> {
        val base = mutableMapOf<String, Any?>(
            "title" to template.label,
            "description" to template.description,
            "date" to java.time.LocalDate.now().toString(),
            "version" to "1.0",
            "status" to "Draft"
        )
        // What the deliverable is produced for, when its template says.
        if (values.isNotEmpty()) {
            labels.prefetch(values.values)
            base["parameters"] = template.parameters.filter { it.variable in values }.map { p ->
                labels.term(values.getValue(p.variable)).toMap() + mapOf("name" to p.name, "variable" to p.variable)
            }
            values["model"]?.let { base["model"] = labels.term(it).toMap() }
        }

        // Override with user-provided metadata
        if (!metaJson.isNullOrBlank()) {
            try {
                val overrides = json.readValue(metaJson, Map::class.java) as Map<String, Any?>
                base.putAll(overrides)
            } catch (e: Exception) {
                System.err.println("Warning: Could not parse --meta JSON: ${e.message}")
            }
        }

        return base
    }
}
