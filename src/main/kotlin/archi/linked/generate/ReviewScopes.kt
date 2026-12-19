package archi.linked.generate

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.TripleTerm
import org.eclipse.rdf4j.model.vocabulary.OWL
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RDFS
import java.io.File

internal data class Review(
    val project: String, val cycle: String, val owner: String, val approver: String,
    val changeCatalog: String, val contextCatalog: String?,
    val change: List<String>, val context: List<String>, val views: List<String>,
    val membershipHash: String, val evidenceHash: String,
    @get:JsonIgnore val edges: List<ReviewEdge>
) {
    // Stored, not computed: a JSON result lists its fields in the order of declaration, and the
    // JVM gives no order to properties that have a getter alone.
    val changeCount = change.size
    val contextCount = context.size
    val viewCount = views.size
}

internal data class ReviewEdge(
    val id: IRI, val source: IRI, val predicate: IRI, val qualified: IRI, val target: IRI
)

internal data class Overlap(
    val resource: String, val changingCycle: String, val otherCycle: String,
    val otherOwner: String, val action: String
)

internal data class Selection(
    val wholeModel: Boolean,
    val selected: Review? = null,
    val choices: List<Review> = emptyList(),
    val overlaps: List<Overlap> = emptyList(),
    val indexDigest: String? = null
)

/** The index selects existing in-model catalogues. Only direct arch:inView asserts a role. */
internal class ReviewScopes(private val model: ModelInput, private val definitions: Model) {
    private val graph = model.graph
    private val json = ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
    private val fields = setOf("project", "cycle", "owner", "approver", "changeCatalog", "contextCatalog", "views")

    private fun JsonNode.text(name: String): String {
        val value = get(name)?.textValue()
        require(!value.isNullOrBlank() && value.none { it.isISOControl() }) { "Expected a non-empty single-line $name" }
        return value
    }

    fun select(file: File?, project: String?, cycle: String?, whole: Boolean, inspecting: Boolean): Selection {
        require(!whole || (project == null && cycle == null)) { "--whole-model conflicts with project or cycle" }
        require(cycle == null || project != null) { "--cycle requires --project" }
        if (file == null) {
            require(project == null && cycle == null) { "A project or cycle requires --scope-file" }
            return Selection(true)
        }
        val (index, digest) = file.readLocal(8) { json.readTree(it) }
        require(index.isObject && index.properties().all { it.key in setOf("version", "model", "cycles") } &&
            index.path("version").isIntegralNumber && index.path("version").asText() == "1") {
            "Expected a version 1 scope index"
        }
        require(index.text("model") == model.id.stringValue()) { "Scope index is for a different model" }
        val cycles = index.path("cycles")
        require(cycles.isArray && !cycles.isEmpty) { "Scope index needs at least one cycle" }
        val entries = cycles.map {
            checkCancellation()
            resolve(it)
        }.sortedBy { it.cycle }
        require(entries.distinctBy { it.cycle }.size == entries.size) { "Duplicate cycle identity" }
        if (whole) return Selection(true, indexDigest = digest)
        val choices = entries.filter { (project == null || it.project == project) && (cycle == null || it.cycle == cycle) }
        require(choices.isNotEmpty()) { "Unknown project or mismatched cycle" }
        if (inspecting) {
            require(project != null && cycle != null) { "Choose both --project and --cycle or --whole-model" }
            return Selection(false, choices.single(), indexDigest = digest)
        }
        // Only the explicit review inventory reports cross-cycle impact, never a document inspection.
        val overlaps = mutableListOf<Overlap>()
        for (a in entries) for (b in entries) {
            if (a == b || (a !in choices && b !in choices)) continue
            for (resource in a.change) {
                val action = when {
                    resource in b.change && a.cycle < b.cycle -> "joint-decision"
                    resource in b.context -> "consumer-review"
                    else -> continue
                }
                overlaps.add(Overlap(resource, a.cycle, b.cycle, b.owner, action))
            }
        }
        return Selection(false, if (cycle != null) choices.single() else null, choices, overlaps, digest)
    }

