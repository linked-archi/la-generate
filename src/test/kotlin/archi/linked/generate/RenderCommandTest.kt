package archi.linked.generate

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.*

/**
 * A structured result saved once gives each document format later, without the model: the
 * document its run would have written, under the request of the result. A result that disagrees
 * with itself, with its digest or with the assets is refused before a file is replaced.
 */
class RenderCommandTest {
    @TempDir lateinit var dir: File
    private val base = "https://example.org/retail/"
    private val source = File("examples/reviews/architecture.trig")
    private val index = File("examples/reviews/scopes.json")
    private val landscape = File("examples/reviews/landscape-views.trig")
    private val add = "ArchitectureDefinitionDocument"
    private val mapper = ObjectMapper()
    private val both = listOf("markdown", "html")
    private var files = 0

    private class Outcome(val exit: Int, val out: String, val err: String) {
        val code get() = ObjectMapper().readTree(err)["diagnostics"].single()["code"].asText()
    }

    private fun run(vararg arguments: String, worker: GenerationWorker? = null): Outcome {
        val out = StringWriter()
        val err = StringWriter()
        val exit = cli(worker).setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(*arguments)
        return Outcome(exit, out.toString(), err.toString())
    }

    private fun generate(
        model: File, format: String, vararg options: String, expected: Int, template: String = add
    ): File {
        val output = dir.resolve("generated-${files++}")
        val outcome = run("generate", "--model", model.path, "--template", template, "--format", format,
            "--meta", """{"date":"2026-12-18","author":"Review team"}""", "--output", output.path, *options)
        assertEquals(expected, outcome.exit, outcome.err)
        return output
    }

    private fun review(cycle: String) = arrayOf("--scope-file", index.path, "--project",
        base + if (cycle == "r1") "returns" else "checkout", "--cycle", base + cycle, "--allow-partial")

    /** Renders over an earlier file, to show what a refusal leaves in place. */
    private fun render(result: File, format: String, vararg options: String): Pair<Outcome, File> {
        val output = dir.resolve("rendered-${files++}").apply { writeText("previous") }
        return run("render", "--result", result.path, "--format", format, "--output", output.path, "--json", *options) to output
    }

    private fun edited(result: File, change: (ObjectNode) -> Unit): File {
        val document = mapper.readTree(result) as ObjectNode
        change(document)
        return dir.resolve("edited-${files++}.json").apply { writeBytes(mapper.writeValueAsBytes(document)) }
    }

    private fun JsonNode.questions() = at("/context/answers").flatMap { it["questions"] }

