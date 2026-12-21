package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.rio.RDFFormat
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An organization's module: its digest, what reading it refuses, and `la-generate module check`. */
class ModuleTest {
    @TempDir lateinit var dir: File

    /** A copy of the synthetic module, to change. */
    private val folder get() = File(dir, "acme-services").apply {
        if (!exists()) File("examples/modules/acme-services").copyRecursively(this)
    }
    private fun file(path: String) = File(folder, path)
    private val templates get() = file("acme-services-deliverable-templates.ttl")
    private val onto get() = file("acme-services-onto.ttl")
    private val manifest get() = file("module.json")
    private val json = ObjectMapper()

    private fun refused(code: String, vararg parts: String, action: () -> Unit) {
        val failure = assertFailsWith<GenerationFailure> { action() }
        assertTrue(failure.diagnostics.any { it.gap.code == code }, failure.diagnostics.toString())
        for (part in parts) assertContains(failure.summary, part)
    }

    private fun checked(): ModuleReport = Module.read(folder).let { MetaAssets.open(null, listOf(it)).check(it) }

    private fun editManifest(change: (MutableMap<String, Any?>) -> Unit) {
        @Suppress("UNCHECKED_CAST")
        val value = json.readValue(manifest, Map::class.java).toMutableMap() as MutableMap<String, Any?>
        change(value)
        manifest.writeText(json.writeValueAsString(value))
    }

    @Test
    fun `a question that needs another metamodel's ontology is checked with that metamodel imported`() {
        val questions = file("acme-services-questions.ttl")
        questions.writeText(questions.readText().replace("arch:requiresDataset arch:ModelDataset ;",
            "arch:requiresDataset arch:ModelAndMetamodelDataset ;\n    arch:requiresMetamodel <https://meta.linked.archi/arch-decision#> ;"))
        refused("dataset", "requires the ontology https://meta.linked.archi/arch-decision#",
            "import that metamodel (owl:imports) in the manifest of the module") { checked() }

        val metamodel = file("acme-services-metamodel.ttl")
        metamodel.writeText(metamodel.readText().replace("owl:imports <https://meta.linked.archi/core#> .",
            "owl:imports <https://meta.linked.archi/core#>, <https://meta.linked.archi/arch-decision/metamodel#> ."))
        assertEquals("acme-services", checked().id)
    }

    @Test
    fun `the digest is that of the listing sha256sum prints, and other files of the folder do not count`() {
        val module = Module.read(folder)
        val names = listOf("acme-services-deliverable-templates.ttl", "acme-services-metamodel.ttl",
            "acme-services-onto.ttl", "acme-services-questions.ttl", "layouts/service-brief.md.hbs", "module.json")
        assertEquals(names, module.files.keys.toList())
        val listing = names.joinToString("") { "${file(it).readBytes().sha256()}  $it\n" }
        assertEquals(listing, module.listing)
        assertEquals(listing.toByteArray().sha256(), module.digest)

        // A README, a hidden layout and a hidden folder are not the module's.
        file("NOTES.md").writeText("notes")
        file(".draft.md.hbs").writeText("{{sections}}")
        File(folder, ".git").mkdirs()
        file(".git/old.md.hbs").writeText("{{sections}}")
        assertEquals(module.digest, Module.read(folder).digest)

        // One byte of a layout is enough to change it, and so is a new layout.
        file("layouts/service-brief.md.hbs").appendText(" ")
        val changed = Module.read(folder).digest
        assertNotEquals(module.digest, changed)
        file("layouts/extra.md.hbs").writeText("{{sections}}")
        assertNotEquals(changed, Module.read(folder).digest)
    }

    @Test
    fun `the module's files are registered under its id and read against their own namespace`() {
        val module = Module.read(folder)
        val assets = MetaAssets.open(null, listOf(module))
        assertEquals(module.files.getValue("layouts/service-brief.md.hbs"),
            assets.registered("modules/acme-services/layouts/service-brief.md.hbs"))
        assertNull(assets.registered("modules/acme-services/module.json"))
        val definitions = assets.resolve(module.defines)
        assertEquals("modules/acme-services/acme-services-deliverable-templates.ttl",
            definitions.paths["https://example.org/acme-services/deliverable-templates#ServiceBrief"])
        assertTrue(assets.used.keys.any { it.startsWith("modules/acme-services/") })
        assertEquals("https://example.org/acme-services/onto#", module.base("acme-services-onto.ttl"))
    }

