package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.vocabulary.OWL
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RDFS
import org.eclipse.rdf4j.model.vocabulary.SKOS
import org.eclipse.rdf4j.model.vocabulary.XSD

internal fun ModelInput.isSingleModel() = graph.individuals("Model").size == 1 &&
    graph.filter(null, arch("inModel"), null).objects().all { it == id }

/** Build the query input before a repository, label cache or renderer exists. */
internal fun ModelInput.dataset(selection: Selection, definitions: Model): Model {
    if (selection.wholeModel) {
        require(selection.selected == null && isSingleModel()) {
            "Whole-model generation needs a single model file. Export that model or choose a review."
        }
        return graph
    }
    val review = requireNotNull(selection.selected) { "Select one review before generation." }
    val members = (review.change + review.context).mapTo(linkedSetOf(), ::iri)
    val views = review.views.mapTo(linkedSetOf(), ::iri)
    val result = LinkedHashModel()
    val inModel = arch("inModel")
    val inView = arch("inView")
    val conforms = arch("viewConformsToViewpoint")

    // No outgoing closure. Labels are approved member data. Do not copy graph names,
    // free-form notes, governance links, images, embedded statements or visual nodes.
    for (subject in members + views + id) {
        for (statement in graph.filter(subject, null, null)) {
            val value = statement.getObject()
            val allowed = when (statement.predicate) {
                RDF.TYPE -> value is IRI && when (subject) {
                    id -> value == arch("Model")
                    in views -> value == arch("View") || value == arch("Diagram")
                    else -> definitions.contains(value, RDF.TYPE, OWL.CLASS)
                }
                SKOS.PREF_LABEL, RDFS.LABEL -> value is Literal &&
                    (value.datatype == XSD.STRING || value.datatype == RDF.LANGSTRING)
                inModel -> subject != id && value == id
                inView -> subject in members && value in views
                conforms -> subject in views && value is IRI && definitions.contains(value, RDF.TYPE, arch("Viewpoint"))
                arch("modelConformsToMetamodel") -> subject == id && value in manifests
                else -> false
            }
            if (allowed) result.add(subject, statement.predicate, value)
        }
    }

    // Only the specific qualification approved for this review grants an edge.
    // ReviewScopes checked the asserted forms, endpoints and exact reified triple.
    val reifies = iri(RDF.NAMESPACE + "reifies")
    for (edge in review.edges) {
        result.add(edge.source, edge.predicate, edge.target)
        result.add(edge.source, edge.qualified, edge.id)
        result.add(edge.id, arch("source"), edge.source)
        result.add(edge.id, arch("target"), edge.target)
        for (term in graph.filter(edge.id, reifies, null).objects()) result.add(edge.id, reifies, term)
    }
    return result
}

/** Who lets a project review ask questions and inline SELECTs: the distribution, or a module by
 * [by], its id and version. */
internal class Approval(val by: String, val questions: Set<String>, val selects: Set<String>)

/** Applicability is an explicit decision about the pinned queries, independent of graph filtering.
 * Only the distribution and the modules given approve; nothing in model data does. */
internal class ExecutionPolicy(private val scoped: Boolean, private val approvals: List<Approval>) {
    constructor(
        scoped: Boolean, approvedQuestions: Set<String> = reviewQuestions, approvedSelects: Set<String> = emptySet()
    ) : this(scoped, listOf(Approval(DISTRIBUTION, approvedQuestions, approvedSelects)))

    fun unavailable(question: Question): Boolean = scoped && approvals.none { question.iri in it.questions }

    fun checkInline(query: String) {
        val digest = query.toByteArray().sha256()
        if (scoped && approvals.none { digest in it.selects }) {
            throw UnsupportedDeliverable("This inline SELECT has no approved project scope policy.")
        }
    }

    /** Whose approvals let a review ask [questions] and the inline SELECTs of [selects], in the order
     * of [approvals]: the distribution's first. A whole-model run needs none. */
    fun approvers(questions: Collection<String>, selects: Collection<String>): List<String> =
        if (!scoped) emptyList() else approvals.filter { approval ->
            questions.any { it in approval.questions } || selects.any { it in approval.selects }
        }.map { it.by }

    /** The approvers an issued review names: every one, once a module's approval let it ask
     * something; none where the distribution's alone did, so that such a document reads as before. */
    fun named(questions: Collection<String>, selects: Collection<String>): List<String> =
        approvers(questions, selects).takeIf { names -> names.any { it != DISTRIBUTION } }.orEmpty()

    companion object {
        const val DISTRIBUTION = "distribution"

        /** The questions this build approves for a review. It approves no inline SELECT. */
        val distribution get() = Approval(DISTRIBUTION, reviewQuestions, emptySet())

        private val reviewQuestions = buildSet {
            for (language in listOf("archimate3", "archimate4")) {
                for (key in listOf("viewpoint-scope", "elements-by-domain", "cross-domain-relationships",
                    "responsibility-assignments", "application-dependencies", "data-access", "work-package-deliverables")) {
                    add("https://meta.linked.archi/$language/questions#$key")
                }
            }
            for (key in listOf("views-showing", "view-contents", "viewpoint-scope")) {
                add("https://meta.linked.archi/core-questions#$key")
            }
        }
    }
}