    @Test fun `a saved result gives each format the document its run would have written`() {
        val whole = dir.resolve("landscape.trig").apply { writeText(source.readText() + landscape.readText()) }
        // Names that would be markup, on every label of the model.
        val marked = dir.resolve("marked.trig").apply {
            var number = 0
            writeText(Regex("skos:prefLabel \"[^\"]*\"@en").replace(source.readText()) {
                "skos:prefLabel \"\"\"# <b>x</b> ![i](https://example.org/i) [l](https://example.org/l) `c` a|b *e* n${number++}\"\"\"@en"
            })
        }
        val core = "https://meta.linked.archi/core-deliverable-templates#"
        // The Returns review with a view for each required viewpoint: complete, with ten questions declared as never asked.
        val returns = dir.resolve("returns.trig").apply {
            writeText(source.readText() + File("examples/reviews/returns-views.trig").readText())
        }
        // A model that also conforms to the Architecture Decisions extension of the distribution.
        val decisions = dir.resolve("decisions.trig").apply {
            writeText(source.readText() + File("examples/reviews/decisions.trig").readText())
        }
        class Case(val model: File, val template: String, val exit: Int, val formats: List<String>, vararg val options: String)
        val cases = listOf("c1", "c2", "r1").map { Case(source, add, 3, both, *review(it)) } + listOf(
            Case(whole, add, 0, both),
            Case(returns, add, 0, both, "--scope-file", "examples/reviews/scopes-returns-views.json",
                "--project", base + "returns", "--cycle", base + "r1"),
            Case(source, add, 0, both, *review("r1"), "--section", "5"),
            Case(marked, add, 3, both, *review("r1")),
            Case(whole, core + "ArchitectureOverviewDocument", 3, both, "--allow-partial"),
            Case(source, core + "ChangeImpactAssessment", 3, listOf("markdown"), "--scope-file", index.path,
                "--whole-model", "--param", "focus=${base}payment", "--allow-partial"),
            Case(decisions, core + "ChangeImpactAssessment", 3, listOf("markdown"),
                "--param", "focus=${base}refunds", "--allow-partial"))
        val request = Regex("Request (`|<code>)[a-f0-9]{64}")
        for (case in cases) {
            val result = generate(case.model, "json", *case.options, expected = case.exit, template = case.template)
            val saved = mapper.readTree(result)
            val plan = saved.at("/inspection/templates/0")
            assertEquals(GENERATOR, saved["generator"].asText())
            for (format in case.formats) {
                val direct = generate(case.model, format, *case.options, expected = case.exit, template = case.template).readText()
                val consent = if (case.exit == 3) arrayOf("--allow-partial") else emptyArray()
                val (outcome, output) = render(result, format, *consent)
                assertEquals(case.exit, outcome.exit, outcome.err)
                assertEquals("", outcome.err)
                // The run of each format hashes its own request. Nothing else differs.
                assertEquals(1, request.findAll(direct).count())
                assertEquals(request.replace(direct) { "Request ${it.groupValues[1]}${saved["runId"].asText()}" }, output.readText(),
                    "${case.template} ${case.options.joinToString(" ")} as $format")
                val receipt = mapper.readTree(outcome.out)
                assertEquals(saved["runId"], receipt["runId"])
                assertEquals(saved["state"], receipt["state"])
                assertEquals(saved["policy"], receipt["policy"])
                assertEquals(saved["questions"], receipt["questions"])
                assertEquals(saved["unavailable"], receipt["unavailable"])
                assertEquals(plan["gaps"], receipt["gaps"])
                assertEquals(plan["diagnostics"] ?: mapper.createArrayNode(), receipt["diagnostics"])
                assertEquals(format, receipt["format"].asText())
                assertEquals(output.readBytes().sha256(), receipt["sha256"].asText())
                assertEquals(output.length(), receipt["bytes"].asLong())
                assertEquals(result.readBytes().sha256(), receipt["result"].asText())
            }
        }
    }

    @Test fun `a draft needs consent a format its declaration and a file its digest`() {
        val draft = generate(source, "json", *review("r1"), expected = 3)
        val (refused, kept) = render(draft, "html")
        assertEquals(1, refused.exit)
        assertEquals("", refused.out)
        assertEquals("previous", kept.readText())
        val report = mapper.readTree(refused.err)
        assertEquals("failed", report["state"].asText())
        assertFalse(report.has("runId") || report.has("sha256") || report.has("result"))
        assertContains(report["message"].asText(), "--allow-partial")
        assertEquals(mapper.readTree(draft).at("/inspection/templates/0/diagnostics"), report["diagnostics"])

        // The result itself is the structured format. PDF is not written by this build.
        for (format in listOf("json", "pdf")) {
            val (unsupported, earlier) = render(draft, format, "--allow-partial")
            assertEquals(4, unsupported.exit, unsupported.out)
            assertEquals("format", unsupported.code)
            assertContains(unsupported.err, "(markdown, html)")
            assertEquals("previous", earlier.readText())
        }
        val principles = generate(source, "json", "--allow-partial", expected = 3,
            template = "https://meta.linked.archi/archimate4/deliverable-templates#ArchitecturePrinciplesDocument")
        val (undeclared, earlier) = render(principles, "html", "--allow-partial")
        assertEquals(4, undeclared.exit, undeclared.out)
        assertEquals("unsupported", mapper.readTree(undeclared.err)["state"].asText())
        assertContains(undeclared.err, "(markdown)")
        assertEquals("previous", earlier.readText())
        assertEquals(3, render(principles, "markdown", "--allow-partial").first.exit)

        val digest = draft.readBytes().sha256()
        val (other, untouched) = render(draft, "markdown", "--allow-partial", "--sha256", principles.readBytes().sha256())
        assertEquals(1, other.exit)
        assertEquals("invalid-result", other.code)
        assertEquals("previous", untouched.readText())
        assertEquals(3, render(draft, "markdown", "--allow-partial", "--sha256", digest.uppercase()).first.exit)
        assertEquals(2, render(draft, "markdown", "--allow-partial", "--sha256", digest.dropLast(1)).first.exit)

        // The result is never its own destination.
        val onto = run("render", "--result", draft.path, "--output", draft.path, "--allow-partial", "--json")
        assertEquals(1, onto.exit)
        assertEquals("output", onto.code)
        assertEquals(digest, draft.readBytes().sha256())
        assertTrue(dir.listFiles()!!.none { it.name.startsWith(".la-generate-") })
    }

