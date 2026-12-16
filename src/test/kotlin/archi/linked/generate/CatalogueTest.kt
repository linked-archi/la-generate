package archi.linked.generate

import archi.linked.generate.Fixtures.Language
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/** Run with qualifyMeta against a prepared Meta tree, including the examples outside the module inventory. */
class CatalogueTest {
    private val tree = File(System.getProperty("catalogue.tree"))
    private val prefix = "PREFIX arch: <https://meta.linked.archi/core#>"

    @Test
    fun `every manifest reference and every declared section is accounted for`() {
        val files = tree.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.isFile }.toList()
        val manifests = files.filter { it.name.endsWith("-metamodel.ttl") }
        val assets = files.filter { it.name.endsWith("-deliverable-templates.ttl") }
        val references = iris(manifests, "?m arch:hasDeliverableTemplate ?t")
        val definitions = mutableSetOf<String>()
        val report = mutableListOf<String>()
        for (file in assets.sorted()) {
            val names = iris(listOf(file), "?t a arch:DeliverableTemplate")
            val module = file.name.removeSuffix("-deliverable-templates.ttl")
            for (iri in names.sorted()) {
                assertTrue(definitions.add(iri), "Duplicate definition $iri")
                report.add(checkTemplate(file, module, iri))
            }
        }
        assertEquals(definitions - iris(listOf(Fixtures.coreTemplates), "?t a arch:DeliverableTemplate"), references)
        val actual = report.sorted().joinToString("\n", prefix = "template\tsections\tmarkdown\thtml\n", postfix = "\n")
        val output = File(System.getProperty("catalogue.output"))
        output.parentFile.mkdirs()
        output.writeText(actual)
        assertEquals(File("src/test/resources/catalogue.tsv").readText(), actual,
            "Review changes to the complete catalogue in $output")
    }

    private fun iris(files: List<File>, pattern: String): Set<String> {
        val graph = GraphSource.fromFiles(files)
        try {
            return graph.select("$prefix SELECT DISTINCT ?t WHERE { $pattern }").map { it.getValue("t")!! }.toSet()
        } finally {
            graph.close()
        }
    }

    private fun checkTemplate(file: File, module: String, iri: String): String {
        val language = if (module == "archimate3.2") Language.ARCHIMATE32 else Language.ARCHIMATE4
        val example = when (module) {
            "cloudplatform" -> "custom-metamodel/example-model"
            "acme" -> "acme-corp/acme-model"
            "backstage" -> "payflow/payflow-model"
            "togaf" -> "atlas-bank/atlas-model"
            "leanIX" -> "leanix-docs-example/leanix-docs-example-model"
            "edgy" -> "meridian/meridian-model"
            else -> null
        }
        // A language without its own sample gets an explicit empty-result probe on another model.
        val files = if (example != null) listOf(tree.resolve("examples/$example.ttl"))
            else listOf(language.example) + language.documents()
        val sources = Sources(GraphSource.fromFiles(files), GraphSource.fromFiles(listOf(file)))
        try {
            val declared = iris(listOf(file), "<$iri> arch:templateHasSection ?t")
            val template = try {
                TemplateLoader.load(sources, iri) ?: fail("Unresolved template $iri")
            } catch (e: UnsupportedDeliverable) {
                if (module != "edgy" || declared.isNotEmpty()) throw e
                return "$iri\t0\tno sections\tno sections"
            }
            assertEquals(declared, template.sections.map { it.iri }.toSet(), iri)
            val params = if (iri.endsWith("#ChangeImpactAssessment")) Fixtures.impactParameters(language) else emptyMap()
            val run = ContextAssembler.assemble(template, sources, Fixtures.DATE, params, null)
            assertTrue(run.failures.isEmpty(), "$iri: ${run.failures}")
            val context = run.context
            assertEquals(template.sections.map { it.resultKey }, context.sections.map { it.resultKey }, iri)
            val counts = template.sections.joinToString(",") { section ->
                val answers = context.answers[section.resultKey]
                val state = when {
                    section.query.isNotBlank() -> context.data.getValue(section.resultKey).size.toString()
                    section.asks.isNotEmpty() -> {
                        val questions = requireNotNull(answers).questions
                        assertEquals(section.asks, questions.map { it.question.iri })
                        assertTrue(questions.none { it.status == AnswerStatus.NOT_ASKED }, iri)
                        "Q${questions.size}"
                    }
                    section.viewpoint != null -> "V${requireNotNull(answers).views.size}"
                    else -> "text"
                }
                "${section.resultKey}=$state"
            }
            fun render(format: String): String {
                val text = try {
                    RendererPipeline.render(template, context, format, null, null, source = file)
                } catch (_: UnsupportedDeliverable) {
                    return "undeclared"
                } catch (e: IllegalArgumentException) {
                    val message = e.message.orEmpty()
                    if (module == "acme" && message.startsWith("Cannot resolve layout")) return "missing layout"
                    if (module == "backstage" && "omitted sections:" in message) {
                        return "missing ${message.substringAfter("omitted sections: ")}"
                    }
                    throw e
                }
                if (format == "html") assertTrue(text.startsWith("<!DOCTYPE html>"), iri)
                if (template.templateResource == null || format == "html") {
                    val headings = if (format == "html") Regex("""<section id="([^"]+)">""") else Regex("(?m)^## (.+)$")
                    val expected = template.sections.map { if (format == "html") it.resultKey else it.label }
                    assertEquals(expected, headings.findAll(text).map { it.groupValues[1] }.toList(), iri)
                }
                return if (template.formats.isEmpty()) "legacy" else "ok"
            }
            return "$iri\t$counts\t${render("markdown")}\t${render("html")}"
        } finally {
            sources.close()
        }
    }
}
