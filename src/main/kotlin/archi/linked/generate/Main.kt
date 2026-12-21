package archi.linked.generate

import picocli.CommandLine
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Callable
import kotlin.system.exitProcess

/** The release this build belongs to. Issued documents name it. */
internal const val VERSION = "0.4.0"

@Command(
    name = "la-generate",
    mixinStandardHelpOptions = true,
    version = [VERSION],
    description = ["Generate architecture deliverables from the Linked.Archi knowledge graph."]
)
class GenerateCommand : Callable<Int> {

    @Option(names = ["--template"], description = ["Template IRI"])
    var templateIri: String? = null

    @Option(names = ["--template-file"], description = ["Local RDF file containing arch:DeliverableTemplate definitions"])
    var templateFile: File? = null

    @Option(names = ["--template-id"], description = ["Local name of the template (without namespace)"])
    var templateId: String? = null

    @Option(
        names = ["--data"],
        description = ["An RDF file to read: the model, its metamodel, the question sets (Turtle, TriG, N-Quads, N-Triples). Repeatable."]
    )
    var data: MutableList<File> = mutableListOf()

    @Option(names = ["--data-files"], description = ["Comma-separated RDF files, as --data"])
    var dataFiles: String? = null

    @Option(names = ["--endpoint"], description = ["SPARQL endpoint URL for querying model data"])
    var endpoint: String? = null

    @Option(names = ["--format"], description = ["Output format: markdown (default), html, all, or the d3 HTML demo for inline queries"])
    var format: String? = null

    @Option(names = ["--output", "-o"], description = ["Output file path"])
    var output: File? = null

    @Option(names = ["--output-dir"], description = ["Output directory (for --format all)"])
    var outputDir: File? = null

    @Option(names = ["--section"], description = ["Generate only this section number (optional)"])
    var sectionFilter: Int? = null

    @Option(names = ["--meta"], description = ["JSON metadata override: {\"author\":\"...\",\"date\":\"...\"}"])
    var metaJson: String? = null

    @Option(
        names = ["--param"],
        description = ["A value the deliverable is produced for, as name=IRI: --param focus=https://... Repeatable."]
    )
    var param: MutableList<String> = mutableListOf()

    @Option(names = ["--params"], description = ["JSON object of bindings for \$name variables in section queries."])
    var paramsJson: String? = null

    @Option(names = ["--templates-dir"], description = ["Local root for arch:templateResource layouts"])
    var templatesDir: File? = null

    @Option(names = ["--hbs"], description = ["Handlebars template file to render (overrides the declared layout)"])
    var hbsFile: File? = null

    @Option(names = ["--debug"], description = ["Enable debug output"])
    var debug: Boolean = false

    override fun call(): Int {
        val startTime = System.currentTimeMillis()
        val files = data + (dataFiles?.split(",")?.map { File(it.trim()) }?.filter { it.path.isNotEmpty() } ?: emptyList())

        // 1. Load the graphs: the data questions are asked of, and where definitions are found
        val sources = try {
            loadSources(files)
        } catch (e: Exception) {
            System.err.println("Error: ${e.message}")
            return 1
        }
        if (sources == null) {
            System.err.println("Error: No data source. Provide --data or --endpoint")
            return 1
        }

        try {
            // 2. Load template definition
            val template = loadTemplate(sources)
            if (template == null) {
                System.err.println("Error: Could not load template. Provide --template or --template-id")
                return 1
            }
            if (debug) println("[debug] Template: ${template.label} (${template.sections.size} sections)")

            val requested = format ?: hbsFile?.name?.let(RendererPipeline::layoutFormat) ?: "markdown"
            require(requested != "all" || hbsFile == null) { "Use --hbs with a single format" }
            val formats = RendererPipeline.formats(template, requested)
            if (template.formats.isEmpty()) {
                System.err.println("Warning: ${template.label} declares no formats. Using the legacy '$requested' request.")
            }

            // 3. Execute section queries and ask section questions
            val params = ContextAssembler.parseParams(paramsJson, param)
            val assembly = ContextAssembler.assemble(template, sources, metaJson, params, sectionFilter, debug)
            val context = assembly.context
            if (debug) println("[debug] Context assembled: ${context.sections.size} sections with data")

            if (assembly.failures.isNotEmpty()) {
                System.err.println("Error: ${assembly.failures.size} failed queries:\n  " + assembly.failures.joinToString("\n  "))
                return 1
            }

            // Render all formats before replacing any existing issue.
            val documents = formats.associateWith { fmt ->
                RendererPipeline.render(template, context, fmt, templatesDir, hbsFile, debug, templateFile)
            }
            publishFiles(documents.mapKeys { (fmt, _) -> resolveOutput(fmt) })
            for (fmt in documents.keys) println("Generated [$fmt]: ${resolveOutput(fmt).absolutePath}")
            println("  Total time: ${System.currentTimeMillis() - startTime}ms")
            return 0
        } catch (e: UnsupportedDeliverable) {
            System.err.println("Error: ${e.message}")
            return 4
        } catch (e: Exception) {
            System.err.println("Error: ${e.message}")
            if (debug) e.printStackTrace()
            return 1
        } finally {
            sources.close()
        }
    }

    /**
     * Local files are the data, read as one graph, and the template file is where definitions are
     * looked up first. With an endpoint, the endpoint is the data and the local files are definitions.
     */
    private fun loadSources(files: List<File>): Sources? {
        val definitionFiles = listOfNotNull(templateFile)
        return when {
            endpoint != null -> Sources(
                data = GraphSource.fromEndpoint(endpoint!!, debug),
                definitions = (definitionFiles + files).takeIf { it.isNotEmpty() }?.let { GraphSource.fromFiles(it, debug) }
            )
            files.isNotEmpty() -> Sources(
                data = GraphSource.fromFiles(files, debug),
                definitions = definitionFiles.takeIf { it.isNotEmpty() }?.let { GraphSource.fromFiles(it, debug) }
            )
            else -> null
        }
    }

