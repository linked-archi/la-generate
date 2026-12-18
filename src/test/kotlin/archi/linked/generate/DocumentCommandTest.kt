package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.CancellationException
import kotlin.test.*

class DocumentCommandTest {
    @TempDir lateinit var dir: File
    private val source = File("examples/reviews/architecture.trig")
    private val index = File("examples/reviews/scopes.json")
    private val base = "https://example.org/retail/"
    private val add = "ArchitectureDefinitionDocument"
    private val impact = "https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment"
    private val mapper = ObjectMapper()
    private val dest get() = dir.resolve("document")
    private fun review(cycle: String) = arrayOf("--scope-file", index.path, "--project",
        base + if (cycle == "r1") "returns" else "checkout", "--cycle", base + cycle)

    private fun generate(
        vararg options: String, expected: Int, model: File = source, template: String = add,
        format: String = "json", output: File = dest
    ): String {
        val out = StringWriter()
        val err = StringWriter()
        val code = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(
            "generate", "--model", model.path, "--template", template, "--output", output.path,
            "--format", format, "--json", "--meta", """{"date":"2026-12-16","author":"Review team"}""", *options)
        assertEquals(expected, code, err.toString())
        assertFalse("FOREIGN" in out.toString() + err.toString())
        if (code == 2) return err.toString()
        val success = code == 0 || code == 3
        assertEquals("", (if (success) err else out).toString())
        val summary = mapper.readTree((if (success) out else err).toString())
        assertEquals(1, summary["version"].asInt())
        assertEquals(mapOf(0 to "complete", 3 to "partial", 1 to "failed", 4 to "unsupported")[code], summary["state"].asText())
        if (!success) {
            assertFalse(summary.has("runId"))
            return summary["message"].asText()
        }
        assertEquals(output.readBytes().sha256(), summary["sha256"].asText())
        assertTrue(summary.path("runId").asText().matches(Regex("[a-f0-9]{64}")))
        assertNotEquals(summary["sha256"], summary["runId"])
        if (format == "json") {
            val saved = DocumentReader.read(output.readBytes())
            val body = mapper.readTree(output)
            assertEquals(summary["state"].asText(), saved.state)
            assertEquals(saved.id, summary["runId"].textValue())
            assertEquals(saved.id, body.path("runId").textValue())
            val steps = body.at("/inspection/templates/0/sections")
            for ((i, section) in saved.sections.withIndex()) {
                val metadata = body.at("/context/sections")[i]
                assertEquals(section.id, steps[i].path("sectionId").textValue())
                assertEquals(section.id, metadata.path("sectionId").textValue())
                if (steps[i].path("queryDigest").isTextual) {
                    assertEquals(section.results.single().id, metadata.path("occurrenceId").textValue())
                } else {
                    assertFalse(metadata.has("occurrenceId"))
                    val questions = body.at("/context/answers")[section.key]["questions"]
                    assertEquals(section.results.map { it.id }, questions.map { it.path("occurrenceId").textValue() })
                }
            }
        }
        return output.readText()
    }

