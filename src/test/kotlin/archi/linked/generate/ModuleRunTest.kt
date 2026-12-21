package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The model commands with an organization's module given as --module. */
class ModuleRunTest {
    @TempDir lateinit var dir: File
    private val json = ObjectMapper()

    private val module get() = File(dir, "acme-services").apply {
        if (!exists()) File("examples/modules/acme-services").copyRecursively(this)
    }
    private val model get() = File(dir, "acme-model.ttl").apply {
        writeText("""
            @prefix arch: <https://meta.linked.archi/core#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix acme: <https://example.org/acme-services/onto#> .
            @prefix ex:   <https://example.org/acme-model/> .
            ex:model a arch:Model ;
                arch:modelConformsToMetamodel <https://example.org/acme-services/metamodel#AcmeServicesMetamodel> .
            ex:booking a acme:Service ; skos:prefLabel "Booking" ; arch:inModel ex:model .
            ex:payments a acme:Service ; skos:prefLabel "Payments" ; arch:inModel ex:model .
        """.trimIndent())
    }

    private data class Run(val code: Int, val out: String, val err: String)

    private fun run(vararg args: String): Run {
        val out = StringWriter()
        val err = StringWriter()
        val code = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(*args)
        return Run(code, out.toString(), err.toString())
    }

    private fun brief(output: File, vararg extra: String) = run("generate", "--model", model.path, "--module", module.path,
        "--template", "ServiceBrief", "--whole-model", "--meta", Fixtures.DATE, "--output", output.path, *extra)

    @Test
    fun `a module's template is listed, ready and issued with the same bytes twice`() {
        val listed = run("list", "--model", model.path, "--module", module.path, "--whole-model")
        assertEquals(0, listed.code, listed.err)
        assertContains(listed.out, "Service Brief [ready]  https://example.org/acme-services/deliverable-templates#ServiceBrief")

        val inspected = run("inspect", "--model", model.path, "--module", module.path, "--whole-model",
            "--template", "ServiceBrief", "--json")
        val report = json.readTree(inspected.out)
        assertEquals("ready", report.at("/templates/0/readiness").textValue())
        assertEquals("modules/acme-services/layouts/service-brief.md.hbs", report.at("/templates/0/layout").textValue())
        assertTrue(report.path("assets").fieldNames().asSequence().any { it.startsWith("modules/acme-services/") })

        val first = File(dir, "first.md")
        val second = File(dir, "second.md")
        assertEquals(0, brief(first).code)
        assertEquals(0, brief(second).code)
        assertEquals(first.readText(), second.readText())
        // The section is under its result key with its questions, as the layouts guide says.
        assertContains(first.readText(), "| Service |\n| --- |\n| Booking |\n| Payments |")
        assertContains(first.readText(), "## 2. Service count\n\n2")
    }

    @Test
    fun `without the module the metamodel is unknown, and the remedy names --module`() {
        val refused = run("list", "--model", model.path)
        assertEquals(1, refused.code)
        assertContains(refused.err, "give the module that defines it with --module")
    }

    @Test
    fun `a module the model does not select changes neither the request nor the document`() {
        val source = File("examples/reviews/architecture.trig").path
        fun issue(output: File, vararg extra: String): String {
            val done = run("generate", "--model", source, "--whole-model", "--template",
                "https://meta.linked.archi/core-deliverable-templates#ArchitectureOverviewDocument", "--allow-partial",
                "--meta", Fixtures.DATE, "--format", "json", "--json", "--output", output.path, *extra)
            assertTrue(done.code == 0 || done.code == 3, done.err)
            return json.readTree(done.out).path("runId").textValue()
        }
        val without = File(dir, "without.json")
        val with = File(dir, "with.json")
        assertEquals(issue(without), issue(with, "--module", module.path))
        assertEquals(without.readText(), with.readText())
        assertFalse("modules/acme-services" in with.readText())
    }

    @Test
    fun `a pinned digest refuses a module that changed, and the run passes without the pin`() {
        val digest = Module.read(module).digest
        val output = File(dir, "brief.md")
        assertEquals(0, brief(output, "--module-sha256", "acme-services=$digest").code)
        assertEquals(0, brief(output, "--module-sha256", "acme-services=${digest.uppercase()}").code)

        File(module, "layouts/service-brief.md.hbs").appendText("\n")
        val refused = brief(output, "--module-sha256", "acme-services=$digest")
        assertEquals(1, refused.code)
        assertContains(refused.err, "Module acme-services has the digest ${Module.read(module).digest}, not the $digest")
        assertEquals(0, brief(output).code)

        assertContains(brief(output, "--module-sha256", "other=$digest").err, "--module-sha256 names other")
        assertEquals(2, brief(output, "--module-sha256", "acme-services=abc").code)
        assertEquals(2, brief(output, "--module-sha256", "acme-services=$digest", "--module-sha256", "acme-services=$digest").code)
    }

