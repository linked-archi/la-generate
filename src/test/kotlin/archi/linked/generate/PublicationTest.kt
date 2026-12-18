package archi.linked.generate

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.*

/**
 * What a reader can rely on in an issued Markdown or HTML document, whoever wrote the names in
 * the model: one outline, tables with a name and header cells, nothing of the model's making
 * but text, and the same headings and rows in both formats.
 */
class PublicationTest {
    @TempDir lateinit var dir: File
    private val base = "https://example.org/retail/"
    private val source = File("examples/reviews/architecture.trig")
    private val index = File("examples/reviews/scopes.json")
    private val landscape = File("examples/reviews/landscape-views.trig")
    private val overview = "https://meta.linked.archi/core-deliverable-templates#ArchitectureOverviewDocument"
    private var issued = 0

    private fun issue(
        model: File, format: String, vararg options: String, expected: Int,
        template: String = "ArchitectureDefinitionDocument", author: String = "Review team"
    ): String {
        val output = dir.resolve("issue-${issued++}")
        val err = StringWriter()
        val meta = """{"date":"2026-12-18","author":${com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(author)}}"""
        val code = cli().setOut(PrintWriter(StringWriter(), true)).setErr(PrintWriter(err, true)).execute(
            "generate", "--model", model.path, "--template", template, "--format", format,
            "--output", output.path, "--meta", meta, *options)
        assertEquals(expected, code, err.toString())
        return output.readText()
    }

    private fun review(cycle: String, scopes: File = index) = arrayOf("--scope-file", scopes.path, "--project",
        base + if (cycle == "r1") "returns" else "checkout", "--cycle", base + cycle, "--allow-partial")

    // ---------------------------------------------------------------------
    // A reader of the two formats: outline and tables as cells of plain text.
    // ---------------------------------------------------------------------

    private data class Outline(val headings: List<Pair<Int, String>>, val tables: List<List<List<String>>>)

