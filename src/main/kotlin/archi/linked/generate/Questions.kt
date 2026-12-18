package archi.linked.generate

import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Value

/**
 * A model question (arch:ModelQuestion): a SHACL-AF SELECT with the parameters it declares, the
 * concerns it informs and what its rows mean. Read from a published question set.
 */
data class Question(
    val iri: String,
    val identifier: String?,
    val label: String,
    val description: String?,
    val answers: String?,
    val doesNotProve: String?,
    val isFinding: Boolean,
    val severity: String?,
    val resultKey: String?,
    val defaultLimit: Int?,
    val dataset: String?,
    val metamodels: List<String>,
    val concerns: List<String>,
    val parameters: List<Parameter>,
    val prefixes: Map<String, String>,
    val text: String
)

/** An ASK the data must answer true for a question to mean what it says. */
data class Probe(val query: String, val needs: String, val load: String)

object Questions {

    const val ARCH = "https://meta.linked.archi/core#"
    private const val SH = "http://www.w3.org/ns/shacl#"
    private const val RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    private const val OWL = "http://www.w3.org/2002/07/owl#"

    private const val PREFIXES = """
        PREFIX arch: <https://meta.linked.archi/core#>
        PREFIX sh: <http://www.w3.org/ns/shacl#>
        PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
        PREFIX dcterms: <http://purl.org/dc/terms/>
    """

    /** The questions with these IRIs that the sources hold; one not found is absent from the map. */
    fun load(sources: Sources, iris: Collection<String>): Map<String, Question> {
        if (iris.isEmpty()) return emptyMap()
        val values = "VALUES ?q { ${iris.distinct().joinToString(" ") { "<$it>" }} }"

        val scalars = sources.lookup("""$PREFIXES
            SELECT ?q ?text ?identifier ?label ?description ?answers ?doesNotProve ?finding ?severity
                   ?resultKey ?limit ?dataset WHERE {
                $values
                ?q a arch:ModelQuestion ; sh:select ?text .
                OPTIONAL { ?q dcterms:identifier ?identifier }
                OPTIONAL { ?q skos:prefLabel ?label . FILTER(lang(?label) = "" || langMatches(lang(?label), "en")) }
                OPTIONAL { ?q dcterms:description ?description . FILTER(lang(?description) = "" || langMatches(lang(?description), "en")) }
                OPTIONAL { ?q arch:answers ?answers . FILTER(lang(?answers) = "" || langMatches(lang(?answers), "en")) }
                OPTIONAL { ?q arch:doesNotProve ?doesNotProve . FILTER(lang(?doesNotProve) = "" || langMatches(lang(?doesNotProve), "en")) }
                OPTIONAL { ?q arch:resultIsFinding ?finding }
                OPTIONAL { ?q arch:findingSeverity ?severity }
                OPTIONAL { ?q arch:resultKey ?resultKey }
                OPTIONAL { ?q arch:defaultLimit ?limit }
                OPTIONAL { ?q arch:requiresDataset ?dataset }
            }""")
        val parameters = sources.lookup("""$PREFIXES
            SELECT ?q ?path ?name ?optional ?description ?order ?kind ?class ?datatype WHERE {
                $values
                ?q sh:parameter ?p . ?p sh:path ?path .
                OPTIONAL { ?p sh:nodeKind ?kind }
                OPTIONAL { ?p sh:class ?class }
                OPTIONAL { ?p sh:datatype ?datatype }
                OPTIONAL { ?p sh:name ?name }
                OPTIONAL { ?p sh:optional ?optional }
                OPTIONAL { ?p sh:description ?description . FILTER(lang(?description) = "" || langMatches(lang(?description), "en")) }
                OPTIONAL { ?p sh:order ?order }
            }""")
        val prefixes = sources.lookup("""$PREFIXES
            SELECT ?q ?prefix ?namespace WHERE {
                $values
                ?q sh:prefixes ?declarer . ?declarer sh:declare ?d . ?d sh:prefix ?prefix ; sh:namespace ?namespace .
            }""")
        val multi = sources.lookup("""$PREFIXES
            SELECT ?q ?metamodel ?concern WHERE {
                $values
                { ?q arch:requiresMetamodel ?metamodel } UNION { ?q arch:questionAddressesConcern ?concern }
            }""")

        return scalars.groupBy { it.str("q")!! }.mapValues { (iri, rows) ->
            fun first(name: String) = rows.mapNotNull { it.str(name) }.minOrNull()
            Question(
                iri = iri,
                identifier = first("identifier"),
                label = first("label") ?: localName(iri),
                description = first("description"),
                answers = first("answers"),
                doesNotProve = first("doesNotProve"),
                isFinding = first("finding") == "true",
                severity = first("severity"),
                resultKey = first("resultKey"),
                defaultLimit = first("limit")?.toIntOrNull(),
                dataset = first("dataset"),
                metamodels = multi.filter { it.str("q") == iri }.mapNotNull { it.str("metamodel") }.distinct().sorted(),
                concerns = multi.filter { it.str("q") == iri }.mapNotNull { it.str("concern") }.distinct().sorted(),
                parameters = parameters.filter { it.str("q") == iri }
                    .map { parameterOf(it) }
                    .distinctBy { it.variable }
                    .sortedWith(compareBy({ it.order }, { it.variable })),
                prefixes = prefixes.filter { it.str("q") == iri }
                    .associate { it.str("prefix")!! to it.str("namespace")!! },
                text = rows.first().str("text")!!
            )
        }
    }

