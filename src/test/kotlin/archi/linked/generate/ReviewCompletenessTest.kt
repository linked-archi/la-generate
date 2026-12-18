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
 * When the document of a review is complete: each viewpoint the template requires has an approved
 * view. A question that the policy keeps out of every review is declared, shown and counted, and
 * makes no draft. A missing view does, and so does an answer that is missing for another reason.
 */
class ReviewCompletenessTest {
    @TempDir lateinit var dir: File
    private val base = "https://example.org/retail/"
    private val source = File("examples/reviews/architecture.trig")
    private val views = File("examples/reviews/returns-views.trig")
    private val approved = File("examples/reviews/scopes-returns-views.json")
    private val unapproved = File("examples/reviews/scopes.json")
    private val mapper = ObjectMapper()
    private val model by lazy { dir.resolve("returns.trig").apply { writeText(source.readText() + views.readText()) } }
    private val never = "A project review never asks 10 of the 21 questions below: a separate whole-model review can."
    private var files = 0

    private class Outcome(val exit: Int, val out: String, val err: String, val file: File)

    private fun run(command: String, scopes: File, vararg options: String): Outcome {
        val out = StringWriter()
        val err = StringWriter()
        val file = dir.resolve("issue-${files++}").apply { writeText("previous") }
        val written = if (command == "generate") {
            arrayOf("--output", file.path, "--meta", """{"date":"2026-12-18","author":"Review team"}""")
        } else emptyArray()
        val exit = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(
            command, "--model", model.path, "--scope-file", scopes.path, "--project", base + "returns",
            "--cycle", base + "r1", "--template", "ArchitectureDefinitionDocument", *written, *options)
        return Outcome(exit, out.toString(), err.toString(), file)
    }

    private fun render(result: File, vararg options: String): Outcome {
        val out = StringWriter()
        val err = StringWriter()
        val file = dir.resolve("rendered-${files++}").apply { writeText("previous") }
        val exit = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(
            "render", "--result", result.path, "--output", file.path, "--json", *options)
        return Outcome(exit, out.toString(), err.toString(), file)
    }

    private fun edited(result: File, change: (ObjectNode) -> Unit): File {
        val document = mapper.readTree(result) as ObjectNode
        change(document)
        return dir.resolve("edited-${files++}.json").apply { writeBytes(mapper.writeValueAsBytes(document)) }
    }

    private fun JsonNode.plan() = at("/inspection/templates/0") as ObjectNode
    private fun JsonNode.notes() = map { "${it["code"].asText()} ${it["state"].asText()} ${it["severity"].asText()}" }

    /** The result as a build wrote it before a review could be complete: the same answers, with
     * each restricted question counted as missing evidence. */
    private fun ObjectNode.asWrittenEarlier() {
        put("state", "partial")
        (at("/context/meta") as ObjectNode).put("status", "Partial draft")
        plan().put("readiness", "incomplete")
        for (diagnostic in plan()["diagnostics"]) {
            (diagnostic as ObjectNode).put("state", "incomplete").put("severity", "warning")
        }
    }

    @Test fun `a review with a view for each required viewpoint is complete without consent`() {
        val inspected = mapper.readTree(run("inspect", approved, "--json").out).at("/templates/0")
        assertEquals("ready", inspected["readiness"].asText())
        assertTrue(inspected["gaps"].isEmpty)
        assertEquals(7, inspected["evidence"].count { it["views"].size() == 1 })
        val notes = inspected["diagnostics"]
        assertEquals(List(10) { "query-policy excluded info" }, notes.notes())
        assertTrue(notes.all { it["draftEligible"].asBoolean() })
        assertEquals(10, notes.map { it["occurrenceId"].asText() }.distinct().size)
        assertEquals(notes.map { it["question"].asText() }.distinct(), inspected["unavailableQuestions"].map { it.asText() })
        val listed = run("inspect", approved).out
        assertContains(listed, "Architecture Definition Document [ready]")
        assertEquals(10, Regex("(?m)^  Not asked in a project review  https://").findAll(listed).count())

        for (format in listOf("markdown", "html", "json")) {
            val issued = run("generate", approved, "--format", format, "--json")
            assertEquals(0, issued.exit, issued.err)
            assertEquals("", issued.err)
            val receipt = mapper.readTree(issued.out)
            assertEquals(listOf("complete", "21", "10"), listOf("state", "questions", "unavailable").map { receipt[it].asText() })
            assertTrue(receipt["gaps"].isEmpty)
            assertEquals(notes, receipt["diagnostics"])
            assertEquals(issued.file.readBytes().sha256(), receipt["sha256"].asText())
        }
        val text = run("generate", approved, "--format", "markdown")
        assertEquals("complete [markdown] ${text.file.path} · 10 questions not asked", text.out.trim())
        val markdown = text.file.readText()
        assertTrue(markdown.startsWith("**Complete** · 2026-12-18\n"))
        assertContains(markdown, "*2026-12-18 · Complete · v1.0 · Review team*")
        assertContains(markdown, never)
        assertContains(markdown, "\n21 questions · 10 not asked\n")
        assertEquals(10, Regex("(?m)^\\*Not asked:\\* This question requires a separate whole-model review\\.").findAll(markdown).count())
        assertFalse("Partial draft" in markdown || "Provide a matching view" in markdown)
        val page = run("generate", approved, "--format", "html").file.readText()
        assertContains(page, "<p><strong>Complete</strong> · 2026-12-18</p>")
        assertContains(page, never)
        assertFalse("Partial draft" in page)

        val result = run("generate", approved, "--format", "json").file
        val saved = mapper.readTree(result)
        assertEquals("complete", saved["state"].asText())
        assertEquals("Complete", saved.at("/context/meta/status").asText())
        assertEquals("ready", saved.plan()["readiness"].asText())
        assertEquals(notes, saved.plan()["diagnostics"])
        val unasked = saved.at("/context/answers").flatMap { it["questions"] }.filter { it["status"].asText() == "not-asked" }
        assertEquals(notes.map { it["occurrenceId"] to it["message"] }, unasked.map { it["occurrenceId"] to it["reason"] })
        val read = DocumentReader.read(result.readBytes())
        assertEquals(listOf("complete", 10, 10), listOf(read.state, read.unavailable, read.excluded))
        // The saved result gives the same complete document, again without consent.
        val rendered = render(result, "--format", "markdown")
        assertEquals(0, rendered.exit, rendered.err)
        val request = Regex("Request `[a-f0-9]{64}`")
        assertEquals(request.replace(markdown, "Request `${saved["runId"].asText()}`"), rendered.file.readText())
        assertEquals(notes, mapper.readTree(rendered.out)["diagnostics"])
    }

