package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.vocabulary.OWL
import org.eclipse.rdf4j.rio.RDFFormat
import java.io.File
import java.util.Properties

/**
 * A model can select manifests, but only the distribution lock and the modules named on the command
 * line can supply executable definitions. A module's files are registered as `modules/<id>/<path>`
 * with the digests they had when the module was read.
 */
internal class MetaAssets private constructor(
    private val files: Map<String, String>,
    private val read: (String) -> ByteArray,
    val revisions: Map<String, String>,
    val inventory: String,
    private val extensions: String?,
    val modules: List<Module> = emptyList()
) {
    /** The files that the request depends on. Their digests are part of its identity. */
    val used = sortedMapOf<String, String>()
    private val selected = mutableSetOf<String>()

    /** The modules whose definitions the model selected, in the order of their ids. A module given and
     * not selected is not among them: only its manifest was read. */
    val modulesRead: List<RecordedModule> get() = selectedModules.map { it.recorded }

    private val selectedModules get() = modules.filter { MODULES + it.id in selected }.sortedBy { it.id }

    /**
     * What a project review of [template] may ask: the questions the distribution approves, and each
     * selected module's approvals of its own questions. A module's approved inline SELECTs count only
     * in a template of that module, since the digest of a query's text names no template.
     */
    fun policy(scoped: Boolean, template: String, definitions: Definitions): ExecutionPolicy {
        val owner = definitions.paths[template]?.let { module(it)?.first }
        return ExecutionPolicy(scoped, listOf(ExecutionPolicy.distribution) + selectedModules.map { module ->
            Approval("${module.id} ${module.version}", module.reviewQuestions.toSet(),
                if (module == owner) module.reviewSelects.toSet() else emptySet())
        })
    }

    /** The digest this set registers for a file, read or not. */
    fun registered(path: String): String? = files[path]

    /** The packaged extension or the module a file belongs to: what a model selects as a whole. */
    private fun group(path: String): String? = when {
        path.startsWith(MODULES) -> MODULES + path.removePrefix(MODULES).substringBefore('/')
        extensions != null && path.startsWith(extensions) -> path.substringBeforeLast('/')
        else -> null
    }

    /**
     * For a file of a packaged extension or of a module that the model has not selected, that extension
     * or module. Only its manifest is read then, to learn which metamodels it defines. Its files become
     * inputs of a request when a model conforms to it, so the request of another model keeps its identity
     * when the distribution holds one more extension, or a module is given that it does not use. A stage
     * names no directory of extensions: it is read whole.
     */
    private fun unselected(path: String): String? = group(path)?.takeIf { it !in selected }

    private fun verified(path: String): ByteArray {
        val hash = requireNotNull(files[path]) { "Unregistered dependency $path" }
        val bytes = read(path)
        require(bytes.sha256() == hash) { "Checksum mismatch for $path. Prepare the locked assets again." }
        return bytes
    }

    private fun bytes(path: String): ByteArray = verified(path).also { used[path] = files.getValue(path) }

    private fun module(path: String): Pair<Module, String>? = if (!path.startsWith(MODULES)) null else {
        val id = path.removePrefix(MODULES).substringBefore('/')
        modules.single { it.id == id } to path.removePrefix("$MODULES$id/")
    }

    private fun parse(path: String, bytes: ByteArray) = bytes.inputStream().parseLocal(
        module(path)?.let { (module, file) -> module.base(file) } ?: "https://meta.linked.archi/$path", RDFFormat.TURTLE)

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
                "Unknown metamodel $id. Check conformance and supply a compatible --assets stage, " +
                    "or give the module that defines it with --module."
            }
            waiting[id]?.let { path ->
                used[path] = files.getValue(path)
                selected.add(requireNotNull(group(path)))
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
        private const val MODULES = "modules/"

        private fun resource(path: String): ByteArray =
            requireNotNull(MetaAssets::class.java.getResourceAsStream("/catalogue/$path")) {
                "Missing installed resource $path"
            }.use { it.readBytes() }

        fun open(stage: File?, modules: List<Module> = emptyList()): MetaAssets {
            val assets = distribution(stage)
            if (modules.isEmpty()) return assets
            require(assets.files.keys.none { it.startsWith(MODULES) }) { "The verified assets hold a folder named $MODULES" }
            checkTogether(modules, assets.revisions.keys)
            val files = assets.files + modules.flatMap { module ->
                module.files.filterKeys { it != Module.MANIFEST }.map { (path, digest) -> "$MODULES${module.id}/$path" to digest }
            }
            fun read(path: String): ByteArray = if (!path.startsWith(MODULES)) assets.read(path) else {
                val id = path.removePrefix(MODULES).substringBefore('/')
                modules.single { it.id == id }.read(path.removePrefix("$MODULES$id/"))
            }
            return MetaAssets(files, ::read, assets.revisions, assets.inventory, assets.extensions, modules)
        }

        private fun refuse(message: String): Nothing = throw GenerationFailure.single("invalid-module", message)

        /**
         * Modules given together: one of each id, no namespace of one inside another's, and what each
         * requires there, among Meta's modules of this build or the modules given. A module describes
         * its own namespaces only, and none of Meta's, so no IRI is then defined twice.
         */
        private fun checkTogether(modules: List<Module>, meta: Set<String>) {
            for ((index, module) in modules.withIndex()) {
                for (other in modules.drop(index + 1)) {
                    if (other.id == module.id) refuse("Two modules are named ${module.id}. Give each module once.")
                    for (a in module.namespaces) for (b in other.namespaces) {
                        if (a.startsWith(b) || b.startsWith(a)) refuse("Modules ${module.id} and ${other.id} both " +
                            "describe ${minOf(a, b)}. Give each namespace to one module.")
                    }
                }
                for (required in module.requires) {
                    if (required !in meta && modules.none { it.id == required }) refuse("Module ${module.id} requires " +
                        "$required, which is neither one of Meta's modules in this build nor a module given with --module.")
                }
            }
        }

        private fun distribution(stage: File?): MetaAssets {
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
