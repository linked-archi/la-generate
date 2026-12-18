package archi.linked.generate

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.*

/** Who may read a written document. Each test covers the three ways a document reaches its place:
 * staged by the worker, moved by the launcher, and written from explicit files. */
class DocumentPermissionsTest {
    @TempDir lateinit var dir: File
    private val review = arrayOf("--scope-file", "examples/reviews/scopes.json",
        "--project", "https://example.org/retail/returns", "--cycle", "https://example.org/retail/r1")

    @BeforeTest fun posixOnly() =
        assumeTrue(Files.getFileAttributeView(dir.toPath(), PosixFileAttributeView::class.java) != null)

    private fun mode(file: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath()))

    private fun earlier(name: String, mode: String) = File(dir, name).apply {
        writeText("earlier")
        Files.setPosixFilePermissions(toPath(), PosixFilePermissions.fromString(mode))
    }

    /** The launcher and its separate worker, as a user runs them. Section 5 of the Returns review is complete. */
    private fun issue(output: File, vararg options: String): Int =
        cli(GenerationWorker()).setOut(PrintWriter(StringWriter())).setErr(PrintWriter(StringWriter())).execute(
            "generate", "--model", "examples/reviews/architecture.trig", *review,
            "--template", "ArchitectureDefinitionDocument", "--output", output.path, *options)

    @Test fun `a new document takes the permissions of any file created beside it`() {
        val probe = File(dir, "probe").apply { assertTrue(createNewFile()) }
        val usual = mode(probe)
        val staged = File(dir, "staged.md")
        val explicit = File(dir, "explicit.md")
        val issued = File(dir, "issued.md")
        publishDocument(staged) { it.write("text") }
        publishFiles(mapOf(explicit to "text"))
        assertEquals(0, issue(issued, "--section", "5"))
        for (file in listOf(staged, explicit, issued)) assertEquals(usual, mode(file), file.name)
        assertEquals(setOf(probe, staged, explicit, issued), dir.listFiles()!!.toSet())
    }

    @Test fun `a document keeps the permissions of the file it replaces`() {
        for (mode in listOf("rw-------", "rw-r-----", "rw-rw-r--", "r--r--r--")) {
            val staged = earlier("staged $mode", mode)
            val explicit = earlier("explicit $mode", mode)
            val issued = earlier("issued $mode", mode)
            publishDocument(staged) { it.write("text") }
            publishFiles(mapOf(explicit to "text"))
            assertEquals(0, issue(issued, "--section", "5"))
            for (file in listOf(staged, explicit, issued)) {
                assertEquals(mode, mode(file), file.name)
                assertNotEquals("earlier", file.readText(), file.name)
            }
        }
        assertEquals(12, dir.listFiles()!!.size)
    }

    @Test fun `a refused document leaves the earlier file with its permissions`() {
        val staged = earlier("staged", "rw-r-----")
        val issued = earlier("issued", "rw-r-----")
        assertFailsWith<IllegalStateException> { publishDocument(staged) { error("stopped") } }
        assertEquals(1, issue(issued))
        for (file in listOf(staged, issued)) {
            assertEquals("rw-r-----", mode(file), file.name)
            assertEquals("earlier", file.readText(), file.name)
        }
        assertEquals(setOf(staged, issued), dir.listFiles()!!.toSet())
    }
}
