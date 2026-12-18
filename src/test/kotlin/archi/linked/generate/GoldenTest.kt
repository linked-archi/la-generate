package archi.linked.generate

import archi.linked.generate.Fixtures.Language
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Each of meta's ArchiMate deliverable templates, generated from that version's questions example
 * model, and each core template, generated from the ArchiMate 4.0 one, compared with its golden
 * file. `./gradlew test -Pgolden.update=true` rewrites them.
 */
class GoldenTest {

    private val update = System.getProperty("golden.update") == "true"

    @Test
    fun `ArchiMate 4_0 deliverables match their golden files`() = check(Language.ARCHIMATE4)

    @Test
    fun `ArchiMate 3_2 deliverables match their golden files`() = check(Language.ARCHIMATE32)

    @Test
    fun `core deliverables match their golden files`() {
        val language = Language.ARCHIMATE4
        check("core", Fixtures.coreTemplates, Fixtures.CORE_TEMPLATES, listOf(language.example) + language.documents()) { id ->
            if (id == "ChangeImpactAssessment") mapOf("focus" to language.exampleNamespace + "crm") else emptyMap()
        }
    }

    private fun check(language: Language) =
        check(language.stem, language.templates, Fixtures.TEMPLATES, listOf(language.example) + language.documents()) { id ->
            if (id == "ChangeImpactAssessment") Fixtures.impactParameters(language) else emptyMap()
        }

    private fun check(stem: String, templates: File, ids: List<String>, data: List<File>, params: (String) -> Map<String, String>) {
        val differ = mutableListOf<String>()
        for (id in ids) {
            val run = Fixtures.generate(templates, id, data, params(id))

            // Every section is accounted for — one that asks nothing presents its views — and every
            // question it asks, with the whole of meta loaded, asked.
            for (section in run.template.sections) {
                val answers = run.assembly.context.answers[section.resultKey]
                    ?: fail("$id: section ${section.order} is not in the context")
                assertEquals(section.asks, answers.questions.map { it.question.iri }, "$id: section ${section.order}")
                answers.questions.filter { it.status == AnswerStatus.NOT_ASKED }.forEach {
                    fail("$id: ${it.question.curie} was not asked: ${it.reason}")
                }
            }
            assertTrue(run.assembly.failures.isEmpty(), "$id: ${run.assembly.failures}")

            val file = File(Fixtures.golden, "$stem/$id.md")
            if (update) {
                file.parentFile.mkdirs()
                file.writeText(run.text)
            } else if (!file.isFile || file.readText() != run.text) {
                differ.add(file.path)
            }
        }
        assertTrue(differ.isEmpty(), "differ from their golden files (./gradlew test -Pgolden.update=true rewrites them): $differ")
    }

    @Test
    fun `the HTML layout renders the same deliverable`() {
        val language = Language.ARCHIMATE4
        val run = Fixtures.generate(
            language.templates, "ArchitectureDefinitionDocument",
            listOf(language.example) + language.documents(), format = "html"
        )
        assertTrue(run.text.startsWith("<!DOCTYPE html>"))
        assertTrue("<h2 id=\"quality-title\">Appendix. Quality of this Description</h2>" in run.text)
        // Explicit files carry no recorded occurrences, so nothing cites one.
        assertTrue("data-occurrence-id" !in run.text && "class=\"evidence\"" !in run.text)
        assertTrue("<p class=\"found\">1 found (Violation) &mdash; Quality.</p>" in run.text)
    }
}
