package archi.linked.generate

import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.RDFParseException
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.Arrays

/**
 * An organization's module: a folder with Meta's module.json, the Turtle files it names and the
 * layouts under it. Nothing is written into the folder. Its digest is that of its listing, one
 * `<sha256>  <path>` line for each of its files in the byte order of the paths, as sha256sum
 * prints them, so that anyone can compute it again without this tool. Other files of the folder,
 * a README or a hidden one, are not the module's and are never read.
 */
internal class Module private constructor(
    val id: String,
    val version: String,
    private val root: Path,
    val requires: List<String>,
    /** Each Turtle file module.json names, with the namespace it declares for it. */
    private val assets: Map<String, String>,
    /** Every file of the module with its digest, module.json included, in the order of the listing. */
    val files: Map<String, String>,
    val defines: List<IRI>,
    val reviewQuestions: List<String>,
    val reviewSelects: List<String>
) {
    val namespaces = assets.values.distinct().sorted()
    val listing = files.entries.joinToString("") { "${it.value}  ${it.key}\n" }
    val digest = listing.toByteArray().sha256()

    /** The bytes of one of its files, which must be those the module was read with. */
    fun read(path: String): ByteArray {
        val expected = requireNotNull(files[path]) { "$path is not a file of module $id" }
        val (bytes, actual) = file(root, path).readLocal(LIMIT_MIB) { it.readBytes() }
        if (actual != expected) throw GenerationFailure.single("module-changed",
            "$path of module $id changed while it was read. Run again.")
        return bytes
    }

    /** A Turtle file of the module is read against the namespace module.json declares for it. */
    fun base(path: String): String = assets[path] ?: namespaces.first()

    /** What a request that read the module records of it. */
    val recorded get() = RecordedModule(id, version, digest)

    companion object {
        const val MANIFEST = "module.json"
        const val LIMIT_MIB = 64
        private const val RESERVED = "https://meta.linked.archi/"
        val NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
        // A version takes the same characters as an id. Meta's module.json holds the versions under
        // previousVersions to these characters, so one rule covers every version in a manifest.
        val VERSION = NAME
        private val DIGEST = Regex("[0-9a-f]{64}")
        private val byBytes = Comparator<String> { a, b -> Arrays.compareUnsigned(a.toByteArray(), b.toByteArray()) }

        private fun invalid(message: String): Nothing = throw GenerationFailure.single("invalid-module", message)

        /** A file of the folder itself: no link, no path out of it. */
        private fun file(root: Path, path: String): File {
            val target = root.resolve(path).normalize()
            if (!target.startsWith(root) || !Files.exists(target, NOFOLLOW_LINKS)) invalid("$path is missing from the module's folder.")
            if (!Files.isRegularFile(target, NOFOLLOW_LINKS) || target.toRealPath() != target) {
                invalid("$path is a link or not a file. A module's files are files of its own folder.")
            }
            return target.toFile()
        }

        /** A path written with '/', inside the folder, with no hidden part and nothing a listing could not hold. */
        private fun safe(path: String) = path.isNotEmpty() && !path.startsWith('/') && '\\' !in path &&
            ':' !in path && path.none { it.isISOControl() } &&
            path.split('/').none { it.isEmpty() || it == "." || it == ".." || it.startsWith('.') }

        private fun text(node: JsonNode, field: String, rule: Regex, remedy: String): String {
            val value = node.get(field)?.takeIf { it.isTextual }?.textValue()
            if (value == null || !rule.matches(value)) invalid(remedy)
            return value
        }

        private fun strings(node: JsonNode?, field: String): List<String> {
            if (node == null || node.isNull) return emptyList()
            if (!node.isArray || node.any { !it.isTextual }) invalid("Give \"$field\" in module.json as a list of strings.")
            return node.map { it.textValue() }
        }

        private fun namespace(file: String, value: String?): String {
            val remedy = "Give $file a \"namespace\" of the organization's own: an absolute IRI ending in # or /, " +
                "outside $RESERVED, which is Meta's."
            if (value == null) invalid(remedy)
            val uri = try { URI(value) } catch (_: Exception) { invalid(remedy) }
            val meta = listOf(RESERVED, "http://meta.linked.archi/")
            if (!uri.isAbsolute || uri.host.isNullOrEmpty() || !(value.endsWith("#") || value.endsWith("/")) ||
                meta.any { value.startsWith(it, ignoreCase = true) || it.startsWith(value, ignoreCase = true) }) invalid(remedy)
            return value
        }

        fun read(folder: File): Module {
            if (!folder.isDirectory) invalid("Give the folder of a module, the one that holds its module.json.")
            val root = folder.toPath().toRealPath()
            val (manifest, manifestDigest) = try {
                file(root, MANIFEST).readLocal(1) { ObjectMapper().readTree(it) }
            } catch (e: JacksonException) {
                invalid("module.json is not valid JSON${e.location?.let { " at line ${it.lineNr}" }.orEmpty()}.")
            }
            if (manifest == null || !manifest.isObject) invalid("module.json holds one JSON object.")
            val id = text(manifest, "id", NAME, "Name the module with \"id\": letters, digits, '.', '_' and '-', " +
                "at most 64 characters.")
            if (id.startsWith("meta-")) invalid("Choose an \"id\" that does not start with meta-: that is how Meta names its modules.")
            val version = text(manifest, "version", VERSION, "Give the module a \"version\": letters, digits, " +
                "'.', '_' and '-', at most 64 characters.")
            val requires = strings(manifest.get("requires"), "requires").onEach {
                if (!NAME.matches(it)) invalid("Name each module in \"requires\" by its id, as meta-archimate.")
            }.distinct()

            val entries = manifest.get("assets")
            if (entries == null || !entries.isArray || entries.size() == 0) invalid("List the module's Turtle files in \"assets\".")
            val assets = sortedMapOf<String, String>(byBytes)
            for (entry in entries) {
                val path = entry.get("file")?.takeIf { it.isTextual }?.textValue()
                if (path == null || !safe(path) || !path.endsWith(".ttl")) {
                    invalid("Give each of \"assets\" a \"file\" inside the module's folder: a path with '/', " +
                        "no hidden part, ending in .ttl.")
                }
                if (assets.put(path, namespace(path, entry.get("namespace")?.takeIf { it.isTextual }?.textValue())) != null) {
                    invalid("module.json names $path twice.")
                }
            }

            val review = manifest.get("review")
            if (review != null && !review.isNull && !review.isObject) invalid("Give \"review\" as an object with \"questions\" and \"selects\".")
            val questions = strings(review?.get("questions"), "review.questions").onEach {
                if (runCatching { iri(it) }.isFailure) invalid("Name each question in \"review.questions\" by its full IRI.")
            }.distinct()
            val selects = strings(review?.get("selects"), "review.selects").onEach {
                if (!DIGEST.matches(it)) invalid("Give each of \"review.selects\" as the SHA-256 of an inline SELECT, in lower-case hex.")
            }.distinct()

            val namespaces = assets.values.distinct()
            // Whether each is one of the module's questions needs its definitions: module check asks.
            questions.firstOrNull { question -> namespaces.none { question.startsWith(it) } }?.let {
                invalid("review.questions names $it, outside the module's namespaces. A module approves its own " +
                    "questions only.")
            }
            val files = sortedMapOf<String, String>(byBytes)
            files[MANIFEST] = manifestDigest
            val defines = mutableListOf<IRI>()
            for ((path, base) in assets) {
                val (graph, digest) = try {
                    file(root, path).readLocal(LIMIT_MIB) { it.parseLocal(base, RDFFormat.TURTLE) }
                } catch (e: RDFParseException) {
                    val line = if (e.lineNumber > 0) " at line ${e.lineNumber}" else ""
                    invalid("Check the Turtle of $path$line.")
                }
                files[path] = digest
                for (subject in graph.subjects()) {
                    if (subject !is IRI) continue
                    val value = subject.stringValue()
                    if (namespaces.none { value.startsWith(it) || value == it.dropLast(1) }) {
                        throw GenerationFailure.single("module-namespace", "$path describes $value, outside the " +
                            "module's namespaces. A module describes its own IRIs only: leave the statement out, " +
                            "or declare the namespace in module.json if it is the organization's.")
                    }
                }
                if (path.endsWith("-metamodel.ttl")) defines.addAll(graph.individuals("Metamodel"))
            }
            for (path in layouts(root)) files[path] = file(root, path).readLocal(LIMIT_MIB) {
                it.transferTo(OutputStream.nullOutputStream())
            }.second
            if (defines.isEmpty()) invalid("Name the module's manifest in \"assets\": a file ending in -metamodel.ttl " +
                "that declares an arch:Metamodel.")
            return Module(id, version, root, requires, assets, files, defines.distinct().sortedBy { it.stringValue() },
                questions, selects)
        }

        /** Every .hbs file under the folder, without following links and leaving hidden ones out. */
        private fun layouts(root: Path): List<String> = Files.walk(root).use { walk ->
            walk.filter { it.fileName.toString().endsWith(".hbs") }.map { found ->
                val path = root.relativize(found).joinToString("/")
                when {
                    path.split('/').any { it.startsWith('.') } -> null
                    !safe(path) -> invalid("Rename $path: a layout's path holds no '\\', ':' or control character.")
                    !Files.isRegularFile(found, NOFOLLOW_LINKS) -> invalid("$path is a link or not a file. " +
                        "A module's files are files of its own folder.")
                    else -> path
                }
            }.toList().filterNotNull()
        }
    }
}