    @Test fun `each delivery format uses the same restricted evidence and excludes other reviews`() {
        for (cycle in listOf("c1", "c2", "r1")) {
            val foreign = when (cycle) {
                "c1" -> listOf("refunds", "returns", "receipts", "r1-view", "c2-view")
                "c2" -> listOf("payment", "returns", "refunds", "c1-view", "r1-view")
                else -> listOf("shop", "checkout", "receipts", "c1-view", "c2-view")
            }
            val marked = dir.resolve("marked.trig").apply {
                writeText(source.readText() + """
                    ex:${foreign.first()} skos:prefLabel "FOREIGN" .
                    ex:${cycle}-view <http://schema.org/image> "FOREIGN" .
                    ex:model ex:note [ ex:secret "FOREIGN" ] .
                """)
            }
            for (fmt in listOf("json", "html", "markdown")) {
                val text = generate(*review(cycle), "--allow-partial", expected = 3, format = fmt, model = marked)
                for (id in foreign) assertFalse(base + id in text, "$cycle $fmt includes $id")
                assertFalse("FOREIGN" in text)
                assertContains(text, "$base$cycle-view")
                assertContains(text, "Partial draft")
                assertContains(text, "whole-model review")
                assertContains(text, "2026-12-16")
                assertContains(text, marked.readBytes().sha256())
                if (fmt == "json") {
                    val result = mapper.readTree(text)
                    assertEquals(21, result["questions"].asInt())
                    assertEquals(10, result["unavailable"].asInt())
                    assertEquals(6, result["inspection"]["templates"][0]["gaps"].size())
                    assertEquals("not-asked", result["context"]["answers"]["quality"]["questions"][0]["status"].asText())
                    assertEquals(0, result["inspection"]["scope"]["overlaps"].size())
                    assertEquals("partial", result["state"].asText())
                } else {
                    assertContains(text, "Read-only context")
                    assertContains(text, "10 not asked")
                    assertContains(text, "None in this review.")
                    assertContains(text, "No approved view in this review follows this viewpoint.")
                    assertFalse("None in this model." in text)
                    assertFalse("No view in the model follows this viewpoint." in text)
                    for (label in listOf("Shop", "Payment API", "Refunds", "Receipts")) {
                        val shown = when (cycle) {
                            "c1" -> label in listOf("Shop", "Payment API")
                            "c2" -> label in listOf("Shop", "Receipts")
                            else -> label in listOf("Refunds", "Payment API")
                        }
                        assertEquals(shown, label in text, "$cycle $fmt $label")
                    }
                }
            }
        }
    }

    @Test fun `whole model with seven viewpoints is complete and includes findings`() {
        val complete = dir.resolve("full.trig").apply {
            writeText(source.readText() + "\n" + File("examples/reviews/landscape-views.trig").readText())
        }
        val text = generate(expected = 0, model = complete, format = "html")
        assertContains(text, "Whole model")
        assertContains(text, "21 questions · 0 not asked")
        val run = mapper.readTree(generate(expected = 0, model = complete))
        val questions = run["context"]["answers"].flatMap { it["questions"] }
        assertEquals(21, questions.size)
        assertTrue(questions.any { it.path("isFinding").asBoolean() && it["status"].asText() == "answered" })
        assertTrue(questions.any { it["status"].asText() == "none-found" })
        assertTrue(questions.any { it["status"].asText() == "empty" })
        assertTrue(questions.none { it["truncated"].asBoolean() })
        val scoped = generate(*review("c1"), "--allow-partial", expected = 3, model = complete)
        assertEquals(6, mapper.readTree(scoped)["inspection"]["templates"][0]["gaps"].size())
        assertFalse("Commerce host" in scoped)
        assertFalse("Retail operations" in scoped)
    }

    @Test fun `invalid unknown or missing choices never replace an issue or execute an endpoint`() {
        dest.writeText("previous")
        assertContains(generate(*review("c1"), expected = 1), "--allow-partial")
        assertContains(generate("--scope-file", index.path, "--allow-partial", expected = 1), "--whole-model")
        generate("--cycle", base + "c1", expected = 1)
        generate(*review("c2"), "--whole-model", "--allow-partial", expected = 1)
        generate(*review("r1"), "--param", "focus=${base}shop", "--allow-partial", expected = 1, template = impact)
        generate(*review("r1"), "--allow-partial", expected = 1, template = impact)
        generate("--param", "focus=${base}unknown", "--allow-partial", expected = 1, template = impact)
        assertContains(generate("--param", "focus=${base}shop", "--param", "focus=${base}payment",
            "--allow-partial", expected = 1, template = impact), "only once")
        generate(*review("c1"), "--allow-partial", expected = 4, format = "pdf")
        generate("--endpoint", "https://example.org/", expected = 2)
        generate("--data", source.path, expected = 2)
        generate("--section", "100", "--allow-partial", expected = 1)
        assertEquals("previous", dest.readText())
        val copy = source.copyTo(dir.resolve("copy.trig"))
        generate("--allow-partial", expected = 1, model = copy, output = copy)
        assertContentEquals(source.readBytes(), copy.readBytes())
    }