    private fun loadTemplate(sources: Sources): DeliverableTemplate? {
        val iri = templateIri ?: templateId?.let { TemplateLoader.resolveTemplateIri(sources, it) } ?: return null
        if (debug) println("[debug] Resolved template IRI: $iri")
        return TemplateLoader.load(sources, iri, debug)
    }

    private fun resolveOutput(fmt: String): File {
        if (output != null && format != "all") return output!!
        val dir = outputDir ?: File(".")
        val baseName = templateId ?: "deliverable"
        require(File(baseName).name == baseName && '\\' !in baseName) { "Invalid template file name '$baseName'" }
        val ext = when (fmt) {
            "markdown" -> "md"
            "html", "d3" -> "html"
            else -> throw UnsupportedDeliverable("Unsupported format '$fmt'")
        }
        return File(dir, "$baseName.$ext")
    }
}

/** Stage in the destination directory so each replacement is atomic on the same filesystem. */
internal fun publishFiles(documents: Map<File, String>) {
    val staged = linkedMapOf<Path, Path>()
    try {
        for ((file, text) in documents) {
            val destination = file.toPath().toAbsolutePath()
            require(!Files.exists(destination) || Files.isRegularFile(destination)) {
                "Output must be a regular file: $destination"
            }
            Files.createDirectories(destination.parent)
            val temporary = Files.createTempFile(destination.parent, ".la-generate-", ".tmp")
            staged[destination] = temporary
            Files.writeString(temporary, text)
        }
        checkCancellation()
        for ((destination, temporary) in staged) {
            adoptPermissions(temporary, destination)
            Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        }
    } finally {
        staged.values.forEach(Files::deleteIfExists)
    }
}

fun main(args: Array<String>) {
    exitProcess(cli(GenerationWorker()).execute(*args))
}

internal fun cli(worker: GenerationWorker? = null): CommandLine = CommandLine(GenerateCommand())
    .addSubcommand("list", CatalogueCommand(false))
    .addSubcommand("inspect", CatalogueCommand(true))
    .addSubcommand("generate", DocumentCommand(worker))
    .addSubcommand("render", RenderCommand(worker))
    .addSubcommand("module", CommandLine(ModuleCommand()).addSubcommand("check", ModuleCheckCommand()))
    .also { it.parameterExceptionHandler = OtherCommand(it.parameterExceptionHandler) }

/**
 * The tool is called in two ways: with explicit files or an endpoint, or with a command that
 * reads one model and the verified assets, or a result saved from one. An option of one is
 * unknown to the others. After the parser's own message, say where the option belongs or what
 * replaces it.
 */
private class OtherCommand(private val parser: CommandLine.IParameterExceptionHandler) : CommandLine.IParameterExceptionHandler {
    private val ofCommands = setOf("--model", "--scope-file", "--project", "--cycle", "--whole-model",
        "--assets", "--manifest", "--allow-partial", "--json", "--module", "--module-sha256")
    private val ofRender = setOf("--result", "--sha256")
    private val saved = setOf("--template", "--section", "--param", "--meta")
    private val render = "is an option of la-generate render. Name the command first: " +
        "la-generate render --result FILE --format html --output FILE"
    private val model = "Name one model with --model. Its metamodel and questions come from the verified assets, or from your own with --assets."
    private val template = "Name the template with --template. It is found through the metamodel the model conforms to, or the one --manifest names."
    private val layout = "The layout is the one the template declares in the verified assets, or the bundled one. Supply your own assets with --assets."
    private val replaced = mapOf(
        "--data" to model, "--data-files" to model, "--template-file" to template, "--template-id" to template,
        "--hbs" to layout, "--templates-dir" to layout,
        "--params" to "Supply each input as --param name=IRI.",
        "--output-dir" to "Write one format for each run with --format and --output.",
        "--endpoint" to "This command reads local files only. To query an endpoint, call la-generate without a command.")

    override fun handleParseException(ex: CommandLine.ParameterException, args: Array<String>): Int {
        val code = parser.handleParseException(ex, args)
        val unknown = (ex as? CommandLine.UnmatchedArgumentException)?.unmatched.orEmpty().map { it.substringBefore('=') }
        val cli = ex.commandLine
        val hint = if (cli.parent == null) {
            unknown.firstNotNullOfOrNull { option ->
                when (option) {
                    in ofRender -> "$option $render"
                    in ofCommands -> "$option is an option of la-generate list, inspect and generate. Name the command first: " +
                        "la-generate generate --model FILE --template NAME --output FILE"
                    else -> null
                }
            }
        } else if (cli.commandName == "module" || cli.parent?.commandName == "module") {
            null
        } else if (cli.commandName == "render") {
            // What a result records cannot be chosen again when it is written.
            unknown.firstOrNull { it in ofCommands || it in saved || it in replaced }?.let {
                "$it is not an option of la-generate render. The saved result fixes the model, the selection, " +
                    "the template and the metadata. Give --result, --format and --output."
            }
        } else {
            unknown.firstNotNullOfOrNull { option ->
                replaced[option]?.let { "$option is not an option of la-generate ${cli.commandName}. $it" }
                    ?: "$option $render".takeIf { option in ofRender }
            }
        }
        hint?.let(cli.err::println)
        return code
    }
}