    @Test fun `a missing view makes a draft and what no review asks is no reason for it`() {
        // The same model before the six views were approved for the cycle.
        val inspected = mapper.readTree(run("inspect", unapproved, "--json").out).at("/templates/0")
        assertEquals("incomplete", inspected["readiness"].asText())
        assertEquals(List(6) { "missing-view incomplete warning" } + List(10) { "query-policy excluded info" },
            inspected["diagnostics"].notes())
        val refused = run("generate", unapproved, "--format", "markdown", "--json")
        assertEquals(1, refused.exit)
        assertEquals("previous", refused.file.readText())
        val refusal = mapper.readTree(refused.err)
        assertEquals(inspected["diagnostics"], refusal["diagnostics"])
        assertTrue(refusal["message"].asText().startsWith("Incomplete evidence. Provide a matching view for "))
        assertFalse("whole-model review" in refusal["message"].asText())
        val draft = run("generate", unapproved, "--format", "markdown", "--allow-partial")
        assertEquals(3, draft.exit, draft.err)
        val markdown = draft.file.readText()
        assertTrue(markdown.startsWith("**Partial draft** · 2026-12-18\n"))
        // A draft declares the same ten, beside the gaps that make it one.
        assertContains(markdown, never)
        assertEquals(6, Regex("(?m)^- Provide a matching view for ").findAll(markdown).count())

        // One view short of complete.
        val short = dir.resolve("short.json").apply {
            val index = mapper.readTree(approved)
            val listed = index.at("/cycles/2/views") as ArrayNode
            listed.remove(listed.indexOfFirst { it.asText() == base + "r1-technology" })
            mapper.writeValue(this, index)
        }
        val almost = mapper.readTree(run("inspect", short, "--json").out).at("/templates/0")
        assertEquals("incomplete", almost["readiness"].asText())
        assertEquals("Provide a matching view for https://meta.linked.archi/archimate4/viewpoints#TechnologyViewpoint.",
            almost["gaps"].single()["message"].asText())
        assertEquals(1, run("generate", short, "--format", "markdown").exit)
        assertEquals(3, run("generate", short, "--format", "markdown", "--allow-partial").exit)
    }

    @Test fun `an excerpt that a review never asks is complete and says what it leaves out`() {
        val issued = run("generate", approved, "--format", "markdown", "--section", "8")
        assertEquals(0, issued.exit, issued.err)
        val markdown = issued.file.readText()
        assertTrue(markdown.startsWith("**Complete · Section 8 only** · 2026-12-18\n"))
        assertContains(markdown, "A project review never asks 6 of the 6 questions below: a separate whole-model review can.")
        assertContains(markdown, "\n6 questions · 6 not asked\n")
        // An excerpt in which every question is asked declares nothing.
        val asked = run("generate", approved, "--format", "markdown", "--section", "5").file.readText()
        assertContains(asked, "\n2 questions · 0 not asked\n")
        assertFalse("never asks" in asked)
        // The whole model has no review policy: every question is asked.
        val whole = dir.resolve("whole.md")
        assertEquals(3, cli().setOut(PrintWriter(StringWriter(), true)).setErr(PrintWriter(StringWriter(), true)).execute(
            "generate", "--model", source.path, "--template", "ArchitectureDefinitionDocument", "--allow-partial",
            "--output", whole.path))
        assertContains(whole.readText(), "\n21 questions · 0 not asked\n")
        assertFalse("never asks" in whole.readText())
    }