    private fun resolve(node: JsonNode): Review {
        require(node.isObject && node.properties().all { it.key in fields }) { "Unknown cycle field" }
        val project = iri(node.text("project"))
        val cycle = iri(node.text("cycle"))
        val supported = mapOf(
            "https://meta.linked.archi/archimate4/metamodel#ArchiMate4" to "https://meta.linked.archi/archimate4/onto#WorkPackage",
            "https://meta.linked.archi/archimate3/metamodel#ArchiMate3.2" to "https://meta.linked.archi/archimate3/onto#WorkPackage"
        )
        require(project != cycle && model.belongs(project) && model.manifests.any { manifest ->
            supported[manifest.stringValue()]?.let { graph.contains(project, RDF.TYPE, iri(it)) } == true
        }) { "Project must be an in-model ArchiMate WorkPackage" }
        val changeId = iri(node.text("changeCatalog"))
        val contextId = if (node.has("contextCatalog")) iri(node.text("contextCatalog")) else null
        require(contextId != changeId) { "Change and context catalogues must be distinct" }
        val change = catalogue(changeId)
        val context = contextId?.let(::catalogue).orEmpty()
        require(change.isNotEmpty()) { "A review needs at least one change member" }
        require(change.intersect(context).isEmpty()) { "Conflicting change and context roles" }
        val members = change + context
        val edges = members.mapNotNull { checkRelationship(it, members) }
        require(edges.distinctBy { Triple(it.source, it.predicate, it.target) }.size == edges.size) {
            "Ambiguous relationship. Select only one qualification of each asserted edge per review."
        }

        val viewIds = node.path("views")
        require(viewIds.isArray) { "Expected a views array" }
        val views = viewIds.map { iri(requireNotNull(it.textValue()) { "Expected a view IRI" }) }
        require(views.distinct().size == views.size) { "Duplicate evidence view" }
        val evidence = views.sortedBy { it.stringValue() }.associate { view ->
            require(model.belongs(view) && graph.contains(view, RDF.TYPE, arch("View")) &&
                !graph.contains(view, RDF.TYPE, arch("Catalog"))) { "Expected an in-model evidence view" }
            val shown = graph.filter(null, arch("inView"), view).subjects()
            require(shown.all { it in members }) { "Mixed evidence view. Approve a view containing only selected members." }
            val vis = "https://meta.linked.archi/core-vis#"
            val items = graph.filter(null, iri(vis + "view"), view).subjects()
            for (item in items) {
                require(!graph.contains(item, iri(vis + "referencesView"), null) &&
                    graph.filter(item, iri(vis + "view"), null).objects().size == 1 &&
                    listOf("inNode", "source", "target").all { term ->
                        graph.filter(item, iri(vis + term), null).objects().all { it in items }
                    } && graph.filter(null, iri(vis + "inNode"), item).subjects().all { it in items }) {
                    "Nested views and mixed diagram references require separately approved evidence."
                }
                for (term in listOf("archElement", "archRelationship")) {
                    require(graph.filter(item, iri(vis + term), null).objects().all { it in shown }) {
                        "Mixed diagram. Reconcile visual references with approved members."
                    }
                }
            }
            view.stringValue() to listOf(shown.map { it.stringValue() }.sorted(),
                graph.links(view, "viewConformsToViewpoint").map { it.stringValue() })
        }
        val changed = change.map { it.stringValue() }.sorted()
        val dependencies = context.map { it.stringValue() }.sorted()
        val roles = listOf(model.id.stringValue(), project.stringValue(), cycle.stringValue(),
            changeId.stringValue(), contextId?.stringValue(), changed, dependencies)
        return Review(project.stringValue(), cycle.stringValue(), node.text("owner"), node.text("approver"),
            changeId.stringValue(), contextId?.stringValue(), changed, dependencies, evidence.keys.toList(),
            json.writeValueAsBytes(roles).sha256(), json.writeValueAsBytes(evidence).sha256(), edges)
    }

    private fun catalogue(id: IRI): Set<IRI> {
        require(model.belongs(id) && graph.contains(id, RDF.TYPE, arch("Catalog"))) { "Expected an in-model catalogue" }
        return graph.filter(null, arch("inView"), id).subjects().map { member ->
            require(member is IRI && model.belongs(member) &&
                graph.filter(member, RDF.TYPE, null).objects().filterIsInstance<IRI>().any {
                    definitions.contains(it, RDF.TYPE, OWL.CLASS)
                } &&
                listOf("View", "Catalog", "Model", "Diagram").none { graph.contains(member, RDF.TYPE, arch(it)) }) {
                "Catalogue needs typed in-model members with stable IRIs"
            }
            member
        }.toSet()
    }

    private fun checkRelationship(member: IRI, members: Set<IRI>): ReviewEdge? {
        val types = graph.filter(member, RDF.TYPE, null).objects().filterIsInstance<IRI>()
        val predicates = types.flatMap { definitions.links(it, "unqualifiedForm") }.distinct()
        val from = graph.links(member, "source")
        val to = graph.links(member, "target")
        val reified = graph.filter(member, iri(RDF.NAMESPACE + "reifies"), null).objects()
        if (predicates.isEmpty() && from.isEmpty() && to.isEmpty() && reified.isEmpty() &&
            arch("QualifiedRelationship") !in types) return null
        val source = from.singleOrNull()
        val target = to.singleOrNull()
        require(source != null && target != null && source in members && target in members) {
            "A selected relationship needs both endpoints in the selected catalogues"
        }
        val predicate = predicates.singleOrNull()
        require(predicate != null && graph.contains(source, predicate, target)) { "Missing or ambiguous direct relationship" }
        val link = graph.filter(source, null, member).predicates().singleOrNull { link ->
            types.any { definitions.contains(link, RDFS.RANGE, it) } &&
                definitions.links(link, "unqualifiedForm") == listOf(predicate)
        }
        require(link != null) { "Missing or ambiguous qualified relationship link" }
        // A rule's derivation is told from what the modeller stated by its certainty and by the graph
        // a store keeps it in, as the derivation rules define it. Provenance is no such mark: an edit
        // in la-gram, a conversion and a cited source record it on relationships the modeller stated.
        // The reason is the request's own: the relationship is a member of the selected catalogues.
        val derived = graph.filter(member, null, null).any { it.predicate.localName == "derivationCertainty" } ||
            listOf(graph.filter(member, null, null), graph.filter(source, predicate, target),
                graph.filter(source, link, member)).any { statements ->
                statements.any { it.context?.stringValue()?.endsWith("/graph/derived") == true }
            }
        if (derived) throw GenerationFailure.single("derived-relationship",
            "$member is derived: it has a derivation certainty or is kept in a derived graph. " +
                "A derived relationship needs a separate review. Leave it out of the review's catalogues.")
        require(reified.size <= 1 && reified.all {
            it is TripleTerm && it.subject == source && it.predicate == predicate && it.getObject() == target
        }) { "Conflicting reified relationship" }
        return ReviewEdge(member, source, predicate, link, target)
    }
}
