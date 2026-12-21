package archi.linked.generate

import picocli.CommandLine.Command
import picocli.CommandLine.Model.CommandSpec
import picocli.CommandLine.Option
import picocli.CommandLine.ParameterException
import picocli.CommandLine.Spec
import java.io.File
import java.util.concurrent.Callable

/**
 * Write a saved structured result as a document. The model is not read and no question is asked
 * again: the document says what the result says, under the request ID of the result. The result
 * is checked for consistency, not for where it came from. Its digest, from the receipt of the
 * run that wrote it, is what ties the two together.
 */
@Command(mixinStandardHelpOptions = true, description = ["Write a saved structured result as Markdown or HTML, without the model."])
internal class RenderCommand(private val worker: GenerationWorker? = null) : Callable<Int> {
    @Spec lateinit var spec: CommandSpec
    @Option(names = ["--result"], required = true, description = ["Structured result that generate wrote with --format json"])
    lateinit var result: File
    @Option(names = ["--format"], description = ["Document format: markdown (default) or html"])
    var format: String? = null
    @Option(names = ["--output", "-o"], required = true, description = ["Destination document"])
    lateinit var output: File
    @Option(names = ["--assets"], description = ["Verified stage containing inventory.json and tree/, if the result was generated with one"])
    var stage: File? = null
    @Option(names = ["--sha256"], description = ["SHA-256 of the result, from its receipt. Any other file is refused."])
    var digest: String? = null
    @Option(names = ["--module"], paramLabel = "FOLDER", description = ["A module of your own the result was generated with, its folder. Repeatable."])
    var moduleFolders: MutableList<File> = mutableListOf()
    @Option(names = ["--module-sha256"], paramLabel = "id=SHA256", description = ["Refuse the run unless the module has this digest. Repeatable."])
    var moduleDigests: MutableList<String> = mutableListOf()
    @Option(names = ["--allow-partial"], description = ["Allow a marked draft from a partial result (exit 3)"])
    var allowPartial = false
    @Option(names = ["--json"], description = ["Write the machine-readable receipt"])
    var json = false

    override fun call(): Int {
        val cli = spec.commandLine()
        if (cli.parent?.parseResult?.matchedOptions()?.isNotEmpty() == true) {
            throw ParameterException(cli, "Place all options after ${cli.commandName}. Explicit-file and endpoint options cannot be combined.")
        }
        val expected = digest?.lowercase()
        if (expected != null && !Regex("[a-f0-9]{64}").matches(expected)) {
            throw ParameterException(cli, "--sha256 takes the 64 hexadecimal digits of a SHA-256")
        }
        val pins = modulePins(moduleDigests) { throw ParameterException(cli, it) }
        return cli.reporting(json, "invalid-result", UNREADABLE) {
            separateOutput(output, listOf(result), listOfNotNull(stage) + moduleFolders,
                "Choose an output separate from the saved result, the asset stage and the modules.")
            if (worker == null) render(expected, pins) else cli.supervise(worker, "render", output, buildList {
                add("--result=${result.path}")
                format?.let { add("--format=$it") }
                stage?.let { add("--assets=${it.path}") }
                for (folder in moduleFolders) add("--module=${folder.path}")
                for ((id, sha) in pins) add("--module-sha256=$id=$sha")
                expected?.let { add("--sha256=$it") }
                if (allowPartial) add("--allow-partial")
            }, allowPartial, json)
        }
    }

    private fun render(expected: String?, pins: Map<String, String>): Int {
        // The digest is of the very bytes that are parsed.
        val (saved, actual) = checkedStep("invalid-result", UNREADABLE) { result.readLocal(64) { DocumentReader.saved(it) } }
        if (expected != null && expected != actual) throw GenerationFailure.single("invalid-result",
            "The file is not the result with the digest given as --sha256. Take both from the same run of generate.")
        val run = saved.run
        if (run.state == "partial" && !allowPartial) {
            val message = "The saved result is a partial draft. Use --allow-partial for a marked draft."
            // A declared exclusion explains no refusal: name a reason beside it.
            val reason = if (run.diagnostics.any { !it.excluded }) emptyList()
                else listOf(Diagnostic(Gap("incomplete", "incomplete-answer", message)))
            throw GenerationFailure(reason + run.diagnostics, message)
        }
        val issue = prepare(saved, format ?: "markdown", readModules(moduleFolders, pins))
        val artifact = checkedStep("output", "Choose a writable output file and check available disk space.") {
            publishDocument(output) { writer ->
                checkedStep("render", "Check the requested format and layout for the selected sections.") {
                    checkCancellation()
                    RendererPipeline.writeIssue(issue, writer)
                    checkCancellation()
                }
            }
        }
        return spec.commandLine().issued(json, output, artifact, run.id, run.state, issue.format, saved.policy,
            run.questions, run.unavailable, run.gaps, run.diagnostics, actual, issue.facts.approvals)
    }

