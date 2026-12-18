package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RDFS
import org.eclipse.rdf4j.model.vocabulary.XSD

/** The local CLI accepts one IRI per variable. Inspect the original declarations as
 * well as the loaded parameters. A missing path disappears from the lookup query
 * and two different paths can collapse to the same SPARQL variable. */
internal class ParameterChecks(private val definitions: Model, private val instances: Model) {
    private val sh = "http://www.w3.org/ns/shacl#"
    private val supported = setOf("path", "name", "description", "order", "optional", "nodeKind",
        "class", "datatype", "minCount", "maxCount")
    private val iriKinds = setOf("IRI", "BlankNodeOrIRI", "IRIOrLiteral").map { sh + it }

    fun check(
        owner: IRI, parameters: List<Parameter>, values: Map<String, String>, excluded: Set<String>,
        template: Boolean, report: (String, String) -> Unit
    ) {
        val declarations = definitions.filter(owner, iri(sh + "parameter"), null).objects().toMutableSet()
        if (template) declarations.addAll(definitions.filter(owner, arch("templateParameter"), null).objects())
        val seen = mutableSetOf<String>()
        for (node in declarations) {
            if (node !is Resource) {
                report("invalid-parameter", "Declare each parameter of $owner on a resource with one sh:path.")
                continue
            }
            val shape = definitions.filter(node, null, null)
            fun terms(name: String) = shape.filter(node, iri(sh + name), null).objects()
            val path = terms("path").singleOrNull() as? IRI
            val variable = path?.let { Questions.localName(it.stringValue()) }
            val parameter = parameters.singleOrNull { it.variable == variable }
            if (variable == null || !Regex("\\w+").matches(variable) || parameter == null || !seen.add(variable)) {
                report("invalid-parameter", "Give each parameter of $owner one IRI path with a distinct variable name.")
                continue
            }
            if (shape.predicates().any { it.namespace == sh && it.localName !in supported }) {
                report("invalid-parameter", "Use supported IRI parameter constraints for ?$variable.")
                continue
            }
            val optional = terms("optional")
            if (optional.size > 1 || optional.any { it !is Literal || it.datatype != XSD.BOOLEAN ||
                    it.label !in setOf("true", "false", "1", "0") }) {
                report("invalid-parameter", "Use a single boolean sh:optional value for ?$variable.")
                continue
            }
            if (listOf("nodeKind", "class", "datatype").any { name ->
                    val constraints = terms(name)
                    constraints.size > 1 || constraints.any { it !is IRI }
                }) {
                report("invalid-parameter", "Use at most one IRI for each type constraint on ?$variable.")
                continue
            }
            fun count(name: String, default: Int): Int {
                val counts = terms(name)
                if (counts.isEmpty()) return default
                val count = counts.singleOrNull() as? Literal ?: return -1
                if (count.datatype != XSD.INTEGER) return -1
                return count.label.toIntOrNull() ?: -1
            }
            val min = count("minCount", 0)
            val max = count("maxCount", 1)
            val required = !parameter.optional || min > 0
            val value = values[variable]
            when {
                min !in 0..1 || max < min || required && max == 0 ->
                    report("invalid-parameter", "Check sh:minCount and sh:maxCount for the single IRI parameter ?$variable.")
                variable in excluded -> continue
                value == null && required -> if (template) {
                    report("missing-parameter", "Supply --param $variable=IRI.")
                } else {
                    report("missing-binding", "$owner needs ?$variable. Supply its binding.")
                }
                value == null -> continue
                max == 0 -> report("invalid-parameter", "Omit ?$variable because sh:maxCount is zero.")
                parameter.datatype != null || parameter.nodeKind?.let { it !in iriKinds } == true ->
                    report("parameter-type", "Check the node kind and datatype of ?$variable. This input accepts IRIs only.")
                parameter.requiredClass != null -> {
                    val source = if (!template && variable == "viewpoint") definitions else instances
                    if (!hasType(source, iri(value), iri(parameter.requiredClass))) {
                        report("parameter-type", "Supply an in-scope ?$variable of class ${parameter.requiredClass}.")
                    }
                }
            }
        }
    }

    /** Follow only trusted class axioms. An instance cannot grant itself a new superclass. */
    private fun hasType(source: Model, value: IRI, required: IRI): Boolean {
        val pending = ArrayDeque(source.filter(value, RDF.TYPE, null).objects().filterIsInstance<IRI>())
        val seen = mutableSetOf<IRI>()
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (type == required) return true
            if (seen.add(type)) {
                pending.addAll(definitions.filter(type, RDFS.SUBCLASSOF, null).objects().filterIsInstance<IRI>())
            }
        }
        return false
    }
}