/**
 * A module a request read, as its issue block shows it and its saved result names it. The digest
 * covers every file of the module, module.json with its version among them, so it is the module's
 * part of the request's identity.
 */
internal data class RecordedModule(val id: String, val version: String, val sha256: String)

private val PIN = Regex("([A-Za-z0-9][A-Za-z0-9._-]{0,63})=([0-9a-fA-F]{64})")

/** `--module-sha256 id=SHA256`, each id once. A wrong form is a wrong command line. */
internal fun modulePins(arguments: List<String>, wrong: (String) -> Nothing): Map<String, String> =
    arguments.map { pin -> PIN.matchEntire(pin) ?: wrong("--module-sha256 takes id=SHA256: " +
        "the module's id and the 64 hexadecimal digits of its digest") }
        .associate { it.groupValues[1] to it.groupValues[2].lowercase() }.also {
            if (it.size != arguments.size) wrong("Give --module-sha256 once for each module")
        }

/**
 * The modules given with --module, each read and checked on its own, and held to the digests pinned
 * with --module-sha256: the one who issues a document can refuse any change since a digest was taken.
 */
internal fun readModules(folders: List<File>, pins: Map<String, String>): List<Module> {
    val modules = folders.map(Module::read)
    for ((id, expected) in pins) {
        val module = modules.firstOrNull { it.id == id } ?: throw GenerationFailure.single("module-digest",
            "--module-sha256 names $id, and no module of that id is given with --module.")
        if (module.digest != expected) throw GenerationFailure.single("module-digest", "Module $id has the digest " +
            "${module.digest}, not the $expected given with --module-sha256. Its files changed since that digest was taken.")
    }
    return modules
}