    /** A result names the assets it was made from. The same assets give the template, its formats
     * and its layout: a result is never written with the layout of another set. */
    private fun prepare(saved: SavedResult, format: String, modules: List<Module>): Issue {
        for (recorded in saved.modules) {
            val made = "The result was made with module ${recorded.id} ${recorded.version} of the digest ${recorded.sha256}."
            val given = modules.firstOrNull { it.id == recorded.id }
                ?: throw GenerationFailure.single("changed-assets", "$made Give that module with --module.")
            if (given.digest != recorded.sha256) throw GenerationFailure.single("changed-assets",
                "$made The module given, ${given.id} ${given.version}, has the digest ${given.digest}. Give the module " +
                    "the result was made with.")
        }
        val assets = checkedStep("missing-asset", "Check the verified asset inventory given as --assets.") {
            MetaAssets.open(stage, modules)
        }
        if (assets.inventory != saved.inventory) throw GenerationFailure.single("changed-assets", CHANGED)
        val definitions = checkedStep("missing-asset",
            "Give the asset stage and the modules the result was generated with, as --assets and --module.") {
            assets.resolve(saved.manifests.map(::iri)).also { require(it.missing.isEmpty()) { it.missing.first() } }
        }
        // Every file the run read, whether or not writing the document reads it again.
        if (saved.assets.any { (path, hash) -> assets.registered(path) != hash } || assets.modulesRead != saved.modules) {
            throw GenerationFailure.single("changed-assets", CHANGED)
        }
        val source = definitions.paths[saved.template]
        val template = checkedStep("invalid-template", "Check the template and its dependencies with inspect.") {
            Sources(GraphSource.fromModel(definitions.graph, RunBudget())).use { TemplateLoader.load(it, saved.template) }
        }
        // The IDs hash the template, each section key and each question or query in its place.
        val steps = template?.sections.orEmpty().filter { saved.section == null || saved.section == it.order }
            .map { it.step(saved.template) }
        val recorded = saved.run.sections.map { section -> Triple(section.order, section.id, section.results.map { it.id }) }
        if (source == null || template == null || steps.map { Triple(it.order, it.sectionId, it.occurrences) } != recorded) {
            throw GenerationFailure.single("changed-assets", CHANGED)
        }
        val declared = definitions.graph.filter(iri(saved.template), arch("templateHasFormat"), null).objects()
            .map { it.stringValue() }
        val formats = RendererPipeline.documentFormats(declared)
        if (format !in formats) {
            val message = "Choose one of the document formats of this template (${formats.joinToString().ifEmpty { "none" }})."
            throw GenerationFailure(listOf(Diagnostic(Gap("unsupported", "format", message))), message)
        }
        val layout = assets.chooseLayout(source, template, formats, format, saved.section != null, steps)
        if (layout.problems.isNotEmpty()) {
            throw GenerationFailure(layout.problems, layout.problems.joinToString(" ") { it.gap.message })
        }
        // The same modules, of the same digests, approve what the run asked.
        val approvals = assets.policy(saved.policy == "review-v1", saved.template, definitions).named(saved.asked, saved.selects)
        return Issue(format, template, layout.text, saved.context, saved.facts(GENERATOR, approvals))
    }

    private companion object {
        const val UNREADABLE = "Give a structured result that generate wrote with --format json, complete and unchanged."
        const val CHANGED = "The result was made from other assets. Render it with the la-generate release, " +
            "and the --assets stage and --module folders, that generated it."
    }
}