    @Test fun `an option of the other way of calling the tool says where it belongs`() {
        dest.writeText("previous")
        fun refused(vararg arguments: String): String {
            val err = StringWriter()
            assertEquals(2, cli().setOut(PrintWriter(StringWriter(), true)).setErr(PrintWriter(err, true)).execute(*arguments))
            return err.toString().trim().lines().last()
        }
        val model = arrayOf("generate", "--model", source.path, "--template", add, "--output", dest.path)
        val replaced = mapOf(
            arrayOf("--data", source.path) to "--model", arrayOf("--data-files", source.path) to "--model",
            arrayOf("--template-file", source.path) to "--template", arrayOf("--template-id", add) to "--template",
            arrayOf("--hbs", "layout.hbs") to "--assets", arrayOf("--templates-dir", dir.path) to "--assets",
            arrayOf("--params", "{}") to "--param name=IRI", arrayOf("--output-dir", dir.path) to "--output",
            arrayOf("--endpoint=https://example.org/") to "without a command")
        for ((option, instead) in replaced) {
            val hint = refused(*model, *option)
            assertTrue(hint.startsWith("${option.first().substringBefore('=')} is not an option of la-generate generate. "), hint)
            assertContains(hint, instead)
        }
        assertContains(refused("list", "--model", source.path, "--data", source.path), "not an option of la-generate list")
        // Without a command, an option of the commands names them and shows the order.
        for (option in listOf("--model", "--scope-file", "--project", "--cycle", "--assets", "--manifest")) {
            val hint = refused(option, "value", "--template-id", add, "--output", dest.path)
            assertTrue(hint.startsWith("$option is an option of la-generate list, inspect and generate. "), hint)
            assertContains(hint, "la-generate generate --model FILE")
        }
        for (flag in listOf("--whole-model", "--allow-partial", "--json")) assertContains(refused(flag), "$flag is an option of")
        // An option that neither knows gets the parser's message alone.
        assertFalse("is an option of" in refused("--unheard-of"))
        assertFalse("is not an option of" in refused(*model, "--unheard-of"))
        assertEquals("previous", dest.readText())
    }

    @Test fun `whole model impact and a selected excerpt carry different authority`() {
        val focus = "focus=${base}payment"
        val impactDoc = generate("--whole-model", "--scope-file", index.path, "--param", focus,
            "--allow-partial", expected = 3, template = impact, format = "markdown")
        assertContains(impactDoc, "Serving | Shop")
        assertContains(impactDoc, "Serving | Refunds")
        val review = generate(*review("r1"), "--param", focus, "--allow-partial",
            expected = 3, template = impact, format = "markdown")
        assertFalse("Shop" in review)
        assertContains(review, "whole-model review")
        val excerpt = generate(*review("r1"), "--section", "5", expected = 0, format = "markdown")
        assertContains(excerpt, "Section 5 only")
        assertFalse("Shop" in excerpt)
        assertContains(excerpt, "2 questions · 0 not asked")
    }

    @Test fun `the same template slots survive excerpts and review changes while request identities differ`() {
        fun read(cycle: String, vararg options: String, expected: Int) =
            DocumentReader.read(generate(*review(cycle), *options, expected = expected).toByteArray())
        val drafts = listOf("c1", "c2", "r1").map { read(it, "--allow-partial", expected = 3) }
        val excerpt = read("r1", "--section", "5", expected = 0)
        assertEquals(4, (drafts + excerpt).map { it.id }.distinct().size)
        for (draft in drafts) {
            assertEquals(List(6) { "missing-view" }, draft.gaps.map { it.code })
            val slots = draft.sections.flatMap { it.results }.map { it.id }
            assertEquals(21, slots.distinct().size)
            val section = draft.sections.single { it.order == 5 }
            assertEquals(excerpt.sections.single().id, section.id)
            assertEquals(excerpt.sections.single().results.map { it.id }, section.results.map { it.id })
        }
    }

