package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import picocli.CommandLine
import picocli.CommandLine.Command
import picocli.CommandLine.Option
import picocli.CommandLine.Spec
import picocli.CommandLine.Model.CommandSpec
import picocli.CommandLine.ParameterException
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException

@Command(mixinStandardHelpOptions = true, description = ["Check deliverable readiness offline without executing document queries."])
internal open class CatalogueCommand(private val inspecting: Boolean) : Callable<Int> {
    @Spec lateinit var spec: CommandSpec
    @Option(names = ["--model"], required = true, description = ["Local RDF model file"])
    lateinit var file: File
    @Option(names = ["--assets"], description = ["Verified stage containing inventory.json and tree/"])
    var stage: File? = null
    @Option(names = ["--manifest"], description = ["Metamodel IRI for a model lacking conformance"])
    var manifest: String? = null
    @Option(names = ["--module"], paramLabel = "FOLDER", description = ["A module of your own, its folder. Repeatable."])
    var moduleFolders: MutableList<File> = mutableListOf()
    @Option(names = ["--module-sha256"], paramLabel = "id=SHA256", description = ["Refuse the run unless the module has this digest. Repeatable."])
    var moduleDigests: MutableList<String> = mutableListOf()
    @Option(names = ["--param"], paramLabel = "name=IRI", description = ["Repeat for distinct names. Use model=IRI to select a model."])
    var arguments: MutableList<String> = mutableListOf()
    protected lateinit var params: Map<String, String>
    protected lateinit var pins: Map<String, String>
    @Option(names = ["--template"], description = ["Template IRI or unambiguous local name"])
    var template: String? = null
    @Option(names = ["--format"], description = ["Document format (markdown, html) or structured result (json)"])
    var format: String? = null
    @Option(names = ["--section"], description = ["Only this section order"])
    var section: Int? = null
    @Option(names = ["--scope-file"], description = ["Version 1 review index"])
    var scopeFile: File? = null
    @Option(names = ["--project"], description = ["Project IRI"])
    var project: String? = null
    @Option(names = ["--cycle"], description = ["Review cycle IRI"])
    var cycle: String? = null
    @Option(names = ["--whole-model"], description = ["Explicitly select the entire model"])
    var whole: Boolean = false
    @Option(names = ["--json"], description = ["Write the machine-readable report"])
    var json: Boolean = false

    override fun call(): Int {
        val cli = spec.commandLine()
        if (cli.parent?.parseResult?.matchedOptions()?.isNotEmpty() == true) {
            throw ParameterException(cli, "Place all model options after ${cli.commandName}. Explicit-file and endpoint options cannot be combined.")
        }
        if (inspecting && template == null) throw ParameterException(cli, "${cli.commandName} requires --template")
        if (!inspecting && (template != null || section != null)) {
            throw ParameterException(cli, "Use inspect to choose a template or section")
        }
        pins = modulePins(moduleDigests) { throw ParameterException(cli, it) }
        return cli.reporting(json, "invalid-template", "Check the template and its dependencies with inspect.") {
            dispatch() ?: inspect()
        }
    }

    private fun inspect(): Int {
        params = checkedStep("invalid-parameter", "Supply each --param name=IRI only once. Use --project and --cycle for reviews.") {
            ContextAssembler.parseParams(null, arguments).also { values ->
                require(values.keys.none { it in setOf("project", "cycle") }) {
                    "Choose a review with --scope-file, --project and --cycle."
                }
                values.values.forEach { iri(it) }
            }
        }
        val model = checkedStep("invalid-model", "Check the local RDF file, --param model=IRI and metamodel declaration.") {
            ModelInput.read(file, params["model"], manifest)
        }
        val modules = readModules(moduleFolders, pins)
        val inspector = checkedStep("missing-asset",
            "Check the selected metamodel, the verified asset inventory and the modules given with --module.") {
            Inspector(MetaAssets.open(stage, modules), model)
        }
        val scope = checkedStep("invalid-scope", "Check the scope index, --project and --cycle. Reserve --whole-model for a separately authorised review.") {
            ReviewScopes(model, inspector.definitions.graph).select(scopeFile, project, cycle, whole, inspecting)
        }
        return run(inspector, scope)
    }