    @Test
    fun `modules given together have one id each, namespaces of their own, and what they require`() {
        val copy = File(dir, "copy").also { module.copyRecursively(it) }
        val twice = run("list", "--model", model.path, "--module", module.path, "--module", copy.path)
        assertEquals(1, twice.code)
        assertContains(twice.err, "Two modules are named acme-services")

        File(copy, "module.json").writeText(File(copy, "module.json").readText().replace("\"acme-services\"", "\"acme-copy\""))
        val overlap = run("list", "--model", model.path, "--module", module.path, "--module", copy.path)
        assertEquals(1, overlap.code)
        assertContains(overlap.err, "Modules acme-services and acme-copy both describe https://example.org/acme-services/")

        File(module, "module.json").writeText(File(module, "module.json").readText()
            .replace("\"requires\": [\"meta-core\"]", "\"requires\": [\"meta-core\", \"acme-base\"]"))
        val required = run("list", "--model", model.path, "--module", module.path)
        assertEquals(1, required.code)
        assertContains(required.err, "Module acme-services requires acme-base, which is neither one of Meta's modules")
    }

    @Test
    fun `the issue block names each module read, and its digest is part of the request`() {
        fun issue(name: String, format: String = "markdown"): Pair<String, String> {
            val output = File(dir, name)
            val done = brief(output, "--format", format, "--json")
            assertEquals(0, done.code, done.err)
            return json.readTree(done.out).path("runId").textValue() to output.readText()
        }
        val released = Module.read(module).digest
        val (first, markdown) = issue("first.md")
        assertContains(markdown, "\n- Module acme-services 1.0.0 `$released`\n- Request `$first`\n")
        val (inHtml, html) = issue("first.html", "html")
        assertContains(html, "<br>Module acme-services 1.0.0 <code>$released</code><br>Request <code>$inHtml</code>")

        val manifest = File(module, "module.json")
        manifest.writeText(manifest.readText().replace("\"version\": \"1.0.0\"", "\"version\": \"1.1.0\""))
        val next = Module.read(module).digest
        val (second, nextMarkdown) = issue("second.md")
        assertContains(nextMarkdown, "\n- Module acme-services 1.1.0 `$next`\n")
        assertNotEquals(first, second)

        // The same version with one file changed is another module.
        File(module, "layouts/service-brief.md.hbs").appendText("\n")
        val changed = Module.read(module).digest
        val (third, changedMarkdown) = issue("third.md")
        assertContains(changedMarkdown, "\n- Module acme-services 1.1.0 `$changed`\n")
        assertEquals(3, setOf(first, second, third).size)
        assertEquals(3, setOf(released, next, changed).size)
    }

    @Test
    fun `a saved result is rendered with the module it was made from, and refused without it`() {
        val result = File(dir, "brief.json")
        assertEquals(0, brief(result, "--format", "json").code)
        val digest = Module.read(module).digest
        val recorded = json.readTree(result).at("/inspection/modules")
        assertEquals("""[{"id":"acme-services","version":"1.0.0","sha256":"$digest"}]""", recorded.toString())

        val document = File(dir, "brief.md")
        val without = run("render", "--result", result.path, "--output", document.path)
        assertEquals(1, without.code)
        assertContains(without.err, "The result was made with module acme-services 1.0.0 of the digest $digest. " +
            "Give that module with --module.")
        assertFalse(document.exists())
        val with = run("render", "--result", result.path, "--output", document.path, "--module", module.path)
        assertEquals(0, with.code, with.err)
        assertContains(document.readText(), "| Booking |")
        assertContains(document.readText(), "\n- Module acme-services 1.0.0 `$digest`\n")

        // The layout is no file the JSON run read, and still a file of the module the result names.
        File(module, "layouts/service-brief.md.hbs").appendText("\n")
        val changed = run("render", "--result", result.path, "--output", document.path, "--module", module.path)
        assertEquals(1, changed.code)
        assertContains(changed.err, "The module given, acme-services 1.0.0, has the digest ${Module.read(module).digest}.")
    }

