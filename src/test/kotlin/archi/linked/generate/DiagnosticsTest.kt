package archi.linked.generate

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.*

class DiagnosticsTest {
    @TempDir lateinit var dir: File
    private val source = File("examples/reviews/architecture.trig")
    private val base = "https://example.org/retail/"
    private val index = "examples/reviews/scopes.json"
    private val review = arrayOf("--scope-file", index, "--project", base + "returns", "--cycle", base + "r1")
    private val add = "ArchitectureDefinitionDocument"
    private val impact = "https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment"
    private val json = ObjectMapper()
    private val dest get() = dir.resolve("document.json")

    private fun command(
        name: String, vararg args: String, expected: Int, template: String = add, file: File = source
    ): JsonNode {
        val out = StringWriter()
        val err = StringWriter()
        val options = mutableListOf(name, "--model", file.path, "--json")
        if (name != "list") options.addAll(listOf("--template", template, "--format", "json"))
        if (name == "generate") options.addAll(listOf("--output", dest.path))
        val code = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true))
            .execute(*options.toTypedArray(), *args)
        assertEquals(expected, code, err.toString())
        val success = expected in listOf(0, 3)
        assertEquals("", (if (success) err else out).toString())
        val text = (if (success) out else err).toString()
        assertFalse("FOREIGN" in text || dir.path in text)
        val result = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .readTree(text)
        if (!success) {
            assertFalse(result.has("runId") || result.has("sha256") || result.has("inspection"))
            assertTrue(result["diagnostics"].size() > 0)
        }
        return result
    }

    @Test fun `one set of scoped diagnostics explains inspection refusal draft and saved answers`() {
        val template = command("inspect", *review, expected = 0).at("/templates/0")
        val details = template["diagnostics"]
        assertEquals(6, template["gaps"].size())
        assertEquals(16, details.size())
        // Six views are missing. Ten questions are declared as outside any review: no gap, a note.
        assertEquals(List(6) { "missing-view incomplete warning" } + List(10) { "query-policy excluded info" },
            details.map { "${it["code"].asText()} ${it["state"].asText()} ${it["severity"].asText()}" })
        assertTrue(details.all { it["draftEligible"].asBoolean() })
        dest.writeText("previous")
        val refusal = command("generate", *review, expected = 1)
        assertEquals(details, refusal["diagnostics"])
        assertContains(refusal["message"].asText(), "--allow-partial")
        // The refusal names the missing views. What a review never asks is no reason for it.
        assertEquals(6, Regex("Provide a matching view").findAll(refusal["message"].asText()).count())
        assertFalse("whole-model review" in refusal["message"].asText())
        assertEquals("previous", dest.readText())
        val draft = command("generate", *review, "--allow-partial", expected = 3)
        assertEquals(details, draft["diagnostics"])
        val body = json.readTree(dest)
        val inspected = body.at("/inspection/templates/0") as ObjectNode
        assertEquals(details, inspected["diagnostics"])
        val run = DocumentReader.read(dest.readBytes())
        val restricted = run.diagnostics.filter { it.question != null }
        assertEquals(10, restricted.size)
        assertEquals(10, restricted.map { it.occurrenceId }.distinct().size)
        for (detail in restricted) {
            val section = run.sections.single { it.order == detail.gap.section }
            assertEquals(section.id, detail.sectionId)
            val result = section.results.single { it.id == detail.occurrenceId }
            assertEquals(result.question, detail.question)
            assertEquals(result.reason, detail.gap.message)
            assertEquals(AnswerStatus.NOT_ASKED, result.status)
        }
        val altered = inspected["diagnostics"].first { it.has("question") } as ObjectNode
        altered.put("occurrenceId", restricted.last().occurrenceId)
        assertFailsWith<IllegalArgumentException> { DocumentReader.read(json.writeValueAsBytes(body)) }
        // A file from before diagnostics were recorded calls the same ten incomplete.
        inspected.remove("diagnostics")
        val earlier = DocumentReader.read(json.writeValueAsBytes(body))
        assertEquals(run.diagnostics.map { it.occurrenceId }, earlier.diagnostics.map { it.occurrenceId })
        assertTrue(earlier.diagnostics.none { it.excluded })
        assertEquals(run, earlier.copy(diagnostics = run.diagnostics))
    }

    @Test fun `a refusal names each reason once with the number of questions it stops`() {
        val wrong = Gap("blocked", "parameter-type", "Supply a ?focus of class ${base}Decision.")
        val each = (1..5).map { Diagnostic(wrong.copy(section = it % 2 + 1), "s", "o$it", base + "q$it") }
        val layout = Diagnostic(Gap("blocked", "missing-layout", "Supply the declared layout."))
        val one = Diagnostic(Gap("blocked", "invalid-select", "Check the SELECT."), "s", "o9", base + "q9")
        val diagnostics = each + layout + one
        assertEquals(listOf("Supply a ?focus of class ${base}Decision (for 5 questions).",
            "Supply the declared layout.", "Check the SELECT."), reasons(diagnostics, diagnostics.map { it.gap }.distinct()))
    }

    @Test fun `allow partial cannot bypass a required binding and the message never widens scope`() {
        val inspection = command("inspect", *review, template = impact, expected = 0).at("/templates/0")
        val rejected = command("generate", *review, "--allow-partial", template = impact, expected = 1)
        assertEquals("blocked", inspection["readiness"].asText())
        assertEquals(inspection["diagnostics"], rejected["diagnostics"])
        val missing = rejected["diagnostics"].single { it["code"].asText() == "missing-parameter" }
        assertFalse(missing["draftEligible"].asBoolean())
        assertEquals("error", missing["severity"].asText())
        assertContains(missing["message"].asText(), "--param focus=IRI")
        fun attempt(focus: String) = command("generate", *review, "--param", "focus=$base$focus",
            "--allow-partial", template = impact, expected = 1)
        assertEquals(attempt("shop"), attempt("FOREIGN"))
        assertFalse(dest.exists())
    }

    @Test fun `what a review never asks is explained for each occurrence and stops nothing`() {
        // No question of this section is asked in a review, and it requires no view.
        val options = review + arrayOf("--section", "8")
        val inspected = command("inspect", *options, expected = 0).at("/templates/0")
        assertTrue(inspected["gaps"].isEmpty)
        assertEquals("ready", inspected["readiness"].asText())
        assertEquals(6, inspected["diagnostics"].size())
        assertTrue(inspected["diagnostics"].all { it["state"].asText() == "excluded" && it["severity"].asText() == "info" })
        val receipt = command("generate", *options, expected = 0)
        assertEquals("complete", receipt["state"].asText())
        assertEquals(6, receipt["unavailable"].asInt())
        assertTrue(receipt["gaps"].isEmpty)
        assertEquals(inspected["diagnostics"], receipt["diagnostics"])
        val run = DocumentReader.read(dest.readBytes())
        assertEquals("complete", run.state)
        assertEquals(listOf(6, 6, 6), listOf(run.diagnostics.size, run.unavailable, run.excluded))
    }

    @Test fun `whole-model preflight and generation reject a file with multiple models equally`() {
        val file = dir.resolve("multiple.trig").apply { writeText(source.readText() + "\nex:another a arch:Model .") }
        val options = arrayOf("--param", "model=${base}model", "--section", "5")
        val inspected = command("inspect", *options, expected = 0, file = file).at("/templates/0")
        val refusal = command("generate", *options, "--allow-partial", expected = 1, file = file)
        assertEquals("invalid-scope", inspected["diagnostics"].single()["code"].asText())
        assertEquals(inspected["diagnostics"], refusal["diagnostics"])
        assertFalse(dest.exists())
    }

    @Test fun `early errors are one JSON value with no file paths source fragments or arguments`() {
        val badScope = dir.resolve("FOREIGN.json").apply { writeText("{FOREIGN scope}") }
        val badModel = dir.resolve("FOREIGN.trig").apply { writeText("FOREIGN invalid RDF") }
        val failures = listOf(
            "invalid-model" to command("list", file = badModel, expected = 1),
            "missing-asset" to command("list", "--assets", dir.path, expected = 1),
            "invalid-scope" to command("inspect", "--scope-file", badScope.path, expected = 1),
            "missing-template" to command("inspect", template = "FOREIGN", expected = 1),
            "invalid-parameter" to command("generate", "--param", "FOREIGN=invalid", expected = 1),
            "invalid-metadata" to command("generate", *review, "--section", "5", "--meta", "{FOREIGN}", expected = 1)
        )
        for ((code, response) in failures) {
            val detail = response["diagnostics"].single()
            assertEquals(code, detail["code"].asText())
            assertEquals("blocked", detail["state"].asText())
            assertFalse(detail["draftEligible"].asBoolean())
            assertEquals(response["message"], detail["message"])
        }
        assertFalse(dest.exists())
    }
}
