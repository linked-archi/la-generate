package archi.linked.generate

import org.junit.jupiter.api.io.TempDir
import picocli.CommandLine
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeliveryTest {
    @TempDir lateinit var dir: File

    private val source get() = File(dir, "model.ttl").apply {
        writeText(Fixtures.PREFIXES + """
            ex:model a arch:Model .
            ex:d a arch:Diagram ; arch:viewConformsToViewpoint ex:Layered ;
                skos:prefLabel "Order flow" ; arch:inModel ex:model .
            ex:a arch:inView ex:d ; skos:prefLabel "Shop" ; arch:inModel ex:model .
        """)
    }

    private fun template(body: String) = File(dir, "template.ttl").apply {
        writeText(Fixtures.PREFIXES + """
            @prefix dt: <https://meta.linked.archi/core-deliverable-templates#> .
            ex:T a arch:DeliverableTemplate ; skos:prefLabel "Demo" ; $body
        """)
    }

    private val query = """
        arch:templateHasSection ex:Rows .
        ex:Rows arch:sectionOrder 1 ; arch:sectionResultKey "rows" ;
            arch:sectionQuery "SELECT ?name WHERE { VALUES ?name { 'Shop' } }" .
    """
    private val output get() = File(dir, "issue.md")

    private fun run(file: File, vararg args: String): Int =
        CommandLine(GenerateCommand()).execute("--data", source.path, "--template-file", file.path,
            "--template-id", "T", "--output", output.path, *args)

    private fun rejected(file: File, code: Int, vararg args: String) {
        output.writeText("previous issue")
        assertEquals(code, run(file, *args))
        assertEquals("previous issue", output.readText())
    }

    @Test
    fun `explicit files hold a parameter to its class once for every question that takes it`() {
        val data = File(dir, "decisions.ttl").apply {
            writeText(Fixtures.PREFIXES + """
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                ex:model a arch:Model .
                ex:adr a ex:Decision ; skos:prefLabel "ADR 1" ; arch:inModel ex:model .
                ex:record a ex:Record ; skos:prefLabel "ADR 2" ; arch:inModel ex:model .
                ex:shop a ex:Component ; skos:prefLabel "Shop" ; arch:inModel ex:model .
            """)
        }
        val question = { name: String -> """
            ex:$name a arch:ModelQuestion ; skos:prefLabel "$name"@en ; arch:resultKey "$name" ;
                sh:parameter [ sh:path arch:focus ; sh:class ex:Decision ] ;
                sh:select "SELECT ?x WHERE { BIND(?focus AS ?x) }" .
        """ }
        val file = template("""
            arch:templateParameter [ a sh:Parameter ; sh:path arch:focus ] ;
            arch:templateHasSection ex:Brief .
            ex:Brief arch:sectionOrder 1 ; arch:sectionResultKey "brief" ; skos:prefLabel "1. Brief"@en ;
                arch:sectionAsks ( ex:first ex:second ) .
            ex:Record <http://www.w3.org/2000/01/rdf-schema#subClassOf> ex:Decision .
        """ + question("first") + question("second"))
        fun generate(focus: String): Pair<Int, String> {
            val err = ByteArrayOutputStream()
            val previous = System.err
            System.setErr(PrintStream(err, true, Charsets.UTF_8))
            try {
                val code = CommandLine(GenerateCommand()).execute(
                    "--data", data.path, "--template-file", file.path, "--template-id", "T",
                    "--param", "focus=https://example.org/test/$focus", "--output", output.path)
                return code to err.toString(Charsets.UTF_8)
            } finally {
                System.setErr(previous)
            }
        }
        val (refused, message) = generate("shop")
        assertEquals(1, refused)
        assertFalse(output.exists())
        assertContains(message, "--param focus=<https://example.org/test/shop> is not of class " +
            "<https://example.org/test/Decision> (for 2 questions).")
        assertEquals(1, Regex("is not of class").findAll(message).count())
        assertEquals(0, generate("adr").first)
        assertEquals(0, generate("record").first)
    }

    @Test
    fun `a custom Markdown table has no blank lines between rows`() {
        val layout = dir.resolve("table.md.hbs").apply {
            writeText("| Name |\n| --- |\n{{#each rows}}\n| {{name}} |\n{{/each}}\n")
        }
        val input = template(query.replace("'Shop'", "'Shop' 'Warehouse'").replace(" } }", " } } ORDER BY ?name"))
        assertEquals(0, run(input, "--hbs", layout.path))
        assertEquals("| Name |\n| --- |\n| Shop |\n| Warehouse |", output.readText().trim())
    }

    @Test
    fun `missing keys preserve ordered query viewpoint and narrative sections`() {
        val file = template("""
            arch:templateHasSection ex:Overview, ex:Rows, _:note .
            _:note arch:sectionOrder 3 ; skos:prefLabel "Notes" ; skos:definition "Review on Friday" .
            ex:Overview arch:sectionOrder 2 ; arch:sectionViewpoint ex:Layered ; skos:prefLabel "View" .
            ex:Rows arch:sectionOrder 1 ; arch:sectionQuery "SELECT ?n WHERE { VALUES ?n { 42 } }" .
        """)
        val run = Fixtures.generate(file, "T", listOf(source))
        assertEquals(listOf("Rows", "Overview", "section3"), run.template.sections.map { it.resultKey })
        assertContains(run.text, "| 42 |")
        assertContains(run.text, "Order flow")
        assertContains(run.text, "Shop")
        assertContains(run.text, "Review on Friday")
        assertFalse("No elements" in run.text)
        assertEquals(0, run(file, "--section", "2", "--format", "html"))
        assertContains(output.readText(), "Order flow")
        assertFalse("Review on Friday" in output.readText())
        rejected(file, 1, "--section", "9")
    }

    @Test
    fun `ambiguous orders keys or section definitions cannot silently replace a dataset`() {
        for (invalid in listOf(
            "arch:sectionOrder 1", "arch:sectionOrder 2 ; arch:sectionResultKey \"rows\"",
            "arch:sectionOrder 2 ; arch:sectionResultKey \"meta\"", "arch:sectionOrder 2, 3",
            "arch:sectionOrder 2 ; arch:sectionResultKey \" \"", "arch:sectionResultKey \"missingOrder\""
        )) {
            val file = template(query.replace("ex:Rows .", "ex:Rows, ex:Other .") +
                "ex:Other skos:definition \"Notes\" ; $invalid .")
            assertFailsWith<IllegalArgumentException>(invalid) { Fixtures.generate(file, "T", listOf(source)) }
        }
    }

    @Test
    fun `a viewpoint requirement without template sections cannot produce a title alone`() {
        rejected(template("arch:templateRequiresViewpoint ex:Layered ."), 4)
    }

    @Test
    fun `inline errors preserve earlier output and a valid empty result still renders`() {
        rejected(template(query.replace("SELECT ?name", "BAD SELECT")), 1)
        assertEquals(0, run(template(query.replace("VALUES ?name { 'Shop' }", "FILTER(false)"))))
        assertContains(output.readText(), "No elements found")
    }

    @Test
    fun `unsupported and undeclared formats never publish a disguised file`() {
        val file = template("arch:templateHasFormat dt:MarkdownFormat, dt:PDFFormat ; $query")
        for (format in listOf("html", "pdf", "d2", "plantuml", "mermaid", "unknown")) {
            rejected(file, 4, "--format", format)
        }
        assertEquals(0, run(file, "--format", "all", "--output-dir", dir.path))
        assertContains(File(dir, "T.md").readText(), "Shop")
        assertFalse(File(dir, "T.html").exists())
        assertFalse(File(dir, "T.mmd").exists())
    }

    @Test
    fun `layout path preserves directories and compound suffix and explicit override wins`() {
        val layout = File(dir, "templates/team/report.md.hbs")
        layout.parentFile.mkdirs()
        val file = template("arch:templateResource \"templates/team/report.md.hbs\" ; $query")
        rejected(file, 1)
        layout.writeText("Exact {{#each rows}}{{name}}{{/each}}")
        for (root in listOf(dir, File(dir, "templates"))) {
            assertEquals(0, run(file, "--templates-dir", root.path))
            assertEquals("Exact Shop", output.readText())
        }
        assertEquals(0, run(file))
        assertEquals("Exact Shop", output.readText())
        val override = File(dir, "custom.hbs").apply { writeText("Override {{#each rows}}{{name}}{{/each}}") }
        assertEquals(0, run(file, "--hbs", override.path))
        assertEquals("Override Shop", output.readText())
        rejected(file, 1, "--hbs", File(dir, "missing.hbs").path)
        layout.writeText("{{#each rows}}")
        rejected(file, 1)
    }

    @Test
    fun `an incomplete layout cannot drop a section`() {
        val layout = File(dir, "report.md.hbs").apply { writeText("{{#each rows}}{{name}}{{/each}}") }
        val file = template(query.replace("ex:Rows .", "ex:Rows, ex:More .") + """
            ex:More arch:sectionOrder 2 ; arch:sectionResultKey "other" ;
                arch:sectionQuery "SELECT ?n WHERE { VALUES ?n { 42 } }" .
        """)
        rejected(file, 1, "--hbs", layout.path)
    }

    @Test
    fun `unknown list structure is rejected before rendering`() {
        for (invalid in listOf(
            "arch:sectionAsks () .",
            "arch:sectionAsks [ rdf:first ex:Question ] .",
            "arch:sectionAsks _:head . _:head rdf:first ex:Question ; rdf:rest _:head .",
            "arch:sectionAsks ( ex:Question ) ; arch:sectionQuery \"SELECT * WHERE {}\" ."
        )) {
            val file = template("arch:templateHasSection ex:S . ex:S arch:sectionOrder 1 ; $invalid")
            rejected(file, 1)
        }
    }

    @Test
    fun `a failed second format leaves both existing documents untouched`() {
        val file = template("arch:templateHasFormat dt:HTMLFormat, dt:MarkdownFormat ; $query")
        val md = File(dir, "T.md").apply { writeText("original Markdown") }
        val html = File(dir, "T.html").apply { writeText("original HTML") }
        File(dir, "demo-html.hbs").writeText("Markdown {{#each rows}}{{name}}{{/each}}")
        assertEquals(1, run(file, "--format", "all", "--templates-dir", dir.path, "--output-dir", dir.path))
        assertEquals("original Markdown", md.readText())
        assertEquals("original HTML", html.readText())
    }

    @Test
    fun `a resource cannot escape the template directory`() {
        for (path in listOf("../team/report.md.hbs", "https://example.org/report.md.hbs", "/file.md.hbs")) {
            rejected(template("arch:templateResource \"$path\" ; $query"), 1)
        }
    }

    @Test
    fun `unbound variables retain their columns and only the selected section appears`() {
        val file = template("""
            arch:templateHasSection ex:Rows, ex:Intro ; arch:templateResource "custom.md.hbs" .
            ex:Intro arch:sectionOrder 1 ; skos:definition "Other evidence" .
            ex:Rows arch:sectionOrder 2 ; arch:sectionQuery "SELECT ?missing ?n WHERE { VALUES ?n { 42 } }" .
        """)
        File(dir, "custom.md.hbs").writeText("Other evidence {{#each Rows}}{{n}}{{/each}}")
        assertEquals(0, run(file, "--section", "2"))
        assertContains(output.readText(), "| missing | n |")
        assertContains(output.readText(), "|  | 42 |")
        assertFalse("Other evidence" in output.readText())
    }
}
