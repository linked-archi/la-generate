package archi.linked.generate

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import picocli.CommandLine
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** The worker receives a private output path. Only the supervisor can issue the
 * document. No worker response is trusted after cancellation or abnormal exit. */
internal class GenerationWorker(
    private val timeoutMillis: Long = 300_000,
    private val processBuilder: () -> ProcessBuilder = ::workerProcess
) {
    data class Response(val exit: Int, val report: JsonNode)

    /** [operation] names what the worker does: generate from a model, or render a saved result. */
    fun generate(operation: String, destination: File, arguments: List<String>, allowPartial: Boolean): Response {
        checkCancellation()
        val target = destination.toPath().toAbsolutePath()
        val directory = checkedStep("output", "Choose a writable output file and check available disk space.") {
            require(!Files.exists(target) || Files.isRegularFile(target)) { "Output must be a regular file." }
            Files.createDirectories(target.parent)
            Files.createTempDirectory(target.parent, ".la-generate-")
        }
        val job = Job(directory)
        val hook = Thread { job.close() }
        val runtime = Runtime.getRuntime()
        try {
            runtime.addShutdownHook(hook)
            val exit = job.execute(listOf(operation) + arguments, processBuilder(), timeoutMillis)
            return job.finish(exit, target, allowPartial)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CancellationException("Generation cancelled.")
        } finally {
            try {
                job.close()
            } finally {
                try {
                    runtime.removeShutdownHook(hook)
                } catch (_: IllegalStateException) {
                    // A concurrent JVM shutdown owns the same idempotent cleanup.
                }
            }
        }
    }

    private class Job(private val directory: Path) {
        private val document = directory.resolve("document")
        private val request = directory.resolve("request")
        private val reply = directory.resolve("response")
        private var child: Process? = null
        private var closed = false
        private val json = ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)

        fun execute(arguments: List<String>, builder: ProcessBuilder, timeoutMillis: Long): Int {
            val process = synchronized(this) {
                ensureRunning()
                // Use a file instead of pipes that could block a cancelled caller.
                json.writeValue(request.toFile(), arguments + listOf("--json", "--output=$document"))
                builder.redirectInput(request.toFile()).redirectOutput(reply.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start().also { child = it }
            }
            if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
                throw GenerationFailure.single("run-limit", "Generation exceeded its time limit. Request a smaller selection.")
            }
            return process.exitValue()
        }

        fun finish(exit: Int, target: Path, allowPartial: Boolean): Response {
            ensureRunning()
            if (exit == HEAP_EXHAUSTED) {
                throw GenerationFailure.single("run-limit", "Generation exceeded the worker heap. Use a smaller input or excerpt.")
            }
            val state = when (exit) {
                0 -> "complete"
                1 -> "failed"
                3 -> "partial"
                4 -> "unsupported"
                else -> error("Worker did not finish normally.")
            }
            require(Files.isRegularFile(reply, NOFOLLOW_LINKS) && Files.size(reply) in 1..4L * 1024 * 1024)
            val report = json.readTree(reply.toFile())
            require(report.path("version").asInt() == 1 && report.path("state").textValue() == state)
            val response = Response(exit, report)
            if (exit == 1 || exit == 4) {
                require(report.path("message").isTextual && !report.has("runId") && !report.has("sha256"))
                return response
            }
            require(exit != 3 || allowPartial)
            require(Files.isRegularFile(document, NOFOLLOW_LINKS) && Files.size(document) in 1..MAX_OUTPUT)
            val (bytes, hash) = document.toFile().readLocal(64) { it.transferTo(OutputStream.nullOutputStream()) }
            require(bytes == report.path("bytes").asLong() && hash == report.path("sha256").textValue()) {
                "Staged document differs from the generation receipt."
            }
            synchronized(this) {
                ensureRunning()
                checkedStep("output", "Choose a writable destination supporting atomic replacement.") {
                    adoptPermissions(document, target)
                    Files.move(document, target, ATOMIC_MOVE, REPLACE_EXISTING)
                }
            }
            return response
        }

        @Synchronized private fun ensureRunning() {
            if (closed) throw CancellationException("Generation cancelled.")
            checkCancellation()
        }

        @Synchronized fun close() {
            if (closed) return
            closed = true
            val process = child
            try {
                if (process != null && process.isAlive) {
                    process.destroyForcibly()
                    // join also works when the caller's interrupt flag is set.
                    process.onExit().orTimeout(5, TimeUnit.SECONDS).join()
                }
            } finally {
                Files.newDirectoryStream(directory).use { files -> files.forEach { Files.deleteIfExists(it) } }
                Files.deleteIfExists(directory)
            }
        }
    }
}

private const val HEAP_EXHAUSTED = 75

private fun workerProcess(): ProcessBuilder {
    val executable = Path.of(System.getProperty("java.home"), "bin", "java")
    val heap = minOf(512L, Runtime.getRuntime().maxMemory() / (1024 * 1024))
    return ProcessBuilder(executable.toString(), "-Xmx${heap}m", "-cp", System.getProperty("java.class.path"),
        WorkerMain::class.java.name)
}

/** A private JVM entry point, with no route to the legacy CLI or endpoint options. */
internal object WorkerMain {
    @JvmStatic fun main(args: Array<String>) {
        try {
            val request = ObjectMapper().readValue(System.`in`, Array<String>::class.java)
            val command: Any = when (request.firstOrNull()) {
                "generate" -> DocumentCommand()
                "render" -> RenderCommand()
                else -> error("Unknown worker operation.")
            }
            val cli = CommandLine(command).setExpandAtFiles(false)
            cli.err = cli.out
            exitProcess(cli.execute(*request.drop(1).toTypedArray()))
        } catch (_: OutOfMemoryError) {
            Runtime.getRuntime().halt(HEAP_EXHAUSTED)
        }
    }
}