    @Test fun `a receipt identifies the request across paths while the chosen format changes it`() {
        fun receipt(format: String, name: String): String {
            val out = StringWriter()
            val code = cli().setOut(PrintWriter(out, true)).execute("generate", "--model", source.path,
                "--template", add, *review("r1"), "--section", "5", "--format", format, "--json",
                "--meta", """{"date":"2026-12-16","author":"Review team"}""", "--output", dir.resolve(name).path)
            assertEquals(0, code)
            return mapper.readTree(out.toString()).required("runId").textValue()
        }
        val markdown = receipt("markdown", "one.md")
        assertEquals(markdown, receipt("markdown", "two.md"))
        val json = receipt("json", "one.json")
        assertEquals(DocumentReader.read(File("src/test/resources/golden/section5-v1.json").readBytes()).id, json)
        assertEquals(3, setOf(markdown, json, receipt("html", "one.html")).size)
    }

    @Test fun `a relationship of a packaged extension is read for a model that conforms to it`() {
        val conforms = "ex:model arch:modelConformsToMetamodel admm:ArchitectureDecisions ."
        val decisions = dir.resolve("decisions.trig").apply {
            writeText(source.readText() + File("examples/reviews/decisions.trig").readText())
        }
        assertContains(decisions.readText(), conforms)
        fun assessment(model: File): String {
            generate("--param", "focus=${base}refunds", "--allow-partial", expected = 3, model = model,
                template = impact, format = "markdown")
            return dest.readText()
        }
        val text = assessment(decisions)
        assertContains(text, "| incoming | Related Concept | ADR 7: Refunds are paid through the Payment API |")
        assertContains(text, "| outgoing | Associated Issue | Refunds wait for the nightly batch |")
        assertContains(text, "| incoming | Serving | Payment API |")
        // The conformance of the model selects the definitions. The statements alone do not.
        val other = assessment(dir.resolve("other.trig").apply { writeText(decisions.readText().replace(conforms, "")) })
        assertContains(other, "| incoming | Serving | Payment API |")
        assertFalse("ADR 7" in other || "nightly batch" in other)
    }

    @Test fun `the same frozen inputs reproduce after a shared service changes`() {
        fun render(file: File) = generate(*review("r1"), "--allow-partial", expected = 3, model = file)
        val before = render(source)
        val next = dir.resolve("revision.trig").apply { writeText(source.readText().replace("Payment API", "Payment v2")) }
        val after = render(next)
        assertContains(before, "Payment API")
        assertContains(after, "Payment v2")
        assertNotEquals(DocumentReader.read(before.toByteArray()).id, DocumentReader.read(after.toByteArray()).id)
        assertFalse("Payment v2" in before)
        assertEquals(before, render(source))
        assertEquals(mapper.readTree(before)["inspection"]["scope"], mapper.readTree(after)["inspection"]["scope"])
    }

    @Test fun `a document has the same bytes where the platform ends a line with a carriage return`() {
        val java = java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val other = GenerationWorker(processBuilder = {
            ProcessBuilder(java, "-Dline.separator=\r\n", "-cp", System.getProperty("java.class.path"), WorkerMain::class.java.name)
        })
        fun issue(worker: GenerationWorker, format: String, output: File): ByteArray {
            val code = cli(worker).setOut(PrintWriter(StringWriter())).setErr(PrintWriter(StringWriter())).execute(
                "generate", "--model", source.path, *review("r1"), "--template", add, "--section", "5",
                "--format", format, "--meta", """{"date":"2026-12-16"}""", "--output", output.path)
            assertEquals(0, code, format)
            return output.readBytes()
        }
        for (format in listOf("json", "markdown", "html")) {
            val usual = issue(GenerationWorker(), format, dir.resolve("usual.$format"))
            val written = issue(other, format, dir.resolve("other.$format"))
            assertFalse('\r'.code.toByte() in written, format)
            assertContentEquals(usual, written, format)
        }
    }

