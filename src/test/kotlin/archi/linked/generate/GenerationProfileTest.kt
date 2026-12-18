package archi.linked.generate

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.OutputStream
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.test.*

/** Run each input in a fresh JVM. Record observations without treating one
 * garbage collector's sampling pattern as a portable pass threshold. */
internal object GenerationProfile {
    private val memory = ManagementFactory.getMemoryMXBean()

    private fun <T> measure(stage: String, operation: () -> T): T {
        val peak = AtomicLong(memory.heapMemoryUsage.used)
        val sampler = thread(isDaemon = true) {
            while (!Thread.currentThread().isInterrupted) {
                peak.accumulateAndGet(memory.heapMemoryUsage.used, ::maxOf)
                LockSupport.parkNanos(1_000_000)
            }
        }
        try {
            return operation()
        } finally {
            sampler.interrupt()
            sampler.join()
            println("$stage maximum sampled heap bytes ${maxOf(peak.get(), memory.heapMemoryUsage.used)}")
        }
    }

    @JvmStatic fun main(args: Array<String>) {
        val base = "https://example.org/retail/"
        val output = File(args[1])
        val model = measure("parse") { ModelInput.read(File(args[0]), null, null) }
        val (engine, scope) = measure("resolve-and-select") {
            val inspector = Inspector(MetaAssets.open(null), model)
            val review = ReviewScopes(model, inspector.definitions.graph).select(
                File("examples/reviews/scopes.json"), base + "returns", base + "r1", false, true)
            DocumentEngine(inspector) to review
        }
        val run = measure("inspect-and-execute") {
            engine.execute(scope, "ArchitectureDefinitionDocument", emptyMap(), "json", null, true,
                """{"date":"2026-12-16","author":"Review team${"x".repeat(args[2].toInt())}"}""")
        }
        check(run.state == "partial" && run.questions == 21 && run.unavailable == 10)
        val artifact = measure("render-and-stage") {
            publishDocument(output) { engine.write(run, it) }
        }
        measure("verify-staged-bytes") {
            val (size, digest) = output.readLocal(64) { it.transferTo(OutputStream.nullOutputStream()) }
            check(size == artifact.bytes && digest == artifact.sha256)
        }
    }
}

class GenerationProfileTest {
    @TempDir lateinit var dir: File

    private fun profile(model: File, output: File, padding: Int, expected: Int = 0) {
        val log = dir.resolve("profile.log")
        val process = ProcessBuilder(File(System.getProperty("java.home"), "bin/java").path, "-Xmx512m",
            "-cp", System.getProperty("worker.test.classpath", System.getProperty("java.class.path")),
            GenerationProfile::class.java.name, model.path, output.path, padding.toString())
            .redirectErrorStream(true).redirectOutput(log).start()
        try {
            assertTrue(process.waitFor(90, TimeUnit.SECONDS))
            val report = log.readText()
            assertEquals(expected, process.exitValue(), report)
            if (expected == 0) println("${model.length()} input bytes, ${output.length()} output bytes\n$report")
            else assertContains(report, "64 MiB output limit")
        } finally {
            if (process.isAlive) process.destroyForcibly().waitFor()
        }
    }

    @Test fun `the same constrained heap can issue a small draft and a 64 MiB draft while refusing one more byte`() {
        val model = File("examples/reviews/architecture.trig")
        val output = dir.resolve("issue.json")
        profile(model, output, 0)
        val repetitions = Regex("Refunds").findAll(output.readText()).count()
        assertTrue(repetitions > 0)
        val remaining = MAX_OUTPUT - output.length()
        val synthetic = dir.resolve("large.trig").apply {
            writeText(model.readText().replace("\"Refunds\"", "\"Refunds${"r".repeat((remaining / repetitions).toInt())}\""))
        }
        val padding = (remaining % repetitions).toInt()
        profile(synthetic, output, padding)
        assertEquals(MAX_OUTPUT, output.length())
        val previous = output.readLocal(64) { it.transferTo(OutputStream.nullOutputStream()) }
        profile(synthetic, output, padding + 1, expected = 1)
        assertEquals(previous, output.readLocal(64) { it.transferTo(OutputStream.nullOutputStream()) })
        assertFalse(dir.list()!!.any { it.startsWith(".la-generate-") })
    }
}
