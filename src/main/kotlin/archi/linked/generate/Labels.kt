package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Value

/**
 * Names resources the way a document shows them: by their skos:prefLabel (or rdfs:label), in
 * English or untagged; by their compact IRI when they have none. Looked up in the definitions and
 * the data, and cached for the document.
 */
class Labels(private val sources: Sources, prefixes: Map<String, String>) {

    private val cache = HashMap<String, String?>()

    /** Longest namespace first, so the most specific prefix wins. */
    private val namespaces: List<Pair<String, String>> = (WELL_KNOWN + prefixes)
        .entries.map { it.key to it.value }
        .filter { it.second.isNotEmpty() }
        .sortedWith(compareByDescending<Pair<String, String>> { it.second.length }.thenBy { it.first })

    /** Looks up the labels of [iris] not yet known, in batches. */
    fun prefetch(iris: Collection<String>) {
        val unknown = iris.filter { it !in cache && isIri(it) }.distinct()
        unknown.chunked(200).forEach { chunk ->
            lookUp(chunk)
            nameRelationships(chunk.filter { cache[it] == null })
        }
    }

    /** The stated names of [chunk], and null for each that has none. */
    private fun lookUp(chunk: List<String>) {
        if (chunk.isEmpty()) return
        chunk.forEach { cache[it] = null }
        val rows = sources.describe(chunk) { terms -> """
            PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
            PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
            SELECT ?x ?label ?rank WHERE {
                VALUES ?x { $terms }
                { ?x skos:prefLabel ?label BIND(0 AS ?rank) } UNION { ?x rdfs:label ?label BIND(1 AS ?rank) }
                FILTER(isLiteral(?label))
            }""" }
        rows.groupBy { it.str("x")!! }.forEach { (iri, candidates) ->
            cache[iri] = candidates.minWithOrNull(
                compareBy<Map<String, Value?>>(
                    // English, then untagged, then any other language: a name in French says
                    // more than an IRI. skos:prefLabel before rdfs:label within each.
                    { languageRank(it["label"] as? Literal) },
                    { it.str("rank")!!.toInt() },
                    { (it["label"] as? Literal)?.language?.orElse("") ?: "" },
                    { it.str("label") }
                )
            )?.str("label")
        }
    }

    /**
     * A relationship seldom has a name of its own. It is shown by its ends, "Availability Search →
     * Booking Engine", so that two relationships of one type can be told apart wherever a question
     * lists it, with or without its ends beside it. Its type is in the row where the question asks
     * for one. A relationship without both ends is shown by its most specific type's name
     * ("Serving"), which says more to a reader than its IRI.
     */
    private fun nameRelationships(unnamed: List<String>) {
        if (unnamed.isEmpty()) return
        // The relationship states its types. Whoever defines a type names it and says whether
        // it is abstract: two lookups, so a model cannot do either for a metamodel class.
        val prefixes = """
            PREFIX arch: <https://meta.linked.archi/core#>
            PREFIX skos: <http://www.w3.org/2004/02/skos/core#>"""
        val types = sources.describe(unnamed) { terms -> """$prefixes
            SELECT ?x ?type WHERE {
                VALUES ?x { $terms }
                ?x arch:source ?anySource ; a ?type .
                FILTER(isIRI(?type) && ?type NOT IN (arch:ModelConcept, arch:Element, arch:QualifiedRelationship))
            }""" }.groupBy({ it.str("x")!! }) { it.str("type")!! }
        val names = sources.describe(types.values.flatten().distinct()) { terms -> """$prefixes
            SELECT ?x ?label WHERE {
                VALUES ?x { $terms }
                FILTER NOT EXISTS { ?x arch:isAbstractClass true }
                ?x skos:prefLabel ?label .
                FILTER(lang(?label) = "" || langMatches(lang(?label), "en"))
            }""" }.groupBy({ it.str("x")!! }) { it.str("label")!! }
        for ((iri, stated) in types) cache[iri] = stated.flatMap { names[it].orEmpty() }.minOrNull() ?: cache[iri]
        val ends = sources.describe(types.keys.toList()) { terms -> """$prefixes
            SELECT ?x ?source ?target WHERE {
                VALUES ?x { $terms }
                ?x arch:source ?source ; arch:target ?target .
                FILTER(isIRI(?source) && isIRI(?target))
            }""" }.groupBy({ it.str("x")!! }) { it.str("source")!! to it.str("target")!! }
            .mapNotNull { (iri, pairs) -> pairs.distinct().singleOrNull()?.let { iri to it } }.toMap()
        // The ends' own names only: an end that is itself an unnamed relationship shows its IRI.
        ends.values.flatMap { it.toList() }.filter { it !in cache }.distinct().chunked(200).forEach(::lookUp)
        for ((iri, end) in ends) cache[iri] = "${cache[end.first] ?: curie(end.first)} → ${cache[end.second] ?: curie(end.second)}"
    }

    fun label(iri: String): String {
        if (iri !in cache) prefetch(listOf(iri))
        return cache[iri] ?: curie(iri)
    }

    fun term(iri: String): Term = Term(iri, label(iri), curie(iri))

    fun terms(iris: Collection<String>): List<Term> {
        prefetch(iris)
        return iris.distinct().map { term(it) }.sortedWith(compareBy({ it.label.lowercase() }, { it.iri }))
    }

    /** `prefix:local` for an IRI in a known namespace; the IRI itself otherwise. */
    fun curie(iri: String): String {
        for ((prefix, namespace) in namespaces) {
            if (iri.startsWith(namespace)) {
                val local = iri.substring(namespace.length)
                if (LOCAL.matches(local)) return "$prefix:$local"
            }
        }
        return iri
    }

    /** A value as the query returned it: an IRI compacted, a literal by its lexical form. */
    fun raw(value: Value?): String = when (value) {
        null -> ""
        is IRI -> curie(value.stringValue())
        is Literal -> value.label
        else -> value.stringValue()
    }

    private fun languageRank(label: Literal?): Int {
        val language = label?.language?.orElse(null) ?: return 1
        return if (language.lowercase() == "en" || language.lowercase().startsWith("en-")) 0 else 2
    }

    companion object {
        private val LOCAL = Regex("[A-Za-z0-9_][\\w.-]*")

        val WELL_KNOWN = mapOf(
            "arch" to "https://meta.linked.archi/core#",
            "rdf" to "http://www.w3.org/1999/02/22-rdf-syntax-ns#",
            "rdfs" to "http://www.w3.org/2000/01/rdf-schema#",
            "owl" to "http://www.w3.org/2002/07/owl#",
            "xsd" to "http://www.w3.org/2001/XMLSchema#",
            "skos" to "http://www.w3.org/2004/02/skos/core#",
            "dcterms" to "http://purl.org/dc/terms/",
            "sh" to "http://www.w3.org/ns/shacl#",
            "schema" to "http://schema.org/"
        )

        fun isIri(s: String) = runCatching { java.net.URI(s).isAbsolute }.getOrDefault(false)
    }
}
