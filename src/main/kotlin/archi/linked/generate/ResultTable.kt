package archi.linked.generate

import com.fasterxml.jackson.databind.JsonNode
import org.eclipse.rdf4j.model.BNode
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.TripleTerm
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.model.vocabulary.RDF

private val factory = SimpleValueFactory.getInstance()

/** Keep blank labels local to a single SELECT, including within nested triple terms.
 * Number them in first encounter order before building either typed or display rows. */
internal fun Table.localBlankNodes(): Table {
    if (rows.none { row -> row.any { it is BNode || it is TripleTerm } }) return this
    val labels = mutableMapOf<BNode, BNode>()
    fun local(value: Value?): Value? = when (value) {
        is BNode -> labels.getOrPut(value) { factory.createBNode((labels.size + 1).toString()) }
        is TripleTerm -> factory.createTripleTerm(local(value.subject) as Resource, value.predicate,
            requireNotNull(local(value.getObject())))
        else -> value
    }
    return Table(columns, rows.map { it.map(::local) })
}

/** Read the tagged cells of one version 1 answer or inline SELECT. Repeated blank
 * labels share a node here. A separate answer always gets a fresh blank-node scope. */
internal fun readTable(columns: JsonNode, rows: JsonNode): Table {
    require(columns.isArray && rows.isArray) { "Expected result columns and rows." }
    val names = columns.map { requireNotNull(it.textValue()).also { name -> require(name.isNotBlank()) } }
    require(names.distinct().size == names.size) { "Duplicate column name." }
    val blanks = mutableMapOf<String, BNode>()

    fun term(node: JsonNode): Value {
        val type = node.required("type").textValue()
        val value = node.required("value")
        if (type != "literal") require(node.size() == 2) { "Unexpected RDF term attributes." }
        if (type == "triple") {
            require(value.isArray && value.size() == 3) { "A triple term needs three RDF terms." }
            val subject = requireNotNull(term(value[0]) as? Resource) { "Invalid triple subject." }
            val predicate = requireNotNull(term(value[1]) as? IRI) { "Invalid triple predicate." }
            return factory.createTripleTerm(subject, predicate, term(value[2]))
        }
        val text = requireNotNull(value.textValue()) { "Expected a lexical value." }
        return when (type) {
            "iri" -> iri(text)
            "bnode" -> {
                require(text.isNotBlank()) { "Missing blank node label." }
                blanks.getOrPut(text) { factory.createBNode() }
            }
            "literal" -> {
                val datatype = iri(requireNotNull(node.required("datatype").textValue()))
                val language = node["language"]?.let { requireNotNull(it.textValue()).also { tag -> require(tag.isNotBlank()) } }
                val direction = node["direction"]?.let { requireNotNull(it.textValue()) }
                require(node.size() == 3 + listOfNotNull(language, direction).size) { "Unexpected literal attributes." }
                when (datatype) {
                    RDF.DIRLANGSTRING -> {
                        val base = when (direction) {
                            "ltr" -> Literal.BaseDirection.LTR
                            "rtl" -> Literal.BaseDirection.RTL
                            else -> throw IllegalArgumentException("Expected a base direction.")
                        }
                        factory.createLiteral(text, requireNotNull(language), base)
                    }
                    RDF.LANGSTRING -> {
                        require(direction == null) { "Unexpected base direction." }
                        factory.createLiteral(text, requireNotNull(language))
                    }
                    else -> {
                        require(language == null && direction == null) { "Language and datatype disagree." }
                        factory.createLiteral(text, datatype)
                    }
                }
            }
            else -> throw IllegalArgumentException("Unknown RDF term type.")
        }
    }

    return Table(names, rows.map { row ->
        require(row.isArray && row.size() == names.size) { "Result row width differs from the columns." }
        row.map { if (it.isNull) null else term(it) }
    })
}
