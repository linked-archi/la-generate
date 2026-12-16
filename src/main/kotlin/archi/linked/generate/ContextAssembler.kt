package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Value

/** The assembled context and any question or inline query failures. */
data class Assembly(val context: RenderContext, val failures: List<String>)

/**
 * Executes section queries and asks section questions, and assembles the context for rendering.
 */
object ContextAssembler {

    private val json = ObjectMapper()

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
        val values = resolveParameters(template, sources, params, debug)

        // Filter sections if requested
        val activeSections = if (sectionFilter != null) {
            template.sections.filter { it.order == sectionFilter }
        } else {
            template.sections
        }

        require(activeSections.isNotEmpty()) { "${template.label} has no section with order $sectionFilter" }
        val questions = Questions.load(sources, activeSections.flatMap { it.asks })
        val labels = Labels(sources, sources.data.namespaces() + questions.values.flatMap { it.prefixes.entries }.associate { it.key to it.value })
        val meta = buildMeta(template, metaJson, values, labels)

        // Execute each section's query
        val data = mutableMapOf<String, List<Map<String, String?>>>()
        val answers = mutableMapOf<String, SectionAnswers>()
        val sectionMetas = mutableListOf<SectionMeta>()
        val failures = mutableListOf<String>()
        val asked = mutableSetOf<String>()
        // A model whose members are not stated with arch:inModel would answer every question
        // restricted to it with nothing — read as "none found" — so those are not asked.
        val unmembered = values["model"]?.takeIf { model ->
            activeSections.any { it.asks.isNotEmpty() } && !sources.data.ask("$PREFIXES ASK { ?member arch:inModel <$model> }")
        }

        for (section in activeSections) {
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

            // Substitute parameters in query — include section's viewpoint automatically
            val sectionParams = params.toMutableMap()
            if (section.viewpoint != null && "viewpoint" !in sectionParams) {
                sectionParams["viewpoint"] = section.viewpoint
            }
            val query = substituteParams(section.query, sectionParams)

            try {
                val rows = sources.data.select(query)
                data[section.resultKey] = rows
                if (debug) println("[debug] Section ${section.order} '${section.resultKey}': ${rows.size} rows")
            } catch (e: Exception) {
                failures.add("Section ${section.order} '${section.resultKey}' query failed: ${e.message}")
                if (debug) e.printStackTrace()
            }
        }

        return Assembly(RenderContext(meta = meta, sections = sectionMetas, data = data, answers = answers), failures)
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
            var value = params[p.variable] ?: params[p.name]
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
        failures: MutableList<String>,
        debug: Boolean
    ): SectionAnswers {
        labels.prefetch(section.concerns + listOfNotNull(section.viewpoint))
        val viewpoint = section.viewpoint?.let { labels.term(it) }
        val concerns = labels.terms(section.concerns)
        val views = section.viewpoint?.let { views(it, values["model"], sources, labels) } ?: emptyList()

        val answered = section.asks.map { iri ->
            val question = questions[iri]
            if (question == null) {
                val load = Questions.publishedTurtle(Questions.namespaceOf(iri))
                notice(section, iri, "not in the loaded question sets")
                return@map notAsked(labels.term(iri), "the question is not in the question sets given; load $load.")
            }
            ask(question, section, values, unmembered, sources, labels, failures, debug)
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
        failures: MutableList<String>,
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
            notice(section, question.iri, "needs $needs")
            return base.copy(reason = "it needs $needs; none was given.")
        }

        if (unmembered != null && "model" in bindings) {
            notice(section, question.iri, "nothing is arch:inModel <$unmembered>")
            return base.copy(
                reason = "nothing in the data is arch:inModel ${labels.label(unmembered)}, so it would find nothing; " +
                    "a model that states its members otherwise (dcterms:isPartOf) needs converting again."
            )
        }

        // A question that reads the metamodel answers wrongly without it, rather than failing.
        for (probe in Questions.metamodelProbes(question)) {
            if (!sources.data.ask(probe.query)) {
                notice(section, question.iri, "the data does not include ${probe.needs}")
                val load = if (probe.load.isNotEmpty()) "; load ${probe.load}" else ""
                return base.copy(reason = "the data does not include ${probe.needs}$load.")
            }
        }

        val limit = question.defaultLimit
        val query = Questions.buildQuery(question, bindings, limit?.plus(1))
        if (debug) println("[debug] ${question.identifier ?: question.iri}:\n$query")
        val table = try {
            sources.data.table(query)
        } catch (e: Exception) {
            val message = e.message?.lineSequence()?.firstOrNull() ?: e.javaClass.simpleName
            failures.add("${question.identifier ?: question.iri}: $message")
            System.err.println("Error: ${question.iri} failed: $message")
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
        val images = sources.data.table("""$PREFIXES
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

    /**
     * Substitutes $param placeholders in SPARQL queries with values from --params.
     * Supports: $project, $viewIri, $tag, or any custom key.
     * Values are injected as IRIs (wrapped in <>) if they look like URIs, otherwise as literals.
     */
    private fun substituteParams(query: String, params: Map<String, String>): String {
        var result = query
        for ((key, value) in params) {
            val placeholder = "\$$key"
            if (result.contains(placeholder)) {
                // If value looks like an IRI, wrap in <>; otherwise quote as string literal
                val substitution = if (value.startsWith("http://") || value.startsWith("https://")) {
                    "<$value>"
                } else {
                    "\"$value\""
                }
                result = result.replace(placeholder, substitution)
            }
        }
        return result
    }

    @Suppress("UNCHECKED_CAST")
    fun parseParams(paramsJson: String?): Map<String, String> {
        if (paramsJson.isNullOrBlank()) return emptyMap()
        return try {
            val map = json.readValue(paramsJson, Map::class.java) as Map<String, Any?>
            map.mapValues { it.value?.toString() ?: "" }
        } catch (e: Exception) {
            System.err.println("Warning: Could not parse --params JSON: ${e.message}")
            emptyMap()
        }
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
