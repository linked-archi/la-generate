package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.vocabulary.RDF

/**
 * Loads an arch:DeliverableTemplate and its arch:TemplateSection definitions: from the template
 * file, the data files or a SPARQL endpoint, whichever holds it.
 */
object TemplateLoader {

    private const val PREFIXES = """
        PREFIX arch: <https://meta.linked.archi/core#>
        PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
        PREFIX dcterms: <http://purl.org/dc/terms/>
        PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
        PREFIX sh: <http://www.w3.org/ns/shacl#>
    """

    private const val TEMPLATE_QUERY = """$PREFIXES
        SELECT ?label ?description ?templateResource ?format WHERE {
            <{IRI}> a arch:DeliverableTemplate .
            <{IRI}> skos:prefLabel ?label .
            OPTIONAL { <{IRI}> skos:definition ?description }
            OPTIONAL { <{IRI}> arch:templateResource ?templateResource }
            OPTIONAL { <{IRI}> arch:templateHasFormat ?format }
            FILTER(!BOUND(?label) || lang(?label) = "en" || lang(?label) = "")
        }
    """

    private const val SECTIONS_QUERY = """$PREFIXES
        SELECT ?section ?order ?sectionLabel ?sectionDesc ?resultKey ?query ?viewpoint ?renderer WHERE {
            <{IRI}> arch:templateHasSection ?section .
            OPTIONAL { ?section arch:sectionOrder ?order }
            OPTIONAL { ?section arch:sectionResultKey ?resultKey }
            OPTIONAL { ?section skos:prefLabel ?sectionLabel . FILTER(lang(?sectionLabel) = "en" || lang(?sectionLabel) = "") }
            OPTIONAL { ?section skos:definition ?sectionDesc . FILTER(lang(?sectionDesc) = "en" || lang(?sectionDesc) = "") }
            OPTIONAL { ?section arch:sectionQuery ?query }
            OPTIONAL { ?section arch:sectionViewpoint ?viewpoint }
            OPTIONAL { ?section arch:sectionRenderer ?renderer }
        }
        ORDER BY ?order
    """

    /** Keep each list link so a broken list cannot silently drop a question. */
    private const val ASKS_QUERY = """$PREFIXES
        SELECT DISTINCT ?section ?list ?node ?question ?next WHERE {
            <{IRI}> arch:templateHasSection ?section .
            ?section arch:sectionAsks ?list .
            ?list rdf:rest* ?node .
            OPTIONAL { ?node rdf:first ?question }
            OPTIONAL { ?node rdf:rest ?next }
        }
    """

    private fun questions(section: String, rows: List<Map<String, Value?>>): List<String> {
        val links = rows.groupBy { it.getValue("node") }
        var node = rows.map { it.getValue("list") }.distinct().singleOrNull()
            ?: throw IllegalArgumentException("$section needs one question list")
        val seen = mutableSetOf<Value>()
        val questions = mutableListOf<String>()
        while (node != RDF.NIL) {
            require(seen.add(node)) { "$section has a cyclic question list" }
            val link = links[node]?.singleOrNull()
            require(link != null && link["question"] is IRI) { "$section has an invalid question list at $node" }
            questions.add(link.getValue("question")!!.stringValue())
            node = requireNotNull(link["next"]) { "$section has an unterminated question list" }
        }
        require(questions.isNotEmpty()) { "$section has an empty question list" }
        return questions
    }

    private const val CONCERNS_QUERY = """$PREFIXES
        SELECT DISTINCT ?section ?concern WHERE {
            <{IRI}> arch:templateHasSection ?section .
            ?section arch:sectionAddressesConcern ?concern .
        }
    """

    private const val PARAMETERS_QUERY = """$PREFIXES
        SELECT ?path ?name ?optional ?description ?order ?kind ?class ?datatype WHERE {
            <{IRI}> arch:templateParameter|sh:parameter ?p .
            ?p sh:path ?path .
            OPTIONAL { ?p sh:nodeKind ?kind }
            OPTIONAL { ?p sh:class ?class }
            OPTIONAL { ?p sh:datatype ?datatype }
            OPTIONAL { ?p sh:name ?name }
            OPTIONAL { ?p sh:optional ?optional }
            OPTIONAL { ?p sh:description ?description . FILTER(lang(?description) = "" || langMatches(lang(?description), "en")) }
            OPTIONAL { ?p sh:order ?order }
        }
    """