/** What `la-generate module check` reports of a module it would read. */
internal data class ModuleReport(
    val version: Int,
    val id: String,
    val moduleVersion: String,
    val sha256: String,
    val files: Map<String, String>,
    val defines: List<String>,
    val requires: List<String>,
    val templates: List<ModuleTemplate>,
    val review: Map<String, List<String>>
)

internal data class ModuleTemplate(val iri: String, val label: String, val formats: List<String>, val layout: String?)

/**
 * Check a module as a run that reads it would, without a model: the run's own inspection of each
 * template the module's metamodels own, against a model that holds nothing but its conformance.
 * What depends on a model, its members, views, selection or the values of parameters, is left to
 * the run.
 */
internal fun MetaAssets.check(module: Module): ModuleReport {
    val id = iri("urn:la-generate:module-check")
    val graph = LinkedHashModel().apply {
        add(id, RDF.TYPE, arch("Model"))
        module.defines.forEach { add(id, arch("modelConformsToMetamodel"), it) }
    }
    val inspector = checkedStep("missing-asset", "Check the module's manifest against the verified assets.") {
        Inspector(this, ModelInput(graph, id, "", module.defines, false))
    }
    val definitions = inspector.definitions
    val manifests = module.defines.map { it.stringValue() }.toSet()
    val owned = definitions.owners.filterValues { owners -> owners.any { it in manifests } }.keys.sorted()
    val diagnostics = mutableListOf<Diagnostic>()
    val inline = mutableSetOf<String>()
    definitions.missing.forEach { diagnostics.add(Diagnostic(Gap("blocked", "missing-asset", "$it. Check the manifest and asset set."))) }
    val templates = owned.map { template ->
        val first = inspector.inspect(Selection(true), template, emptyMap(), null, null).templates.single()
        val all = listOf(first) + first.formats.drop(1).map { format ->
            inspector.inspect(Selection(true), template, emptyMap(), format, null).templates.single()
        }
        diagnostics.addAll(all.flatMap { it.diagnostics }.filter { it.gap.code !in OF_A_MODEL && !it.excluded })
        inline.addAll(first.sections.mapNotNull { it.queryDigest })
        // The module's own layout by its path in the module's folder; null for a bundled one.
        ModuleTemplate(template, first.label, first.formats,
            first.layout?.takeIf { it.startsWith("modules/${module.id}/") }?.removePrefix("modules/${module.id}/"))
    }
    val questions = definitions.graph.filter(null, RDF.TYPE, arch("ModelQuestion")).subjects()
        .map { it.stringValue() }.filter { q -> module.namespaces.any { q.startsWith(it) } }.toSet()
    for (question in module.reviewQuestions.filter { it !in questions }) {
        diagnostics.add(Diagnostic(Gap("blocked", "invalid-module", "review.questions names $question, which is " +
            "no question of this module. A module approves its own questions only.")))
    }
    for (select in module.reviewSelects.filter { it !in inline }) {
        diagnostics.add(Diagnostic(Gap("blocked", "invalid-module", "review.selects names $select, which is the " +
            "SHA-256 of no inline SELECT of this module's templates.")))
    }
    val reported = diagnostics.distinct()
    if (reported.isNotEmpty()) {
        throw GenerationFailure(reported, reasons(reported, reported.map { it.gap }).joinToString(" "))
    }
    return ModuleReport(1, module.id, module.version, module.digest, module.files, manifests.sorted(), module.requires,
        templates, mapOf("questions" to module.reviewQuestions, "selects" to module.reviewSelects))
}

/** Diagnostics that a model, its selection or the values given to a run decide, not the module. */
private val OF_A_MODEL = setOf("selection-required", "invalid-scope", "missing-membership", "missing-parameter",
    "missing-binding", "missing-view")
