package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.ValueFactory
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.query.algebra.evaluation.function.Function
import org.eclipse.rdf4j.query.algebra.evaluation.function.FunctionRegistry
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.io.PrintWriter
import java.io.RandomAccessFile
import java.io.StringWriter
import java.io.Writer
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlin.test.*

private val example = File("examples/reviews/architecture.trig")

/** Child-only fixtures. A marker is written from inside the operation, before
 * reading a pipe whose writer stays open. Only process termination releases it. */
internal object BlockedWorker {
    @JvmStatic fun main(args: Array<String>) {
        val options = ObjectMapper().readValue(System.`in`, Array<String>::class.java)
        val document = File(options.single { it.startsWith("--output=") }.substringAfter("="))
        document.writeText("uncommitted")
        fun block(): Nothing {
            val input = PipedInputStream()
            PipedOutputStream(input).use {
                File(args[1]).writeText(ProcessHandle.current().pid().toString())
                input.read()
                error("Unexpected end of pipe")
            }
        }
        when (args[0]) {
            "input" -> block()
            "query" -> {
                val function = object : Function {
                    override fun getURI() = "https://example.org/test/pause"
                    @Deprecated("RDF4J callback")
                    override fun evaluate(factory: ValueFactory, vararg args: Value): Value = block()
                }
                FunctionRegistry.getInstance().add(function)
                val graph = GraphSource.fromModel(LinkedHashModel(), bounded = true)
                graph.table("SELECT (<${function.uri}>(?x) AS ?result) WHERE { VALUES ?x { 1 } }")
            }
            "render" -> {
                val engine = DocumentEngine(Inspector(MetaAssets.open(null), ModelInput.read(example, null, null)))
                val run = engine.execute(Selection(true), "ArchitectureDefinitionDocument", emptyMap(), "html", 5, false, null)
                engine.write(run, object : Writer() {
                    override fun write(buffer: CharArray, off: Int, len: Int) = block()
                    override fun close() = Unit
                    override fun flush() = Unit
                })
            }
            "tampered", "draft" -> {
                val draft = args[0] == "draft"
                val checksum = if (draft) document.readBytes().sha256() else "0".repeat(64)
                println(ObjectMapper().writeValueAsString(mapOf("version" to 1, "bytes" to document.length(),
                    "sha256" to checksum, "state" to if (draft) "partial" else "complete")))
                exitProcess(if (draft) 3 else 0)
            }
        }
        error("Worker fixture did not block")
    }
}

class GenerationWorkerTest {
    @TempDir lateinit var dir: File
    private val marker get() = dir.resolve("ready")
    private val issue get() = dir.resolve("issue.json")
    private val javaExecutable get() = File(System.getProperty("java.home"), "bin/java").path
    private val classpath get() = System.getProperty("worker.test.classpath", System.getProperty("java.class.path"))

    private fun worker(phase: String, timeoutMillis: Long = 30_000) = GenerationWorker(timeoutMillis) {
        ProcessBuilder(javaExecutable, "-Xmx256m", "-cp", classpath, BlockedWorker::class.java.name, phase, marker.path)
    }

    private fun run(worker: GenerationWorker): String {
        val out = StringWriter()
        val err = StringWriter()
        val code = cli(worker).setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true)).execute(
            "generate", "--model", example.path, "--template", "ArchitectureDefinitionDocument",
            "--output", issue.path, "--format", "json", "--json")
        assertEquals(1, code, err.toString())
        assertEquals("", out.toString())
        val response = ObjectMapper().readTree(err.toString())
        assertEquals("failed", response["state"].asText())
        assertFalse(response.has("runId") || response.has("sha256"))
        return response["diagnostics"].single()["code"].asText()
    }

    private fun preserved() {
        assertEquals("previous", issue.readText())
        assertTrue(dir.listFiles()!!.all { it == issue || it == marker }, dir.list()!!.joinToString())
    }

    @Test fun `interrupt a blocked input query and renderer without waiting for the worker deadline`() {
        for (phase in listOf("input", "query", "render")) {
            marker.delete()
            issue.writeText("previous")
            val supervisor = worker(phase)
            var result: String? = null
            var failure: Throwable? = null
            var interrupted = false
            val caller = thread {
                try {
                    result = run(supervisor)
                    interrupted = Thread.currentThread().isInterrupted
                } catch (e: Throwable) {
                    failure = e
                }
            }
            try {
                val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
                while (caller.isAlive && marker.length() == 0L && System.nanoTime() < end) Thread.sleep(10)
                failure?.let { throw it }
                assertTrue(marker.length() > 0L, "$phase worker exited before blocking. Received $result")
                val process = ProcessHandle.of(marker.readText().toLong()).orElseThrow()
                assertTrue(process.isAlive)
                val start = System.nanoTime()
                caller.interrupt()
                caller.join(5000)
                val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                println("Cancelled $phase after $elapsed ms")
                assertFalse(caller.isAlive)
                failure?.let { throw it }
                assertTrue(interrupted)
                assertFalse(process.isAlive)
                assertEquals("cancelled", result)
                preserved()
            } finally {
                caller.interrupt()
                caller.join(5000)
            }
        }
    }

    @Test fun `expiry stops a worker that never writes a response`() {
        issue.writeText("previous")
        assertEquals("run-limit", run(worker("input", 1500)))
        if (marker.exists()) assertFalse(ProcessHandle.of(marker.readText().toLong()).map { it.isAlive }.orElse(false))
        preserved()
    }

    @Test fun `a bad digest or unsolicited partial result never reaches the destination`() {
        for (case in listOf("tampered", "draft")) {
            issue.writeText("previous")
            assertEquals("worker-failed", run(worker(case)))
            preserved()
        }
    }

    @Test fun `the encoded limit includes supplementary characters and rejects an over-budget write before staging it`() {
        val bytes = ByteArrayOutputStream()
        val output = DocumentOutput(bytes, 6)
        output.writer(Charsets.UTF_8).use {
            it.write("é")
            it.write("🙂")
        }
        assertEquals(6, bytes.size())
        assertEquals(Artifact(6, bytes.toByteArray().sha256()), output.artifact())
        val refused = assertFailsWith<GenerationFailure> { output.write(1) }
        assertEquals("output-limit", refused.diagnostics.single().gap.code)
        assertEquals(6, bytes.size())
    }

    @Test fun `aborted streaming discards every staged byte`() {
        issue.writeText("previous")
        try {
            assertFailsWith<java.util.concurrent.CancellationException> {
                publishDocument(issue) {
                    it.write("partial")
                    it.flush()
                    Thread.currentThread().interrupt()
                }
            }
        } finally {
            Thread.interrupted()
        }
        preserved()
    }

    @Test fun `input checks reject large or growing files before the parser can retain them`() {
        val file = dir.resolve("input")
        val cap = 1024L * 1024
        RandomAccessFile(file, "rw").use { it.setLength(cap) }
        val (size, hash) = file.readLocal(1) { it.transferTo(java.io.OutputStream.nullOutputStream()) }
        assertEquals(cap, size)
        assertEquals(file.readBytes().sha256(), hash)
        assertFailsWith<GenerationFailure> {
            file.readLocal(1) { input ->
                file.appendText("x")
                input.transferTo(java.io.OutputStream.nullOutputStream())
            }
        }
        assertFailsWith<GenerationFailure> { file.readLocal(1) { fail("Unexpected parse") } }
    }
}