    fun parameterOf(row: Map<String, Value?>): Parameter {
        val variable = localName(row.str("path")!!)
        return Parameter(
            variable = variable,
            name = row.str("name") ?: variable,
            optional = row.str("optional") in setOf("true", "1"),
            description = row.str("description"),
            order = row.str("order")?.toDoubleOrNull()?.toInt() ?: Int.MAX_VALUE,
            nodeKind = row.str("kind"), requiredClass = row.str("class"), datatype = row.str("datatype")
        )
    }

    // -------------------------------------------------------------------------
    // The query as a tool sends it
    // -------------------------------------------------------------------------

    /** Strings, comments and IRIs, matched in one pass so a '#' inside an IRI is not a comment. */
    private val TOKENS = Regex(
        "\"\"\"[\\s\\S]*?\"\"\"|'''[\\s\\S]*?'''|\"(?:[^\"\\\\\\n]|\\\\.)*\"|'(?:[^'\\\\\\n]|\\\\.)*'" +
            "|<[^<>\"{}|^`\\\\\\s]*>|#[^\\n]*"
    )
    private val IRI_REF = Regex("<[^<>\"{}|^`\\\\\\s]*>")
    private val PREFIXED = Regex("(?<![\\w?$:/#])([A-Za-z][\\w-]*)?:([A-Za-z0-9_][\\w-]*)")

    /** The query with its strings, comments and IRIs blanked, offsets kept. */
    fun mask(sparql: String, keepIris: Boolean = false): String =
        TOKENS.replace(sparql) { m ->
            if (keepIris && m.value.startsWith("<")) m.value else m.value.replace(Regex("[^\\n]"), " ")
        }

    /** Offset of the '{' opening the outermost WHERE group, or -1. */
    fun whereGroupStart(sparql: String): Int {
        val masked = mask(sparql)
        val where = Regex("\\bWHERE\\b", RegexOption.IGNORE_CASE).find(masked)
        return masked.indexOf('{', where?.range?.last?.plus(1) ?: 0)
    }