    @Test
    fun `a saved result names the modules whose files it read, and no other`() {
        val result = File(dir, "brief.json")
        assertEquals(0, brief(result, "--format", "json").code)
        val document = File(dir, "brief.md")
        fun edited(change: (ObjectNode) -> Unit): Run {
            val tree = json.readTree(result)
            change(tree.path("inspection") as ObjectNode)
            val copy = File(dir, "edited.json").apply { writeText(json.writeValueAsString(tree)) }
            return run("render", "--result", copy.path, "--output", document.path, "--module", module.path)
        }
        assertEquals(0, edited { }.code)
        document.delete()
        for ((change, reason) in listOf<Pair<(ObjectNode) -> Unit, String>>(
            { it: ObjectNode -> it.remove("modules"); Unit } to "The modules differ from the files the run read.",
            { it: ObjectNode -> (it.path("modules").path(0) as ObjectNode).put("version", "1.0.1"); Unit } to
                "The supplied runId does not match the recorded request.",
            { it: ObjectNode -> it.putArray("modules"); Unit } to "Expected a module in modules.",
        )) {
            val refused = edited(change)
            assertEquals(1, refused.code)
            assertContains(refused.err, reason)
            assertFalse(document.exists())
        }
    }

    // A project review of the Booking service: the project is an ArchiMate work package beside it.
    private val reviewed get() = File(dir, "review-model.ttl").apply {
        if (!exists()) writeText("""
            @prefix arch: <https://meta.linked.archi/core#> .
            @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
            @prefix am4:  <https://meta.linked.archi/archimate4/onto#> .
            @prefix acme: <https://example.org/acme-services/onto#> .
            @prefix ex:   <https://example.org/acme-model/> .
            ex:model a arch:Model ;
                arch:modelConformsToMetamodel <https://meta.linked.archi/archimate4/metamodel#ArchiMate4>,
                    <https://example.org/acme-services/metamodel#AcmeServicesMetamodel> .
            ex:booking-project a am4:WorkPackage ; skos:prefLabel "Booking rework"@en ; arch:inModel ex:model .
            ex:c1-change a arch:Catalog, arch:View ; arch:inModel ex:model ; skos:prefLabel "Booking changes"@en .
            ex:booking a acme:Service ; skos:prefLabel "Booking" ; arch:inModel ex:model ; arch:inView ex:c1-change .
            ex:payments a acme:Service ; skos:prefLabel "Payments" ; arch:inModel ex:model .
        """.trimIndent())
    }
    private val scopes get() = File(dir, "scopes.json").apply {
        if (!exists()) writeText("""{"version": 1, "model": "https://example.org/acme-model/model", "cycles": [{
            "project": "https://example.org/acme-model/booking-project", "cycle": "https://example.org/acme-model/c1",
            "owner": "Booking architect", "approver": "Service steward",
            "changeCatalog": "https://example.org/acme-model/c1-change", "views": []}]}""")
    }

    private fun review(output: File, vararg extra: String) = run("generate", "--model", reviewed.path,
        "--scope-file", scopes.path, "--project", "https://example.org/acme-model/booking-project",
        "--cycle", "https://example.org/acme-model/c1", "--meta", Fixtures.DATE, "--output", output.path, "--json", *extra)

    private fun editReview(questions: List<String>, selects: List<String>) {
        val manifest = File(module, "module.json")
        val tree = json.readTree(manifest) as ObjectNode
        tree.putObject("review").apply {
            putArray("questions").apply { questions.forEach(::add) }
            putArray("selects").apply { selects.forEach(::add) }
        }
        manifest.writeText(json.writeValueAsString(tree))
    }

    @Test
    fun `a project review asks the questions its module approves, and names whose approvals let it`() {
        val output = File(dir, "review.md")
        val done = review(output, "--module", module.path, "--template", "ServiceBrief")
        assertEquals(0, done.code, done.err)
        val receipt = json.readTree(done.out)
        assertEquals("complete", receipt.path("state").textValue())
        assertEquals("""["acme-services 1.0.0"]""", receipt.path("reviewApprovals").toString())
        val text = output.readText()
        assertContains(text, "- Approved views (0) None\n- Review approvals: acme-services 1.0.0\n")
        // Only the member under review.
        assertContains(text, "| Service |\n| --- |\n| Booking |\n\n## 2. Service count\n\n1")

        val html = File(dir, "review.html")
        assertEquals(0, review(html, "--module", module.path, "--template", "ServiceBrief", "--format", "html").code)
        assertContains(html.readText(), "<dt>Review approvals</dt><dd>acme-services 1.0.0</dd>")

        // Rendering works them out again from the module of the same digest.
        val result = File(dir, "review.json")
        assertEquals(0, review(result, "--module", module.path, "--template", "ServiceBrief", "--format", "json").code)
        assertFalse("acme-services 1.0.0\"" in result.readText())
        val rendered = File(dir, "rendered.md")
        val render = run("render", "--result", result.path, "--output", rendered.path, "--module", module.path, "--json")
        assertEquals(0, render.code, render.err)
        assertEquals("""["acme-services 1.0.0"]""", json.readTree(render.out).path("reviewApprovals").toString())
        assertContains(rendered.readText(), "- Review approvals: acme-services 1.0.0\n")

        // A review of the distribution's templates alone names no approvals, as before modules.
        val overview = File(dir, "overview.md")
        val distribution = review(overview, "--module", module.path, "--template",
            "https://meta.linked.archi/core-deliverable-templates#ArchitectureOverviewDocument", "--allow-partial")
        assertTrue(distribution.code == 0 || distribution.code == 3, distribution.err)
        assertFalse(json.readTree(distribution.out).has("reviewApprovals"))
        assertFalse("Review approvals" in overview.readText())
    }