    @Test
    fun `a module that a run would read passes the check`() {
        val report = checked()
        assertEquals("acme-services", report.id)
        assertEquals("1.0.0", report.moduleVersion)
        assertEquals(Module.read(folder).digest, report.sha256)
        assertEquals(listOf("https://example.org/acme-services/metamodel#AcmeServicesMetamodel"), report.defines)
        val brief = report.templates.single()
        assertEquals("Service Brief", brief.label)
        assertEquals("layouts/service-brief.md.hbs", brief.layout)
        assertEquals(listOf("https://example.org/acme-services/questions#services"), report.review.getValue("questions"))
    }

    @Test
    fun `reading refuses a module json it cannot use, naming the field`() {
        manifest.delete()
        refused("invalid-module", "module.json is missing") { Module.read(folder) }
        manifest.writeText("{ \"id\": ")
        refused("invalid-module", "not valid JSON") { Module.read(folder) }
        File("examples/modules/acme-services/module.json").copyTo(manifest, overwrite = true)

        editManifest { it.remove("version") }
        refused("invalid-module", "\"version\"") { Module.read(folder) }
        editManifest { it["version"] = "1.0.0+5" }
        refused("invalid-module", "\"version\"") { Module.read(folder) }
        editManifest { it["version"] = "1.0.0"; it["id"] = "meta-acme" }
        refused("invalid-module", "meta-") { Module.read(folder) }
        editManifest { it["id"] = "acme services" }
        refused("invalid-module", "\"id\"") { Module.read(folder) }
        editManifest { it["id"] = "acme-services"; it["requires"] = listOf(3) }
        refused("invalid-module", "\"requires\"") { Module.read(folder) }
        editManifest { it["requires"] = listOf("meta-core"); it["review"] = mapOf("selects" to listOf("ABC")) }
        refused("invalid-module", "review.selects") { Module.read(folder) }
    }

    @Test
    fun `reading refuses a file outside the folder, hidden, missing or of another kind`() {
        fun asset(path: String, namespace: String = "https://example.org/acme-services/extra#") = editManifest {
            @Suppress("UNCHECKED_CAST")
            val assets = (it["assets"] as List<Map<String, String>>).toMutableList()
            assets.add(mapOf("file" to path, "namespace" to namespace))
            it["assets"] = assets
        }
        val original = manifest.readText()
        for (path in listOf("../outside.ttl", ".hidden/x.ttl", "notes.md", "/etc/x.ttl", "a\\b.ttl")) {
            manifest.writeText(original)
            asset(path)
            refused("invalid-module", "\"file\"") { Module.read(folder) }
        }
        manifest.writeText(original)
        asset("missing-onto.ttl")
        refused("invalid-module", "missing-onto.ttl is missing") { Module.read(folder) }

        manifest.writeText(original)
        File(dir, "elsewhere.ttl").writeText("")
        Files.createSymbolicLink(file("linked.ttl").toPath(), File(dir, "elsewhere.ttl").toPath())
        asset("linked.ttl")
        refused("invalid-module", "linked.ttl is a link") { Module.read(folder) }

        manifest.writeText(original)
        Files.createSymbolicLink(file("layouts/linked.md.hbs").toPath(), File(dir, "elsewhere.ttl").toPath())
        refused("invalid-module", "layouts/linked.md.hbs is a link") { Module.read(folder) }
    }

    @Test
    fun `a module describes its own namespaces only, never Meta's`() {
        val original = manifest.readText()
        for (namespace in listOf("https://meta.linked.archi/acme#", "https://meta.linked.archi/", "https://", "urn:acme:",
                "https://example.org/acme-services/onto")) {
            manifest.writeText(original.replace("https://example.org/acme-services/onto#", namespace))
            refused("invalid-module", "acme-services-onto.ttl", "Meta's") { Module.read(folder) }
        }
        manifest.writeText(original)
        onto.appendText("\narch:Element skos:altLabel \"Acme thing\"@en .\n")
        refused("module-namespace", "acme-services-onto.ttl", "https://meta.linked.archi/core#Element") { Module.read(folder) }
    }