    protected open fun dispatch(): Int? = null

    protected open fun run(inspector: Inspector, scope: Selection): Int {
        val report = inspector.inspect(scope, template, params, format, section)
        spec.commandLine().out.println(if (json) ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report)
            else describe(report))
        return 0
    }

    private fun describe(report: InspectionReport) = buildString {
        appendLine("Model ${report.model}  SHA-256 ${report.modelDigest}")
        appendLine("Metamodels  ${report.manifests.joinToString()}")
        val scope = report.scope
        if (scope.wholeModel) appendLine("Whole model")
        for (review in scope.choices.ifEmpty { listOfNotNull(scope.selected) }) {
            appendLine("Project ${review.project}  cycle ${review.cycle}  owner ${review.owner}  approver ${review.approver}")
            appendLine("  Changes (${review.change.size})  ${review.change.joinToString()}")
            appendLine("  Context (${review.context.size})  ${review.context.joinToString()}")
            appendLine("  Evidence (${review.views.size})  ${review.views.joinToString()}")
        }
        for (o in scope.overlaps) appendLine("${o.action}  ${o.resource}  ${o.changingCycle} → ${o.otherCycle} (${o.otherOwner})")
        for (t in report.templates) {
            appendLine("${t.label} [${t.readiness}]  ${t.iri}")
            appendLine("  Formats  ${t.formats.joinToString()}  Source  ${t.metamodels.joinToString()}")
            if (t.purposes.isNotEmpty()) appendLine("  Purpose  ${t.purposes.joinToString()}")
            if (t.parameters.isNotEmpty()) appendLine("  Inputs  " + t.parameters.joinToString { it.variable + if (it.optional) "?" else "" })
            for (v in t.evidence) appendLine("  ${v.viewpoint}  ${v.views.joinToString().ifEmpty { "—" }}")
            if (inspecting) {
                for (s in t.sections) appendLine("  ${s.order}. ${s.title} [${s.key}]  ${s.questions.joinToString()}")
                appendLine("  Layout  ${t.layout ?: "unavailable"}")
            }
            for (g in t.gaps) appendLine("  ${g.code}  ${g.message}")
            // Declared, and no obstacle: the readiness above does not count them.
            for (q in t.unavailableQuestions) appendLine("  Not asked in a project review  $q")
        }
        append("Static inspection only. No document queries were run.")
    }
}

@Command(mixinStandardHelpOptions = true, description = ["Generate one deliverable from the local model and verified assets."])
internal class DocumentCommand(private val worker: GenerationWorker? = null) : CatalogueCommand(true) {
    @Option(names = ["--output", "-o"], required = true, description = ["Destination document or JSON result"])
    lateinit var output: File
    @Option(names = ["--allow-partial"], description = ["Allow a marked draft for known evidence gaps (exit 3)"])
    var allowPartial = false
    @Option(names = ["--meta"], description = ["JSON with date (YYYY-MM-DD), author or version"])
    var meta: String? = null

    override fun dispatch(): Int? {
        separateOutput(output, listOfNotNull(file, scopeFile), listOfNotNull(stage) + moduleFolders,
            "Choose an output separate from the model, scope index, asset stage and modules.")
        if (worker == null) return null
        // Forward parsed options, never the final destination or an unexpanded @file.
        val options = buildList {
            add("--model=${file.path}")
            add("--template=${requireNotNull(template)}")
            stage?.let { add("--assets=${it.path}") }
            for (folder in moduleFolders) add("--module=${folder.path}")
            for ((id, digest) in pins) add("--module-sha256=$id=$digest")
            manifest?.let { add("--manifest=$it") }
            format?.let { add("--format=$it") }
            section?.let { add("--section=$it") }
            scopeFile?.let { add("--scope-file=${it.path}") }
            project?.let { add("--project=$it") }
            cycle?.let { add("--cycle=$it") }
            if (whole) add("--whole-model")
            for (argument in arguments) add("--param=$argument")
            if (allowPartial) add("--allow-partial")
            meta?.let { add("--meta=$it") }
        }
        return spec.commandLine().supervise(worker, "generate", output, options, allowPartial, json)
    }