    @Test fun `cancellation preserves the previous document and cleans up temporary output`() {
        dest.writeText("previous")
        try {
            Thread.currentThread().interrupt()
            assertContains(generate(*review("r1"), "--section", "5", expected = 1), "cancelled")
            assertFailsWith<CancellationException> { publishFiles(mapOf(dest to "replacement")) }
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
        assertEquals("previous", dest.readText())
        assertEquals(listOf(dest), dir.listFiles()!!.toList())
    }

    @Test fun `the model cannot rename a metamodel term or add markup through any name it supplies`() {
        val hostile = "!A <img src=x onerror=alert(1)> ![x](https://evil.example/p.png) [y](https://evil.example) `z`"
        val literal = "\"\"\"$hostile\"\"\""
        val terms = listOf("viewpoints#LayeredViewpoint", "viewpoints#Consistency", "onto#ApplicationComponent",
            "onto#Serving", "questions#elements-by-domain")
        val renamed = "\n@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n" + terms.joinToString("\n") {
            "<https://meta.linked.archi/archimate4/$it> skos:prefLabel $literal@en ; rdfs:label $literal ."
        }
        val whole = dir.resolve("renamed.trig").apply {
            writeText(source.readText().replace("\"Shop\"@en", "$literal@en") +
                File("examples/reviews/landscape-views.trig").readText() + renamed)
        }
        // A review member can even carry a metamodel IRI. The verified name still applies.
        val member = dir.resolve("member.trig").apply {
            writeText(source.readText().replace("\"Refunds\"@en", "$literal@en") + renamed +
                "\nam4:ApplicationComponent a am4:ApplicationComponent ; arch:inModel ex:model ; arch:inView ex:r1-change, ex:r1-view .")
        }
        for (fmt in listOf("markdown", "html")) {
            val documents = listOf(generate(expected = 0, model = whole, format = fmt),
                generate(*review("r1"), "--allow-partial", expected = 3, model = member, format = fmt))
            for (text in documents) {
                // Markdown syntax is plain text in HTML. There the risk is an element or an attribute.
                val markup = if (fmt == "html") listOf("<img", "href=\"https://evil", "src=", "onerror=")
                    else listOf("<img", "![x]", "[y](", "](https://evil", "`z`")
                for (syntax in markup) assertFalse(syntax in text, "$fmt $syntax")
                // The model's own element keeps the text it was given, as text.
                assertContains(text, "!A &lt;img src")
                assertContains(text, if (fmt == "html") "<em>Viewpoint:</em> Layered Viewpoint" else "*Viewpoint:* Layered Viewpoint")
                assertContains(text, "Application Component")
                assertFalse(Regex("Viewpoint:.*!A").containsMatchIn(text), fmt)
                assertFalse(Regex("\\| !A[^|]*\\| !A").containsMatchIn(text), "$fmt names a type as the model renamed it")
            }
            assertContains(documents.first(), "Serving")
        }
    }

    @Test fun `a label stays text and cannot introduce an embedded attachment`() {
        val changed = dir.resolve("label.trig").apply {
            writeText(source.readText().replace("Payment API", "<img src='x'> ![photo](https://example.org/i)"))
        }
        for (fmt in listOf("markdown", "html")) {
            val text = generate(*review("r1"), "--allow-partial", expected = 3, model = changed, format = fmt)
            assertFalse("<img" in text)
            assertContains(text, "&lt;img")
            if (fmt == "markdown") assertFalse("![photo]" in text)
        }
    }
}