    @Test fun `a result that disagrees with itself or with the assets is not written`() {
        val draft = generate(source, "json", *review("r1"), expected = 3)
        fun refusal(file: File): String {
            val (outcome, output) = render(file, "markdown", "--allow-partial")
            assertEquals(1, outcome.exit, outcome.out)
            assertEquals("", outcome.out)
            assertEquals("previous", output.readText())
            return outcome.code
        }
        fun ObjectNode.meta() = at("/context/meta") as ObjectNode
        fun ObjectNode.answered() = questions().first { it["status"].asText() == "answered" } as ObjectNode
        val inconsistent = listOf<(ObjectNode) -> Unit>(
            { it.put("state", "complete") },
            { it.put("version", 2) },
            { it.put("runId", "0".repeat(64)) },
            { it.put("generator", "la-generate\n0.2.0") },
            { it.meta().put("status", "Complete") },
            { it.meta().put("review", false) },
            { it.meta().put("date", "yesterday") },
            { it.meta().remove("title") },
            // A row shown that the typed result does not hold, and one it holds that is not shown.
            { doc -> (doc.answered()["displayRows"] as ArrayNode).let { rows -> rows.add(rows[0].deepCopy<JsonNode>()) } },
            { doc -> (doc.answered()["displayRows"] as ArrayNode).remove(0) },
            { doc -> ((doc.answered()["displayRows"] as ArrayNode)[0] as ArrayNode).add("one more cell") },
            { doc -> (doc.answered()["rows"] as ArrayNode).remove(0) },
            { doc -> doc.answered().put("status", "not-asked") },
            // A model command embeds no image, so a result that names one was not written by one.
            { doc ->
                val view = doc.at("/context/answers").flatMap { it["views"] }.first() as ObjectNode
                view.put("image", "https://example.org/image.png")
            })
        for ((number, change) in inconsistent.withIndex()) {
            assertEquals("invalid-result", refusal(edited(draft, change)), "edit $number")
        }
        val receipt = dir.resolve("receipt.json").apply {
            writeText(run("generate", "--model", source.path, "--template", add, *review("r1"), "--format", "json",
                "--output", dir.resolve("unused.json").path, "--json").out)
        }
        val cut = dir.resolve("cut.json").apply { writeBytes(draft.readBytes().copyOf(4096)) }
        val twice = dir.resolve("twice.json").apply { writeBytes(draft.readBytes() + draft.readBytes()) }
        for (file in listOf(receipt, cut, twice, source)) assertEquals("invalid-result", refusal(file), file.name)

        // The request ID hashes the locks. Without it the reader derives the ID of the edited
        // request, and the assets of this build are what refuses it.
        assertEquals("changed-assets", refusal(edited(draft) {
            it.remove("runId")
            (it["inspection"] as ObjectNode).put("inventory", "0".repeat(64))
        }))
        assertEquals("changed-assets", refusal(edited(draft) {
            it.remove("runId")
            (it.at("/inspection/assets") as ObjectNode).put("core/core-onto.ttl", "0".repeat(64))
        }))
        // The same two questions in the other order are another plan than the template's.
        val excerpt = generate(source, "json", *review("r1"), "--section", "5", expected = 0)
        val reordered = edited(excerpt) { document ->
            document.remove("runId")
            val plan = document.at("/inspection/templates/0/sections/0/questions") as ArrayNode
            val answers = document.at("/context/answers/crossDomainOverview/questions") as ArrayNode
            for (list in listOf(plan, answers)) list.insert(0, list.remove(1))
            answers.forEach { (it as ObjectNode).remove("occurrenceId") }
        }
        assertEquals("changed-assets", refusal(reordered))
        assertEquals(0, render(excerpt, "markdown").first.exit)
    }