    @Test fun `only a declared exclusion is an answer that may be missing`() {
        fun answer(id: String, status: AnswerStatus, truncated: Boolean = false) = Answer(
            Term("urn:example:$id", id, id), null, null, null, null, false, null, null, emptyList(), status,
            reason = "Not here.".takeIf { status == AnswerStatus.NOT_ASKED }, truncated = truncated, occurrenceId = id)
        fun context(vararg answers: Answer) = RenderContext(emptyMap(), emptyList(), emptyMap(),
            mapOf("section" to SectionAnswers(null, emptyList(), emptyList(), answers.toList())))
        val asked = answer("a", AnswerStatus.EMPTY)
        val unasked = answer("b", AnswerStatus.NOT_ASKED)
        assertFalse(context(asked).lacksAnswers(emptySet()))
        assertFalse(context(asked, unasked).lacksAnswers(setOf("b")))
        // Not declared at all, or declared for another occurrence.
        assertTrue(context(asked, unasked).lacksAnswers(emptySet()))
        assertTrue(context(asked, unasked).lacksAnswers(setOf("a")))
        // Rows cut off by a limit are missing whatever is declared.
        assertTrue(context(answer("c", AnswerStatus.ANSWERED, truncated = true)).lacksAnswers(setOf("c")))
    }

    @Test fun `a result keeps the state it was written with and cannot claim another`() {
        val result = run("generate", approved, "--format", "json").file
        // Written by an earlier build, the same answers were a draft. They still are.
        for (recorded in listOf(true, false)) {
            val earlier = edited(result) {
                it.asWrittenEarlier()
                if (!recorded) it.plan().remove("diagnostics")
            }
            val read = DocumentReader.read(earlier.readBytes())
            assertEquals(listOf("partial", 10, 0), listOf(read.state, read.unavailable, read.excluded))
            val refused = render(earlier, "--format", "markdown")
            assertEquals(1, refused.exit)
            assertEquals("previous", refused.file.readText())
            assertEquals(List(10) { "query-policy incomplete warning" }, mapper.readTree(refused.err)["diagnostics"].notes())
            val draft = render(earlier, "--format", "markdown", "--allow-partial")
            assertEquals(3, draft.exit, draft.err)
            assertTrue(draft.file.readText().startsWith("**Partial draft** · 2026-12-18\n"))
            assertFalse("never asks" in draft.file.readText())
        }
        fun refused(change: (ObjectNode) -> Unit) {
            val changed = edited(result, change)
            assertFailsWith<IllegalArgumentException> { DocumentReader.read(changed.readBytes()) }
            val outcome = render(changed, "--format", "markdown", "--allow-partial")
            assertEquals(1, outcome.exit)
            assertEquals("invalid-result", mapper.readTree(outcome.err)["diagnostics"].single()["code"].asText())
            assertEquals("previous", outcome.file.readText())
        }
        // Complete, though it calls an answer missing evidence.
        refused { (it.plan()["diagnostics"][3] as ObjectNode).put("state", "incomplete").put("severity", "warning") }
        refused { it.asWrittenEarlier(); it.put("state", "complete") }
        // A draft, though nothing is missing.
        refused { it.put("state", "partial"); (it.at("/context/meta") as ObjectNode).put("status", "Partial draft") }
        // An exclusion that is not what the answer says, or is for another occurrence.
        refused { (it.plan()["diagnostics"][0] as ObjectNode).put("message", "Another reason.") }
        refused { doc ->
            val notes = doc.plan()["diagnostics"]
            (notes[0] as ObjectNode).put("occurrenceId", notes[9]["occurrenceId"].asText())
        }
        // An answer that is missing without a declared exclusion makes a draft, and only a draft.
        fun undeclared(doc: ObjectNode) {
            val notes = doc.plan()["diagnostics"] as ArrayNode
            val last = notes.remove(notes.size() - 1)
            val questions = doc.plan()["unavailableQuestions"] as ArrayNode
            questions.remove(questions.indexOfFirst { it == last["question"] })
        }
        refused { undeclared(it) }
        val draft = edited(result) {
            undeclared(it)
            it.put("state", "partial")
            (it.at("/context/meta") as ObjectNode).put("status", "Partial draft")
        }
        val read = DocumentReader.read(draft.readBytes())
        assertEquals(listOf("partial", 10, 9), listOf(read.state, read.unavailable, read.excluded))
        assertEquals(1, render(draft, "--format", "markdown").exit)
        val written = render(draft, "--format", "markdown", "--allow-partial")
        assertEquals(3, written.exit, written.err)
        assertContains(written.file.readText(), "A project review never asks 9 of the 21 questions below")
    }
}