    private val entity = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "middot" to "·", "mdash" to "—")

    private fun plain(text: String): String = entity.replace(text) { match ->
        val name = match.groupValues[1]
        when {
            name.startsWith("#x") -> String(Character.toChars(name.drop(2).toInt(16)))
            name.startsWith("#") -> String(Character.toChars(name.drop(1).toInt()))
            else -> named[name] ?: fail("Unknown entity &$name;")
        }
    }.replace(Regex("\\s+"), " ").trim()

    private val tag = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9]*)((?:\s+[a-zA-Z_:][-a-zA-Z0-9_:.]*(?:\s*=\s*"[^"<>]*")?)*)\s*(/?)>""")
    private val attribute = Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)(?:\s*=\s*"([^"]*)")?""")
    private val void = setOf("meta", "br")
    private val elements = setOf("html", "head", "meta", "title", "style", "body", "main", "aside", "nav", "section",
        "h1", "h2", "h3", "p", "strong", "em", "code", "br", "dl", "dt", "dd", "ul", "li", "div", "blockquote", "a",
        "table", "caption", "thead", "tbody", "tr", "th", "td")
    private val attributes = setOf("lang", "charset", "name", "content", "id", "class", "href", "scope",
        "aria-label", "aria-labelledby", "data-occurrence-id")

    /** Reads the HTML as the bundled layouts write it. Anything else is a failure: an element or
     * attribute outside the two lists, an unquoted value, a stray angle bracket, an open element. */
    private fun html(text: String): Outline {
        assertTrue(text.startsWith("<!DOCTYPE html>\n<html lang=\"en\">"), "document type and language")
        val open = ArrayDeque<String>()
        val ids = mutableSetOf<String>()
        val references = mutableListOf<String>()
        val headings = mutableListOf<Pair<Int, String>>()
        val tables = mutableListOf<MutableList<MutableList<String>>>()
        val named = mutableListOf<Boolean>()
        val counts = mutableMapOf<String, Int>()
        var capture: StringBuilder? = null
        var title = ""
        var at = text.indexOf('>') + 1
        while (at < text.length) {
            if (text[at] != '<') {
                val next = text.indexOf('<', at).let { if (it < 0) text.length else it }
                assertFalse('>' in text.substring(at, next), "stray > near ${text.substring(at, minOf(next, at + 60))}")
                capture?.append(text, at, next)
                at = next
                continue
            }
            val match = tag.matchAt(text, at) ?: fail("Not an element near ${text.substring(at, minOf(text.length, at + 80))}")
            at = match.range.last + 1
            val name = match.groupValues[2]
            assertTrue(name in elements, "unexpected element <$name>")
            if (match.groupValues[1] == "/") {
                assertEquals(name, open.removeLastOrNull(), "closing </$name>")
                val content = capture?.toString()
                when (name) {
                    "h1", "h2", "h3" -> headings.add(name.drop(1).toInt() to plain(content!!))
                    "th", "td" -> tables.last().last().add(plain(content!!))
                    "title" -> title = plain(content!!)
                    else -> continue
                }
                capture = null
                continue
            }
            val given = attribute.findAll(match.groupValues[3]).associate { it.groupValues[1] to plain(it.groupValues[2]) }
            for (key in given.keys) assertTrue(key in attributes, "unexpected attribute $key on <$name>")
            given["id"]?.let { id ->
                assertTrue(Regex("[A-Za-z][\\w.-]*").matches(id), "id $id")
                assertTrue(ids.add(id), "duplicate id $id")
            }
            given["href"]?.let { href ->
                assertTrue(href.startsWith("#"), "a link out of the document: $href")
                references.add(href.drop(1))
            }
            given["aria-labelledby"]?.let(references::add)
            counts.merge(name, 1, Int::plus)
            when (name) {
                "style" -> {
                    val end = text.indexOf("</style>", at)
                    assertFalse('<' in text.substring(at, end), "markup in the style sheet")
                    at = end
                }
                "h1", "h2", "h3", "title" -> capture = StringBuilder()
                "table" -> {
                    tables.add(mutableListOf())
                    named.add("aria-labelledby" in given)
                }
                "caption" -> named[named.lastIndex] = true
                "tr" -> tables.last().add(mutableListOf())
                "th" -> {
                    assertTrue(given["scope"] in setOf("col", "row"), "a header cell says what it heads")
                    capture = StringBuilder()
                }
                "td" -> capture = StringBuilder()
            }
            if (name !in void && match.groupValues[4] != "/") open.addLast(name)
        }
        assertTrue(open.isEmpty(), "left open: $open")
        assertTrue(title.isNotBlank(), "document title")
        for (name in listOf("h1", "main", "body")) assertEquals(1, counts[name], "one <$name>")
        for (id in references) assertTrue(id in ids, "nothing has the id $id")
        assertTrue(named.all { it }, "every table has a name")
        assertEquals(1, headings.first().first, "the outline starts at the title")
        for ((before, after) in headings.zipWithNext()) assertTrue(after.first <= before.first + 1, "outline skips a level at ${after.second}")
        for (table in tables) assertEquals(1, table.map { it.size }.distinct().size, "ragged table $table")
        return Outline(headings, tables)
    }

    /** Reads the Markdown as the bundled layouts write it: no HTML, no link, no image. */
    private fun markdown(text: String): Outline {
        for (syntax in listOf("<", "![", "](")) assertFalse(syntax in text, "markup '$syntax' in the Markdown")
        val headings = mutableListOf<Pair<Int, String>>()
        val tables = mutableListOf<MutableList<List<String>>>()
        var inTable = false
        for (line in text.lines()) {
            val heading = Regex("^(#{1,6}) (.+)$").find(line)
            if (heading != null) headings.add(heading.groupValues[1].length to plain(heading.groupValues[2]))
            if (!line.startsWith("|")) {
                inTable = false
                continue
            }
            assertTrue(line.endsWith(" |"), "a table row ends its last cell: $line")
            val cells = line.removePrefix("|").removeSuffix("|").split(Regex("(?<!\\\\)\\|"))
                .map { plain(it.replace("\\|", "|")) }
            if (!inTable) tables.add(mutableListOf())
            inTable = true
            if (cells.all { it == "---" }) assertEquals(1, tables.last().size, "the rule follows the header row") else tables.last().add(cells)
        }
        for (table in tables) assertEquals(1, table.map { it.size }.distinct().size, "ragged table $table")
        return Outline(headings, tables)
    }

    private fun assertSameContent(markdown: String, html: String): Outline {
        val text = markdown(markdown)
        val page = html(html)
        // The HTML layout heads each list of views. The Markdown layout sets it in bold.
        assertEquals(text.headings, page.headings.filterNot { it == 3 to "Views" })
        assertEquals(text.tables, page.tables)
        return page
    }

    // ---------------------------------------------------------------------

    @Test fun `each review and the whole model give one outline and the same tables in both formats`() {
        val whole = dir.resolve("landscape.trig").apply { writeText(source.readText() + landscape.readText()) }
        // The Returns review once it has a view for each required viewpoint: complete without consent.
        val returns = dir.resolve("returns.trig").apply {
            writeText(source.readText() + File("examples/reviews/returns-views.trig").readText())
        }
        val approved = arrayOf("--scope-file", "examples/reviews/scopes-returns-views.json",
            "--project", base + "returns", "--cycle", base + "r1")
        val selections = listOf("c1", "c2", "r1").map { source to (review(it) to 3) } +
            listOf(whole to (emptyArray<String>() to 0), source to (arrayOf(*review("r1"), "--section", "5") to 0),
                returns to (approved to 0))
        for ((model, selection) in selections) {
            val (options, exit) = selection
            val markdown = issue(model, "markdown", *options, expected = exit)
            val page = assertSameContent(markdown, issue(model, "html", *options, expected = exit))
            val contents = page.tables.first()
            assertEquals(listOf("Section", "Asked", "Not asked", "With findings"), contents.first())
            val sections = page.headings.filter { it.first == 2 }.map { it.second }
            assertEquals(sections, contents.drop(1).map { it.first() }, "contents list every section in order")
            val questions = Regex("(\\d+) questions · (\\d+) not asked").find(markdown)!!.groupValues.drop(1).map { it.toInt() }
            assertEquals(questions[0], contents.drop(1).sumOf { it[1].toInt() + it[2].toInt() })
            assertEquals(questions[1], contents.drop(1).sumOf { it[2].toInt() })
        }
        val core = assertSameContent(issue(whole, "markdown", "--allow-partial", expected = 3, template = overview),
            issue(whole, "html", "--allow-partial", expected = 3, template = overview))
        assertEquals("Architecture Overview Document", core.headings.first().second)
    }

    @Test fun `an issue states its request its locks and its generator and cites every question`() {
        val receipt = StringWriter()
        val output = dir.resolve("receipt.html")
        assertEquals(3, cli().setOut(PrintWriter(receipt, true)).execute("generate", "--model", source.path,
            "--template", "ArchitectureDefinitionDocument", *review("r1"), "--format", "html", "--json",
            "--meta", """{"date":"2026-12-18","author":"Review team"}""", "--output", output.path))
        val run = com.fasterxml.jackson.databind.ObjectMapper().readTree(receipt.toString())
        val page = output.readText()
        val evidence = com.fasterxml.jackson.databind.ObjectMapper().readTree(issue(source, "json", *review("r1"), expected = 3))
        val inventory = evidence.at("/inspection/inventory").asText()
        assertContains(page, "Request <code>${run["runId"].asText()}</code>")
        assertContains(page, "Assets <code>$inventory</code>")
        assertContains(page, "Generated by la-generate $VERSION")
        // The same occurrences as the structured result of the same review, in the same order.
        val recorded = evidence.at("/context/answers").flatMap { it["questions"] }
        assertEquals(recorded.map { it["occurrenceId"].asText() },
            Regex("data-occurrence-id=\"([a-f0-9]{64})\"").findAll(page).map { it.groupValues[1] }.toList())
        assertEquals(recorded.map { it["question"]["iri"].asText() },
            Regex("<p class=\"evidence\">Question <code>([^<]+)</code>").findAll(page).map { it.groupValues[1] }.toList())
        val text = issue(source, "markdown", *review("r1"), expected = 3)
        assertContains(text, "- Assets `$inventory`")
        assertContains(text, "- Generated by la-generate $VERSION")
        assertEquals(21, Regex("(?m)^\\*Question\\* `https://meta\\.linked\\.archi/").findAll(text).count())
        // A question asked again points to the section that asked it first, and no other does.
        val asked = recorded.map { it["question"]["iri"].asText() }
        val repeated = asked.indices.count { asked[it] in asked.take(it) }
        assertEquals(4, repeated, "the scope of a viewpoint is asked in five sections")
        assertEquals(repeated, Regex("described under <a href=\"#businessDomain-0\">1\\. Business Domain</a>").findAll(page).count())
        assertEquals(repeated, Regex("described under \\*1\\. Business Domain\\*").findAll(text).count())
        assertEquals(repeated, Regex("described under").findAll(page).count())
        assertEquals(repeated, Regex("described under").findAll(text).count())
        assertEquals(System.getProperty("project.version"), VERSION, "the build and the documents name one version")
    }

    @Test fun `names from the model the index and the request stay text in both formats`() {
        // One piece of every syntax that a renderer would act on, and a cell separator.
        val hostile = "<img src=x onerror=alert(1)> <script>x</script> ![i](https://evil.example/i) [l](javascript:x) `c` a|b \\| &lt; \"q\" 'q' *e* _u_ ~~s~~ snake_case {{meta.title}}"
        var number = 0
        val labelled = Regex("skos:prefLabel \"[^\"]*\"@en").replace(source.readText() + landscape.readText()) {
            // Text that opens a block when it starts a line or a list item.
            val lead = listOf("# ", "~~~", "> ", "1. ", "- ", "=== ", "")[number % 7]
            "skos:prefLabel \"\"\"$lead${hostile.replace("\\", "\\\\")} n${number++}\"\"\"@en"
        }
        val model = dir.resolve("hostile.trig").apply { writeText(labelled) }
        val scopes = dir.resolve("hostile.json").apply {
            writeText(index.readText().replace("Returns architect", hostile.replace("\\", "\\\\").replace("\"", "\\\""))
                .replace("Returns steward", "# ${hostile.replace("\\", "\\\\").replace("\"", "\\\"")}"))
        }
        val reviewed = arrayOf(*review("r1", scopes))
        val documents = listOf(
            issue(model, "markdown", *reviewed, expected = 3, author = hostile) to issue(model, "html", *reviewed, expected = 3, author = hostile),
            issue(model, "markdown", expected = 0, author = hostile) to issue(model, "html", expected = 0, author = hostile))
        for ((markdown, page) in documents) {
            val outline = assertSameContent(markdown, page)
            // Shown in full, as the text it is.
            val cells = outline.tables.flatten().flatten()
            assertTrue(cells.any { hostile in it }, "the name is shown as written")
            assertContains(plain(markdown.lines().first { "Review team" !in it && it.startsWith("*2026-12-18") }), hostile)
            assertFalse("javascript:" in page.replace("[l](javascript:x)", ""))
            // Nothing in a name marks emphasis, and a name with an underscore inside stays readable.
            for (mark in listOf("*e*", "_u_", "~~s~~")) assertFalse(mark in markdown, mark)
            assertContains(markdown, "snake_case")
            // No line of the Markdown starts a block of the model's choosing: the layout alone
            // writes the headings, the one kind of quotation, the list items and the table rows.
            for (line in markdown.lines()) {
                if (line.startsWith(">")) assertTrue(line.startsWith("> *Does not prove:* "), line)
                if (line.startsWith("#")) assertTrue(Regex("^#{1,3} [A-Z0-9]").containsMatchIn(line), line)
                assertFalse(Regex("^\\s*(?:- )?(?:~~~|```|=+\\s*$|-{3,}\\s*$)|^\\s*- (?:[-+*>#~] |\\d+[.)] )").containsMatchIn(line), line)
            }
        }
        val scoped = documents.first()
        assertContains(plain(scoped.second.substringAfter("Owner ").substringBefore("</p>")), hostile)
        assertContains(plain(scoped.first.lines().first { it.startsWith("- Owner ") }), hostile)
    }

    @Test fun `the bundled templates offer the documented formats for both ArchiMate versions`() {
        fun offered(model: File, vararg options: String): Map<String, List<String>> {
            val out = StringWriter()
            assertEquals(0, cli().setOut(PrintWriter(out, true)).execute("list", "--model", model.path, "--json", *options))
            return com.fasterxml.jackson.databind.ObjectMapper().readTree(out.toString())["templates"].associate { template ->
                template["iri"].asText().removePrefix("https://meta.linked.archi/") to template["formats"].map { it.asText() }
            }
        }
        val both = listOf("markdown", "html")
        val text = listOf("markdown")
        fun documented(language: String) = mapOf(
            "$language/deliverable-templates#ArchitectureDefinitionDocument" to both,
            "$language/deliverable-templates#ArchitecturePrinciplesDocument" to text,
            "$language/deliverable-templates#ArchitectureRequirementsSpec" to text,
            "$language/deliverable-templates#ChangeImpactAssessment" to text,
            "core-deliverable-templates#ArchitectureOverviewDocument" to both,
            "core-deliverable-templates#ChangeImpactAssessment" to text,
            "core-deliverable-templates#SolutionDesignDocument" to both)
        assertEquals(documented("archimate4"), offered(source))
        assertEquals(documented("archimate3"), offered(File("src/test/resources/meta/examples/archimate3.2-questions-example.ttl"),
            "--manifest", "https://meta.linked.archi/archimate3/metamodel#ArchiMate3.2"))
    }

    @Test fun `a declared format alone is offered and a missing one never borrows a layout`() {
        val principles = "https://meta.linked.archi/archimate4/deliverable-templates#ArchitecturePrinciplesDocument"
        markdown(issue(source, "markdown", "--allow-partial", expected = 3, template = principles))
        val output = dir.resolve("previous.html").apply { writeText("previous") }
        val err = StringWriter()
        assertEquals(4, cli().setOut(PrintWriter(StringWriter(), true)).setErr(PrintWriter(err, true)).execute("generate",
            "--model", source.path, "--template", principles, "--format", "html", "--allow-partial", "--output", output.path))
        assertContains(err.toString(), "markdown, json")
        assertEquals("previous", output.readText())
    }
}