    override fun run(inspector: Inspector, scope: Selection): Int {
        val engine = DocumentEngine(inspector)
        val run = engine.execute(scope, requireNotNull(template), params, format ?: "markdown", section, allowPartial, meta)
        val artifact = checkedStep("output", "Choose a writable output file and check available disk space.") {
            publishDocument(output) { writer ->
                checkedStep("render", "Check the requested format and layout for the selected sections.") {
                    engine.write(run, writer)
                }
            }
        }
        val checked = run.inspection.templates.single()
        return spec.commandLine().issued(json, output, artifact, run.runId, run.state, run.format, run.policy,
            run.questions, run.unavailable, checked.gaps, checked.diagnostics, approvals = run.approvals)
    }
}

/** A refusal is reported the same way by every command: one JSON object or one line on the error
 * stream, then exit 1, or 4 for what this build does not support. Only the diagnostics of a
 * failure are safe to show, so an unexpected one is given [code] and [remedy]. */
internal inline fun CommandLine.reporting(json: Boolean, code: String, remedy: String, action: () -> Int): Int = try {
    checkCancellation()
    action()
} catch (e: Exception) {
    val failure = when {
        e is CancellationException || Thread.currentThread().isInterrupted ->
            GenerationFailure.single("cancelled", "Generation cancelled. Retry the request.")
        e is GenerationFailure -> e
        else -> GenerationFailure.single(code, remedy, e)
    }
    val state = if (failure.unsupported) "unsupported" else "failed"
    err.println(if (json)
        ObjectMapper().writeValueAsString(mapOf("version" to 1, "state" to state,
            "message" to failure.summary, "diagnostics" to failure.diagnostics))
        else "Error: ${failure.message}")
    if (failure.unsupported) 4 else 1
}

/** The destination is never one of the inputs, nor a file of the asset stage or of a module. */
internal fun separateOutput(output: File, inputs: List<File>, folders: List<File>, remedy: String) = checkedStep("output", remedy) {
    val target = output.canonicalFile.toPath()
    require(inputs.none {
        target == it.canonicalFile.toPath() || (Files.exists(target) && Files.isSameFile(it.toPath(), target))
    } && folders.none { target.startsWith(it.canonicalFile.toPath()) }) { remedy }
}

/** Hand the parsed request to the worker, never the final destination or an unexpanded @file,
 * and report the receipt the supervisor verified. */
internal fun CommandLine.supervise(
    worker: GenerationWorker, operation: String, output: File, options: List<String>, allowPartial: Boolean, json: Boolean
): Int {
    val (exit, report) = checkedStep("worker-failed", "The generation worker did not return a valid result. Check the Java installation and available resources.") {
        worker.generate(operation, output, options, allowPartial)
    }
    val success = exit == 0 || exit == 3
    val message = when {
        json -> report.toString()
        success -> "${report["state"].asText()} [${report["format"].asText()}] ${output.path} · ${report["unavailable"].asInt()} questions not asked"
        else -> "Error: ${report["message"].asText()}"
    }
    (if (success) out else err).println(message)
    return exit
}

/** The receipt of an issued document: its request, state and coverage, and the size and digest
 * of the file. [result] is the digest of the saved result a document was rendered from.
 * [approvals] names whose approvals let a review ask its questions, where a module's did. */
internal fun CommandLine.issued(
    json: Boolean, output: File, artifact: Artifact, runId: String, state: String, format: String, policy: String,
    questions: Int, unavailable: Int, gaps: List<Gap>, diagnostics: List<Diagnostic>, result: String? = null,
    approvals: List<String> = emptyList()
): Int {
    val receipt = linkedMapOf<String, Any?>(
        "version" to 1, "runId" to runId, "state" to state, "format" to format, "policy" to policy,
        "sha256" to artifact.sha256, "bytes" to artifact.bytes, "questions" to questions,
        "unavailable" to unavailable, "gaps" to gaps, "diagnostics" to diagnostics)
    result?.let { receipt["result"] = it }
    if (approvals.isNotEmpty()) receipt["reviewApprovals"] = approvals
    out.println(if (json) ObjectMapper().writeValueAsString(receipt)
        else "$state [$format] ${output.path} · $unavailable questions not asked")
    return if (state == "partial") 3 else 0
}