    /**
     * PREFIX lines, then the question with [bindings] pre-bound as `VALUES ?var { <iri> }` at the
     * start of the outermost WHERE group — where la-gram, la-query and meta's question check put
     * them, so all of them run the same text — then a LIMIT.
     */
    fun buildQuery(question: Question, bindings: Map<String, String>, limit: Int?): String {
        val declared = question.parameters.map { it.variable }.toSet()
        val clauses = bindings.map { (variable, iri) ->
            require(variable in declared) { "${question.iri} has no parameter ?$variable" }
            require(Regex("\\w+").matches(variable) && IRI_REF.matches("<$iri>")) { "cannot bind ?$variable to <$iri>" }
            val term = archi.linked.generate.iri(iri)
            "VALUES ?$variable { <$term> }"
        }
        var body = question.text.trimIndent().trim()
        if (clauses.isNotEmpty()) {
            val at = whereGroupStart(body)
            require(at >= 0) { "${question.iri}: no WHERE group to bind parameters in" }
            body = body.substring(0, at + 1) + "\n  " + clauses.joinToString("\n  ") + body.substring(at + 1)
        }
        if (limit != null) body += "\nLIMIT $limit"
        val prologue = question.prefixes.toSortedMap().entries.joinToString("\n") { (p, ns) -> "PREFIX $p: <$ns>" }
        return "$prologue\n\n$body\n"
    }

    // -------------------------------------------------------------------------
    // What a question needs from the data
    // -------------------------------------------------------------------------

    /** Every IRI the query names, prefixed names expanded. */
    fun termsRead(question: Question): Set<String> {
        val stripped = mask(question.text, keepIris = true)
        val found = IRI_REF.findAll(stripped).map { it.value.substring(1, it.value.length - 1) }.toMutableSet()
        val withoutIris = IRI_REF.replace(stripped) { m -> " ".repeat(m.value.length) }
        PREFIXED.findAll(withoutIris).forEach { m ->
            question.prefixes[m.groupValues[1]]?.let { ns -> found.add(ns + m.groupValues[2]) }
        }
        return found
    }

    /**
     * What must be loaded beside the data for [question] to mean what it says — the same probes
     * linked-archi-query runs. Only for a question that declares arch:ModelAndMetamodelDataset:
     * without its metamodel such a question does not fail, it answers from type sets of one type
     * and a viewpoint catalogue of none, which reads as an answer.
     */
    fun metamodelProbes(question: Question): List<Probe> {
        if (question.dataset != "${ARCH}ModelAndMetamodelDataset") return emptyList()
        val terms = termsRead(question)
        val probes = question.metamodels.map { ontology ->
            Probe("ASK { <$ontology> a <${OWL}Ontology> }", "the ontology $ontology", publishedTurtle(ontology))
        }.toMutableList()
        if (terms.any { it == "${ARCH}includesConcept" || it == "${ARCH}viewConformsToViewpoint" }) {
            val catalogue = question.metamodels.firstOrNull { it.endsWith("/onto#") }
                ?.let { publishedTurtle(it.removeSuffix("onto#") + "viewpoints#") }
            probes.add(Probe(
                "ASK { ?viewpoint <${ARCH}includesConcept> ?concept }",
                "the viewpoint catalogue of the model's language (viewpoints and the concepts each includes)",
                catalogue ?: ""
            ))
        }
        if ("${ARCH}unqualifiedForm" in terms) {
            probes.add(Probe(
                "ASK { ?relationshipClass <${ARCH}unqualifiedForm> ?predicate }",
                "the ontology of the model's language (each relationship's arch:unqualifiedForm)",
                ""
            ))
        }
        return probes
    }

    /** Where meta.linked.archi serves a document's Turtle: its namespace path + /ontology.ttl. */
    fun publishedTurtle(namespace: String): String = namespace.trimEnd('#', '/') + "/ontology.ttl"

    fun localName(iri: String): String = iri.substringAfterLast('#').substringAfterLast('/')

    /** The namespace an IRI's local name is in. */
    fun namespaceOf(iri: String): String = iri.substring(0, iri.length - localName(iri).length)
}

internal fun Map<String, Value?>.str(name: String): String? = this[name]?.let {
    if (it is Literal) it.label else it.stringValue()
}
