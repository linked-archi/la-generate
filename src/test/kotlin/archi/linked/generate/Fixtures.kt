package archi.linked.generate

import java.io.File

/** meta's documents, as `./gradlew syncMeta` copies them, and runs of the generator over them. */
object Fixtures {

    val meta = File("src/test/resources/meta")
    val golden = File("src/test/resources/golden")

    const val DATE = """{"date":"2026-10-30"}"""

    /** An ArchiMate version as meta lays it out. */
    enum class Language(val dir: String, val stem: String) {
        ARCHIMATE4("modelingLanguages/archimate/4.0", "archimate4"),
        ARCHIMATE32("modelingLanguages/archimate/3.2", "archimate3.2");

        val example get() = File(meta, "examples/$stem-questions-example.ttl")
        val templates get() = File(meta, "$dir/$stem-deliverable-templates.ttl")
        val exampleNamespace get() = "https://meta.linked.archi/examples/$stem-questions/"

        /** The core documents and the language's, as a deliverable is generated from them. */
        fun documents(ontology: Boolean = true, questions: Boolean = true): List<File> = listOfNotNull(
            File(meta, "core/core-onto.ttl"),
            File(meta, "core/core-questions.ttl"),
            File(meta, "core/core-viewpoints.ttl"),
            File(meta, "$dir/$stem-onto.ttl").takeIf { ontology },
            File(meta, "$dir/$stem-viewpoints.ttl").takeIf { ontology },
            File(meta, "$dir/$stem-questions.ttl").takeIf { questions }
        )
    }

    /** The four templates each ArchiMate version publishes. */
    val TEMPLATES = listOf(
        "ArchitectureDefinitionDocument",
        "ArchitectureRequirementsSpec",
        "ArchitecturePrinciplesDocument",
        "ChangeImpactAssessment"
    )

    /** The core templates, produced from a model in any language. */
    val coreTemplates get() = File(meta, "core/core-deliverable-templates.ttl")
    val CORE_TEMPLATES = listOf(
        "ArchitectureOverviewDocument",
        "SolutionDesignDocument",
        "ChangeImpactAssessment"
    )

    /** What the Change Impact Assessment is produced for in each example: the CRM, between its plateaus. */
    fun impactParameters(language: Language) = mapOf(
        "focus" to language.exampleNamespace + "crm",
        "from" to language.exampleNamespace + "plateauA",
        "to" to language.exampleNamespace + "plateauB"
    )

    data class Run(val template: DeliverableTemplate, val assembly: Assembly, val text: String)

    /** Generates [templateId] from [data] as the CLI does, the template read from [templateFile]. */
    fun generate(
        templateFile: File,
        templateId: String,
        data: List<File>,
        params: Map<String, String> = emptyMap(),
        format: String = "markdown"
    ): Run {
        val sources = Sources(GraphSource.fromFiles(data), GraphSource.fromFiles(listOf(templateFile)))
        try {
            val template = TemplateLoader.load(sources, TemplateLoader.resolveTemplateIri(sources, templateId))!!
            val assembly = ContextAssembler.assemble(template, sources, DATE, params, null)
            val text = RendererPipeline.render(template, assembly.context, format, null, null)
            return Run(template, assembly, text)
        } finally {
            sources.close()
        }
    }

    /** A Turtle file holding [content], with the prefixes the tests use declared. */
    fun turtle(content: String, suffix: String = ".ttl"): File =
        File.createTempFile("la-generate-", suffix).apply {
            deleteOnExit()
            writeText(PREFIXES + content)
        }

    const val PREFIXES = """
        @prefix rdf:  <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
        @prefix xsd:  <http://www.w3.org/2001/XMLSchema#> .
        @prefix skos: <http://www.w3.org/2004/02/skos/core#> .
        @prefix sh:   <http://www.w3.org/ns/shacl#> .
        @prefix arch: <https://meta.linked.archi/core#> .
        @prefix archq: <https://meta.linked.archi/core-questions#> .
        @prefix am4:  <https://meta.linked.archi/archimate4/onto#> .
        @prefix am4q: <https://meta.linked.archi/archimate4/questions#> .
        @prefix am4vp: <https://meta.linked.archi/archimate4/viewpoints#> .
        @prefix ex:   <https://example.org/test/> .
    """
}