    @Test
    fun `reading names the Turtle file and line it cannot parse, and wants a manifest`() {
        onto.appendText("\n:Broken a owl:Class ] .\n\n:Other a owl:Class .\n")
        refused("invalid-module", "acme-services-onto.ttl at line") { Module.read(folder) }
        File("examples/modules/acme-services/acme-services-onto.ttl").copyTo(onto, overwrite = true)

        editManifest {
            @Suppress("UNCHECKED_CAST")
            it["assets"] = (it["assets"] as List<Map<String, String>>).filterNot { a -> a["file"]!!.endsWith("-metamodel.ttl") }
        }
        refused("invalid-module", "-metamodel.ttl") { Module.read(folder) }
    }

    @Test
    fun `the check refuses what a run would refuse in a template, a layout or an approval`() {
        editManifest { it["requires"] = listOf("meta-acme") }
        refused("invalid-module", "meta-acme") { checked() }
        editManifest { it["requires"] = listOf("meta-core") }

        file("layouts/service-brief.md.hbs").renameTo(file("layouts/renamed.md.hbs"))
        refused("missing-layout", "layouts/service-brief.md.hbs") { checked() }
        file("layouts/renamed.md.hbs").writeText("# Only the services\n{{#with services}}{{/with}}\n")
        file("layouts/renamed.md.hbs").renameTo(file("layouts/service-brief.md.hbs"))
        refused("layout-omission", "Add count") { checked() }
        File("examples/modules/acme-services/layouts/service-brief.md.hbs")
            .copyTo(file("layouts/service-brief.md.hbs"), overwrite = true)

        val text = templates.readText()
        templates.writeText(text.replace("( acmeq:services )", "( acmeq:missing )"))
        refused("missing-question", "https://example.org/acme-services/questions#missing") { checked() }
        templates.writeText(text)

        editManifest {
            it["review"] = mapOf("questions" to listOf("https://meta.linked.archi/core-questions#model-inventory"))
        }
        refused("invalid-module", "core-questions#model-inventory", "its own questions only") { checked() }
        editManifest { it["review"] = mapOf("selects" to listOf("0".repeat(64))) }
        refused("invalid-module", "0".repeat(64)) { checked() }
        // An approved inline SELECT is named by the digest of its text, as the review policy compares it.
        val inline = templates.inputStream().parseLocal("https://example.org/", RDFFormat.TURTLE)
            .filter(null, arch("sectionQuery"), null).objects().single().stringValue().toByteArray().sha256()
        editManifest { it["review"] = mapOf("selects" to listOf(inline)) }
        assertEquals(listOf(inline), checked().review.getValue("selects"))
    }

    private fun command(vararg args: String): Triple<Int, String, String> {
        val out = StringWriter()
        val err = StringWriter()
        val code = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(*args)
        return Triple(code, out.toString(), err.toString())
    }

    @Test
    fun `module check prints the listing and the digest, or refuses with exit 1`() {
        val module = Module.read(folder)
        val (code, out, _) = command("module", "check", folder.path)
        assertEquals(0, code)
        assertTrue(out.startsWith(module.listing + "\n"))
        assertContains(out, "Module acme-services 1.0.0  SHA-256 ${module.digest}")
        assertContains(out, "Approved for a review  1 question, 1 inline SELECT")

        val (_, report, _) = command("module", "check", "--json", folder.path)
        assertEquals(module.digest, json.readTree(report).path("sha256").textValue())

        onto.appendText("\narch:Element skos:altLabel \"Acme thing\"@en .\n")
        val (refused, _, err) = command("module", "check", "--json", folder.path)
        assertEquals(1, refused)
        val error = json.readTree(err)
        assertEquals("failed", error.path("state").textValue())
        assertEquals("module-namespace", error.path("diagnostics").path(0).path("code").textValue())

        assertEquals(2, command("module").first)
        assertEquals(1, command("module", "check", File(dir, "nothing").path).first)
    }
}