    /** The template's IRI from its local name; an error when none or several match. */
    fun resolveTemplateIri(sources: Sources, localName: String): String {
        val matches = sources.lookup("$PREFIXES SELECT DISTINCT ?t WHERE { ?t a arch:DeliverableTemplate }")
            .mapNotNull { it.str("t") }
            .filter { it.endsWith("#$localName") || it.endsWith("/$localName") }
            .distinct()
        require(matches.isNotEmpty()) { "Template '$localName' not found" }
        require(matches.size == 1) { "Template '$localName' is ambiguous: ${matches.sorted().joinToString(", ")}" }
        return matches.single()
    }

    fun load(sources: Sources, iri: String, debug: Boolean = false): DeliverableTemplate? {
        val templateRows = sources.lookup(TEMPLATE_QUERY.replace("{IRI}", iri))
        if (templateRows.isEmpty()) return null
        if (debug) println("[debug] Found template: ${templateRows.first().str("label")}")

        val label = templateRows.first().str("label") ?: iri.substringAfterLast('#')
        val description = templateRows.first().str("description")
        val resources = templateRows.mapNotNull { it.str("templateResource") }.distinct()
        require(resources.size <= 1) { "$iri declares conflicting layout resources" }
        val templateResource = resources.singleOrNull()
        val formats = templateRows.mapNotNull { it.str("format") }.distinct()

        val asks = sources.lookup(ASKS_QUERY.replace("{IRI}", iri))
            .groupBy { it.str("section")!! }
            .mapValues { (section, rows) -> questions(section, rows) }
        val concerns = sources.lookup(CONCERNS_QUERY.replace("{IRI}", iri))
            .groupBy({ it.str("section")!! }) { it.str("concern")!! }

        val sectionRows = sources.lookup(SECTIONS_QUERY.replace("{IRI}", iri)).groupBy { it.str("section")!! }
        val sections = sectionRows.map { (section, rows) ->
            fun field(name: String): String? {
                val values = rows.mapNotNull { it.str(name) }.distinct()
                require(values.size <= 1) { "$section has conflicting $name values" }
                return values.singleOrNull()
            }
            val order = requireNotNull(field("order")?.toIntOrNull()) { "$section needs an integer arch:sectionOrder" }
            val localName = (rows.first()["section"] as? IRI)?.localName
            val key = field("resultKey") ?: localName?.takeIf { it.isNotBlank() } ?: "section$order"
            require(key.isNotBlank() && key !in setOf("meta", "sections", "data", "answers")) {
                "$section has an empty or reserved result key '$key'"
            }
            val query = field("query")
            val questions = asks[section].orEmpty()
            require(query == null || (query.isNotBlank() && questions.isEmpty())) {
                "$section needs a non-empty SELECT or a question list, never both"
            }
            val description = rows.mapNotNull { it.str("sectionDesc") }.minOrNull()
            val viewpoint = field("viewpoint")
            require(query != null || questions.isNotEmpty() || viewpoint != null || !description.isNullOrBlank()) {
                "$section has no query, questions, viewpoint or narrative"
            }
            TemplateSection(
                iri = section,
                order = order,
                label = rows.mapNotNull { it.str("sectionLabel") }.minOrNull() ?: "Section $order",
                description = description,
                resultKey = key,
                query = query.orEmpty(),
                viewpoint = viewpoint,
                renderer = field("renderer")?.substringAfterLast('#')?.lowercase(),
                asks = questions,
                concerns = concerns[section]?.distinct()?.sorted() ?: emptyList()
            )
        }.sortedBy { it.order }
        if (sections.isEmpty()) throw UnsupportedDeliverable("$iri has no arch:templateHasSection declarations")
        val orders = mutableSetOf<Int>()
        val keys = mutableSetOf<String>()
        for (section in sections) {
            require(orders.add(section.order)) { "$iri has duplicate section order ${section.order}" }
            require(keys.add(section.resultKey)) { "$iri has duplicate section result key '${section.resultKey}'" }
        }

        val parameters = sources.lookup(PARAMETERS_QUERY.replace("{IRI}", iri))
            .map { Questions.parameterOf(it) }
            .distinctBy { it.variable }
            .sortedWith(compareBy({ it.order }, { it.variable }))

        if (debug) println("[debug] Sections: ${sections.map { "${it.order}:${it.resultKey}" }}")

        return DeliverableTemplate(iri, label, description, templateResource, formats, sections, parameters)
    }
}