    @Test fun `a document says which build asked and which build wrote it`() {
        // An earlier result carries neither IDs nor a generator. Its IDs are derived again.
        val earlier = File("src/test/resources/golden/section5-v1.json")
        val recorded = DocumentReader.read(earlier.readBytes())
        assertNull(recorded.generator)
        val unnamed = "Rendered by $GENERATOR from a result that does not name its generator"
        for (format in both) {
            val (outcome, output) = render(earlier, format)
            assertEquals(0, outcome.exit, outcome.err)
            val text = output.readText()
            assertContains(text, unnamed)
            assertFalse("Generated by" in text)
            assertContains(text, "Request " + (if (format == "html") "<code>" else "`") + recorded.id)
            assertEquals(recorded.id, mapper.readTree(outcome.out)["runId"].asText())
            val occurrences = recorded.sections.single().results.map { it.id }
            if (format == "html") assertEquals(occurrences,
                Regex("data-occurrence-id=\"([a-f0-9]{64})\"").findAll(text).map { it.groupValues[1] }.toList())
            else assertEquals(occurrences.size, Regex("(?m)^\\*Question\\* `https://meta\\.linked\\.archi/").findAll(text).count())
        }
        val draft = generate(source, "json", *review("r1"), expected = 3)
        val other = edited(draft) { it.put("generator", "la-generate 0.1.9") }
        assertContains(render(other, "markdown", "--allow-partial").second.readText(),
            "\n- Generated by la-generate 0.1.9 · rendered by $GENERATOR\n")
        assertContains(render(other, "html", "--allow-partial").second.readText(),
            "<br>Generated by la-generate 0.1.9 · rendered by $GENERATOR</p>")
        // The same build wrote both: nothing to add.
        assertContains(render(draft, "markdown", "--allow-partial").second.readText(), "\n- Generated by $GENERATOR\n")
    }

    @Test fun `text in a saved result stays text when it is written`() {
        val hostile = "<img src=x onerror=alert(1)> ![i](https://evil.example/i) [l](javascript:x) `c` a|b *e*"
        val draft = generate(source, "json", *review("r1"), expected = 3)
        val changed = edited(draft) { document ->
            // The author is part of the request, so the ID of the edited request is derived.
            document.remove("runId")
            document.put("generator", hostile)
            (document.at("/context/meta") as ObjectNode).put("title", hostile).put("author", hostile)
            (document.at("/inspection/scope/selected") as ObjectNode).put("owner", hostile)
            (document.at("/context/sections/0") as ObjectNode).put("title", "# $hostile").put("description", "> $hostile")
            for (diagnostic in document.at("/inspection/templates/0/diagnostics")) {
                if (diagnostic["code"].asText() == "query-policy") (diagnostic as ObjectNode).put("message", "# $hostile")
            }
            for (answers in document.at("/context/answers")) {
                (answers["viewpoint"] as? ObjectNode)?.put("label", hostile)
                for (view in answers["views"]) (view["view"] as ObjectNode).put("label", "- $hostile")
                for (question in answers["questions"]) {
                    (question["question"] as ObjectNode).put("label", hostile)
                    if (question["status"].asText() == "not-asked") (question as ObjectNode).put("reason", "# $hostile")
                    for (row in question["displayRows"]) (row as ArrayNode).set(0, mapper.valueToTree<JsonNode>(hostile))
                }
            }
        }
        // The kind of each line, and each element in order: what a name could add to.
        fun lines(text: String) = text.lines().map { line ->
            listOf("### ", "## ", "# ", "| ", "- ", "> ").firstOrNull(line::startsWith) ?: if (line.isBlank()) "" else "text"
        }
        fun elements(text: String) = Regex("</?[a-zA-Z][a-zA-Z0-9]*").findAll(text).map { it.value }.toList()
        val markdown = render(changed, "markdown", "--allow-partial").second.readText()
        val page = render(changed, "html", "--allow-partial").second.readText()
        assertEquals(lines(render(draft, "markdown", "--allow-partial").second.readText()), lines(markdown))
        assertEquals(elements(render(draft, "html", "--allow-partial").second.readText()), elements(page))
        assertContains(markdown, "# &lt;img src=x onerror=alert(1)&gt; !&#91;i&#93;(https://evil.example/i)")
        assertFalse("- Rendered by" in markdown)
        assertContains(markdown, "- Generated by &lt;img src=x")
        for (mark in listOf("![", "](", "`c`", "*e*")) assertFalse(mark in markdown, mark)
        assertContains(page, "<h1>&lt;img src")
        assertContains(page, "Generated by &lt;img src")
        assertFalse("<img" in page)
    }

