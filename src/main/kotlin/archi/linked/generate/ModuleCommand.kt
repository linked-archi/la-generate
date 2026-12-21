package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import picocli.CommandLine.Command
import picocli.CommandLine.Model.CommandSpec
import picocli.CommandLine.Option
import picocli.CommandLine.Parameters
import picocli.CommandLine.ParameterException
import picocli.CommandLine.Spec
import java.io.File
import java.util.concurrent.Callable

@Command(mixinStandardHelpOptions = true, description = ["Work with a module of an organization's own."])
internal class ModuleCommand : Callable<Int> {
    @Spec lateinit var spec: CommandSpec

    override fun call(): Int =
        throw ParameterException(spec.commandLine(), "Name what to do with the module: la-generate module check FOLDER")
}

@Command(
    mixinStandardHelpOptions = true,
    description = ["Check a module's folder as a run would read it, without a model. Print its files and the digest to publish."]
)
internal class ModuleCheckCommand : Callable<Int> {
    @Spec lateinit var spec: CommandSpec
    @Parameters(paramLabel = "FOLDER", description = ["The module's folder, which holds its module.json"])
    lateinit var folder: File
    @Option(names = ["--assets"], description = ["Verified stage containing inventory.json and tree/"])
    var stage: File? = null
    @Option(names = ["--module"], paramLabel = "FOLDER", description = ["Another module this one requires, its folder. Repeatable."])
    var required: MutableList<File> = mutableListOf()
    @Option(names = ["--json"], description = ["Write the machine-readable report"])
    var json: Boolean = false

    override fun call(): Int {
        val cli = spec.commandLine()
        return cli.reporting(json, "invalid-module", "Check the module's folder and its module.json.") {
            val module = Module.read(folder)
            val others = readModules(required, emptyMap())
            val assets = checkedStep("missing-asset", "Check the verified asset inventory.") {
                MetaAssets.open(stage, listOf(module) + others)
            }
            val report = assets.check(module)
            cli.out.println(if (json) ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report)
                else describe(report, module.listing))
            0
        }
    }

    private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

    /** The listing as sha256sum prints it, then what the files make. */
    private fun describe(report: ModuleReport, listing: String) = buildString {
        append(listing)
        appendLine()
        appendLine("Module ${report.id} ${report.moduleVersion}  SHA-256 ${report.sha256}")
        appendLine("Metamodels  ${report.defines.joinToString()}")
        if (report.requires.isNotEmpty()) appendLine("Requires  ${report.requires.joinToString()}")
        for (t in report.templates) {
            appendLine("${t.label}  ${t.iri}")
            appendLine("  Formats  ${t.formats.joinToString()}  Layout  ${t.layout ?: "bundled"}")
        }
        val questions = report.review.getValue("questions")
        val selects = report.review.getValue("selects")
        if (questions.isNotEmpty() || selects.isNotEmpty()) {
            appendLine("Approved for a review  ${count(questions.size, "question")}, ${count(selects.size, "inline SELECT")}")
        }
        append("Checked without a model. A run checks what depends on one.")
    }
}