    @Test
    fun `without the module's approval its question needs a whole-model review, and its SELECT is not run`() {
        val inline = Module.read(module).reviewSelects
        editReview(emptyList(), inline)
        val output = File(dir, "review.md")
        val unapproved = review(output, "--module", module.path, "--template", "ServiceBrief")
        assertEquals(0, unapproved.code, unapproved.err)
        val receipt = json.readTree(unapproved.out)
        assertEquals(1, receipt.path("unavailable").intValue())
        assertEquals("excluded", receipt.at("/diagnostics/0/state").textValue())
        assertEquals(Diagnostic.REVIEW_REQUIRED, receipt.at("/diagnostics/0/message").textValue())
        assertContains(output.readText(), "A project review never asks 1 of the 1 questions below")
        assertContains(output.readText(), "*Not asked:* ${Diagnostic.REVIEW_REQUIRED}")
        assertFalse("| Booking |" in output.readText())

        editReview(listOf("https://example.org/acme-services/questions#services"), emptyList())
        val refused = review(File(dir, "refused.md"), "--module", module.path, "--template", "ServiceBrief")
        assertEquals(4, refused.code)
        assertContains(refused.err, "This inline SELECT has no approved project scope policy.")
    }

    @Test
    fun `a module approves its own questions and SELECTs only`() {
        editReview(listOf("https://meta.linked.archi/core-questions#model-inventory"), emptyList())
        val distribution = review(File(dir, "review.md"), "--module", module.path, "--template", "ServiceBrief")
        assertEquals(1, distribution.code)
        assertContains(distribution.err, "review.questions names https://meta.linked.archi/core-questions#model-inventory, " +
            "outside the module's namespaces")

        // Another module whose template runs the same SELECT text, approved by acme-services only.
        File(module, "module.json").delete()
        File("examples/modules/acme-services/module.json").copyTo(File(module, "module.json"))
        val copy = File(dir, "acme-copy").also { target ->
            module.copyRecursively(target)
            target.walk().filter { it.isFile }.toList().forEach { file ->
                val text = file.readText().replace("acme-services", "acme-copy")
                    .replace("PREFIX acme: <https://example.org/acme-copy/onto#>", "PREFIX acme: <https://example.org/acme-services/onto#>")
                    .replace(Regex("\"selects\": \\[\"[0-9a-f]{64}\"]"), "\"selects\": []")
                File(file.parentFile, file.name.replace("acme-services", "acme-copy")).writeText(text)
                if ("acme-services" in file.name) file.delete()
            }
        }
        reviewed.writeText(reviewed.readText().replace("<https://example.org/acme-services/metamodel#AcmeServicesMetamodel> .",
            "<https://example.org/acme-services/metamodel#AcmeServicesMetamodel>, " +
                "<https://example.org/acme-copy/metamodel#AcmeServicesMetamodel> ."))
        val same = Module.read(module).reviewSelects.single()
        assertEquals(same, json.readTree(run("inspect", "--model", reviewed.path, "--module", module.path, "--module",
            copy.path, "--whole-model", "--template", "https://example.org/acme-copy/deliverable-templates#ServiceBrief",
            "--json").out).at("/templates/0/sections/1/queryDigest").textValue())
        val other = review(File(dir, "copy.md"), "--module", module.path, "--module", copy.path, "--template",
            "https://example.org/acme-copy/deliverable-templates#ServiceBrief")
        assertEquals(4, other.code, other.out)
        assertContains(other.err, "This inline SELECT has no approved project scope policy.")
    }

    @Test
    fun `the output is never written into a module's folder`() {
        val inside = File(module, "brief.md")
        val refused = brief(inside)
        assertEquals(1, refused.code)
        assertFalse(inside.exists())
        assertNotEquals("", refused.err)
    }
}