    @Test fun `the supervisor checks a rendered document before it replaces the earlier one`() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val classpath = System.getProperty("worker.test.classpath", System.getProperty("java.class.path"))
        val supervisor = GenerationWorker(120_000) {
            ProcessBuilder(java, "-Xmx256m", "-cp", classpath, WorkerMain::class.java.name)
        }
        val draft = generate(source, "json", *review("r1"), expected = 3)
        val issue = dir.resolve("issue.html").apply { writeText("previous") }
        val request = arrayOf("render", "--result", draft.path, "--format", "html", "--output", issue.path)
        val refused = run(*request, "--json", worker = supervisor)
        assertEquals(1, refused.exit, refused.out)
        assertEquals("", refused.out)
        assertEquals(mapper.readTree(draft).at("/inspection/templates/0/diagnostics"), mapper.readTree(refused.err)["diagnostics"])
        assertEquals("previous", issue.readText())

        val written = run(*request, "--json", "--allow-partial", worker = supervisor)
        assertEquals(3, written.exit, written.err)
        val receipt = mapper.readTree(written.out)
        assertEquals(issue.readBytes().sha256(), receipt["sha256"].asText())
        assertEquals(draft.readBytes().sha256(), receipt["result"].asText())
        assertEquals(mapper.readTree(draft)["runId"], receipt["runId"])
        // The worker writes what the same call writes in this JVM.
        assertEquals(render(draft, "html", "--allow-partial").second.readText(), issue.readText())

        val line = run(*request, "--allow-partial", worker = supervisor)
        assertEquals(3, line.exit, line.err)
        assertEquals("partial [html] ${issue.path} · 10 questions not asked", line.out.trim())
        val other = run(*request, "--allow-partial", "--sha256", "0".repeat(64), worker = supervisor)
        assertEquals(1, other.exit)
        assertContains(other.err, "--sha256")
        assertTrue(dir.listFiles()!!.none { it.name.startsWith(".la-generate-") }, dir.list()!!.joinToString())
    }

    @Test fun `an option of another command says where it belongs`() {
        val result = generate(source, "json", *review("r1"), "--section", "5", expected = 0)
        val output = dir.resolve("kept.md").apply { writeText("previous") }
        val unnamed = run("--result", result.path, "--output", output.path)
        assertEquals(2, unnamed.exit)
        assertContains(unnamed.err, "--result is an option of la-generate render. Name the command first")
        val misplaced = run("generate", "--model", source.path, "--template", add, "--output", output.path, "--sha256", "0".repeat(64))
        assertEquals(2, misplaced.exit)
        assertContains(misplaced.err, "--sha256 is an option of la-generate render.")
        // What the result records is not chosen again.
        for (option in listOf("--model", "--template", "--scope-file", "--project", "--whole-model", "--section",
            "--param", "--meta", "--data", "--template-file", "--hbs")) {
            val fixed = run("render", "--result", result.path, "--output", output.path, option, "value")
            assertEquals(2, fixed.exit, option)
            assertContains(fixed.err, "$option is not an option of la-generate render. The saved result fixes")
        }
        val unknown = run("render", "--result", result.path, "--output", output.path, "--no-such-option")
        assertEquals(2, unknown.exit)
        assertFalse("is not an option of" in unknown.err)
        assertEquals("previous", output.readText())
        assertEquals(0, run("render", "--result", result.path, "--output", output.path).exit)
        assertTrue(output.readText().startsWith("**Complete · Section 5 only** · 2026-12-18"))
    }
}
