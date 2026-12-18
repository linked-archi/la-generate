package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.vocabulary.OWL
import org.eclipse.rdf4j.rio.RDFFormat
import java.io.File
import java.util.Properties

/** A model can select manifests, but only the distribution lock can supply executable definitions. */
internal class MetaAssets private constructor(
    private val files: Map<String, String>,
    private val read: (String) -> ByteArray,
    val revisions: Map<String, String>,
    val inventory: String,
    private val extensions: String?
) {
    /** The files that the request depends on. Their digests are part of its identity. */
    val used = sortedMapOf<String, String>()
    private val selected = mutableSetOf<String>()

    /** The digest this set registers for a file, read or not. */
    fun registered(path: String): String? = files[path]

    /**
     * For a file of a packaged extension that the model has not selected, the directory of that extension.
     * Only its manifest is read then, to learn which metamodels it defines. Its files become inputs of a
     * request when a model conforms to it, so the request of another model keeps its identity when the
     * distribution holds one more extension. A stage names no directory of extensions: it is read whole.
     */
    private fun unselected(path: String): String? = path.substringBeforeLast('/').takeIf {
        extensions != null && path.startsWith(extensions) && it !in selected
    }

    private fun verified(path: String): ByteArray {
        val hash = requireNotNull(files[path]) { "Unregistered dependency $path" }
        val bytes = read(path)
        require(bytes.sha256() == hash) { "Checksum mismatch for $path. Prepare the locked assets again." }
        return bytes
    }

    private fun bytes(path: String): ByteArray = verified(path).also { used[path] = files.getValue(path) }

    private fun parse(path: String, bytes: ByteArray) =
        bytes.inputStream().parseLocal("https://meta.linked.archi/$path", RDFFormat.TURTLE)

    private fun paths(suffix: String) = files.keys.asSequence().filter {
        it.endsWith(suffix) && it.split('/').none { part -> part.startsWith(".") }
    }.sorted()

    private fun documents(suffix: String) = paths(suffix).filter { unselected(it) == null }
        .map { it to parse(it, bytes(it)) }

    fun layout(source: String, resource: String): Pair<String, String>? {
        require(resource.endsWith(".hbs") && !resource.startsWith('/') && ':' !in resource &&
            '\\' !in resource && ".." !in resource.split('/')) { "Invalid template resource $resource" }
        val path = source.substringBeforeLast('/') + "/" + resource
        if (path !in files) return null
        return path to bytes(path).decodeToString()
    }

    /** Index every individual in a shared document and follow declared manifest imports. */
    fun resolve(manifests: List<IRI>): Definitions {
        val graph = LinkedHashModel()
        val facts = LinkedHashModel()
        val owners = sortedMapOf<String, MutableSet<String>>()
        val paths = mutableMapOf<String, String>()
        val pending = manifests.toMutableSet()
        val sets = mutableSetOf<IRI>()
        val dependencies = mutableSetOf<IRI>()
        val resolved = mutableSetOf<IRI>()
        val available = mutableMapOf<IRI, Model>()
        val waiting = mutableMapOf<IRI, String>()
        for (path in paths("-metamodel.ttl")) {
            val extension = unselected(path)
            val doc = parse(path, if (extension == null) bytes(path) else verified(path))
            for (id in doc.individuals("Metamodel")) {
                require(available.put(id, doc) == null) { "Conflicting manifests for $id" }
                if (extension != null) waiting[id] = path
            }
        }
        while (pending.isNotEmpty()) {
            val id = pending.first()
            pending.remove(id)
            if (!resolved.add(id)) continue
            val doc = requireNotNull(available[id]) {
                "Unknown metamodel $id. Check conformance and supply a compatible --assets stage."
            }
            waiting[id]?.let { path ->
                used[path] = files.getValue(path)
                selected.add(path.substringBeforeLast('/'))
            }
            graph.addAll(doc)
            facts.addAll(doc)
            for (ref in doc.links(id, "hasDeliverableTemplate")) {
                owners.getOrPut(ref.stringValue()) { sortedSetOf() }.add(id.stringValue())
            }
            sets.addAll(doc.links(id, "hasQuestionSet"))
            dependencies.addAll(doc.links(id, "modelConcepts"))
            dependencies.addAll(doc.links(id, "architectureViewpoints"))
            dependencies.addAll(doc.links(id, "conceptClassification"))
            dependencies.addAll(doc.links(id, "referenceData"))
            val imports = doc.filter(null, OWL.IMPORTS, null).objects()
            pending.addAll(available.keys.filter { it in imports || iri(it.namespace) in imports })
        }
        for ((path, doc) in documents("-deliverable-templates.ttl")) {
            var include = false
            for (id in doc.individuals("DeliverableTemplate")) {
                val key = id.stringValue()
                if (path == "core/core-deliverable-templates.ttl") {
                    owners.getOrPut(key) { sortedSetOf() }.add(Questions.ARCH)
                }
                if (key !in owners) continue
                require(paths.put(key, path) == null) { "Conflicting template definitions for $key" }
                include = true
            }
            if (include) graph.addAll(doc)
        }
        require("core/core-deliverable-templates.ttl" in paths.values) { "Core templates are missing" }
        for ((path, doc) in documents("-questions.ttl")) {
            val ids = doc.individuals("QuestionSet")
            if (path == "core/core-questions.ttl" || ids.any { it in sets }) {
                graph.addAll(doc)
                sets.removeAll(ids.toSet())
            }
        }
        for (suffix in listOf("-viewpoints.ttl", "-onto.ttl", "-tax.ttl", "-reference-data.ttl")) {
            for ((path, doc) in documents(suffix)) {
                val matches = dependencies.filter { doc.contains(it, null, null) }
                if (matches.isNotEmpty() || path.startsWith("core/core-")) {
                    graph.addAll(doc)
                    facts.addAll(doc)
                    dependencies.removeAll(matches.toSet())
                }
            }
        }
        val missing = sets.map { "Missing question set $it" } + dependencies.map { "Missing semantic asset $it" }
        return Definitions(graph, owners, paths, missing, facts)
    }

    companion object {
        private fun resource(path: String): ByteArray =
            requireNotNull(MetaAssets::class.java.getResourceAsStream("/catalogue/$path")) {
                "Missing installed resource $path"
            }.use { it.readBytes() }

        fun open(stage: File?): MetaAssets {
            val pins = Properties().apply { load(resource("meta.properties").inputStream()) }
            fun entries(prefix: String) = pins.stringPropertyNames().filter { it.startsWith(prefix) }
                .associate { it.removePrefix(prefix) to pins.getProperty(it) }.toSortedMap()
            val revisions = entries("revision.")
            val inventory = pins.getProperty("inventory.sha256")
            val packaged = entries("fixture.").filterKeys { !it.startsWith("examples/") }
            if (stage == null) return MetaAssets(packaged, { resource("tree/$it") }, revisions, inventory, "extensions/")

            val root = stage.toPath().toRealPath()
            fun read(relative: String): ByteArray {
                val file = root.resolve(relative).normalize()
                require(file.startsWith(root) && file.toRealPath() == file) { "Invalid asset path $relative" }
                return file.toFile().readLocal(64) { it.readBytes() }.first
            }
            val bytes = read("inventory.json")
            require(bytes.sha256() == inventory) { "Inventory mismatch. Run ci/prepare_meta.py for this version." }
            val files = ObjectMapper().readTree(bytes).required("files").properties()
                .filter { it.key.startsWith("tree/") }
                .associate { it.key.removePrefix("tree/") to it.value.asText() } + entries("example.")
            return MetaAssets(files, { read("tree/$it") }, revisions, inventory, null)
        }
    }
}

internal data class Definitions(
    val graph: Model,
    val owners: Map<String, Set<String>>,
    val paths: Map<String, String>,
    val missing: List<String>,
    val facts: Model
) {
    fun select(name: String): String {
        if (name in owners) return name
        val matches = owners.keys.filter { Questions.localName(it) == name }
        if (matches.isEmpty()) throw GenerationFailure.single("missing-template",
            "Run list and choose an applicable template by its full IRI.")
        // The alternatives are known catalogue entries. Never echo an arbitrary argument.
        return matches.singleOrNull() ?: throw GenerationFailure.single("invalid-template",
            "Ambiguous template. Choose a full IRI from ${matches.sorted().joinToString()}.")
    }
}
