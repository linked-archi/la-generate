package archi.linked.generate

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.TripleTerm
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.XSD
import java.io.File
import kotlin.test.*

class DocumentReaderTest {
    private val json = ObjectMapper()
    private val previous = File("src/test/resources/golden/section5-v1.json").readBytes()
    private val factory = SimpleValueFactory.getInstance()

    private fun edited(change: (ObjectNode) -> Unit): RecordedRun {
        val document = json.readTree(previous) as ObjectNode
        change(document)
        return DocumentReader.read(json.writeValueAsBytes(document))
    }

    @Test fun `read a saved document without executing queries or resolving dependencies`() {
        val run = DocumentReader.read(previous)
        assertEquals("37ce0eaf85925c1eec49b08f553660dd195c0a6978eca9906a1570fef8616e4b", run.id)
        val section = run.sections.single()
        assertEquals("8ba51846a79b37f22d62e537d02e04b2589a5c7fb1f8c9b4278b2e7ec741b50a", section.id)
        val (first, last) = section.results
        assertEquals("0bc55c18c9cddd87bcd9df1eee2514822e04e6502f50418cfd889302dc549912", first.id)
        assertEquals(2, first.table.rows.size)
        assertEquals(AnswerStatus.EMPTY, last.status)
        assertEquals(4, last.table.columns.size)
        assertTrue(last.table.rows.isEmpty())
        assertEquals(run, edited { document ->
            val assets = document.at("/inspection/assets") as ObjectNode
            val key = assets.fieldNames().next()
            assets.set<JsonNode>(key, assets.remove(key))
            (document.at("/context/sections/0") as ObjectNode).put("title", "Presentation only")
            document.put("additionalField", true)
        })
        assertNotEquals(run.id, edited { (it.at("/context/meta") as ObjectNode).put("author", "Reviewer") }.id)
        assertNotEquals(run.id, edited { (it.at("/inspection/assets") as ObjectNode).put("core/core-onto.ttl", "0".repeat(64)) }.id)
    }

    @Test fun `verify each identity independently when reading partially upgraded documents`() {
        val saved = DocumentReader.read(previous)
        val section = saved.sections.single()
        val question = "/context/answers/crossDomainOverview/questions/0"
        for ((pointer, field, id) in listOf(
            Triple("", "runId", saved.id),
            Triple("/inspection/templates/0/sections/0", "sectionId", section.id),
            Triple("/context/sections/0", "sectionId", section.id),
            Triple(question, "occurrenceId", section.results.first().id)
        )) {
            fun withId(value: String?) = edited { (it.at(pointer) as ObjectNode).put(field, value) }
            assertEquals(saved, withId(id))
            for (invalid in listOf(null, "wrong", "0".repeat(64), section.results.last().id)) {
                assertFailsWith<IllegalArgumentException>(field) { withId(invalid) }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            edited {
                it.put("runId", saved.id)
                (it.at("/context/meta") as ObjectNode).put("author", "Someone else")
            }
        }
        assertFailsWith<IllegalArgumentException> {
            edited { (it.at("/context/sections/0") as ObjectNode).put("occurrenceId", section.results.first().id) }
        }
    }

    @Test fun `two uses of the same question within one section have separate identities`() {
        val original = DocumentReader.read(previous).sections.single().results.first()
        val repeated = edited { document ->
            val questions = document.at("/inspection/templates/0/sections/0/questions") as ArrayNode
            val answers = document.at("/context/answers/crossDomainOverview/questions") as ArrayNode
            questions.set(1, questions[0])
            answers.set(1, answers[0].deepCopy<JsonNode>())
        }.sections.single().results
        assertEquals(original.id, repeated.first().id)
        assertEquals(original.question, repeated.last().question)
        assertNotEquals(original.id, repeated.last().id)
    }

    @Test fun `reject unsupported versions mismatched selections missing occurrences and fabricated success`() {
        for ((pointer, field, value) in listOf(
            Triple("", "version", "2"), Triple("", "questions", "1"), Triple("", "section", "6"),
            Triple("", "state", "\"partial\""), Triple("", "policy", "\"whole-model\""),
            Triple("/inspection/scope", "selected", "null"), Triple("/inspection/scope", "choices", "[1]"),
            Triple("/inspection/templates/0/sections/0", "questions", "[]"),
            Triple("/context/answers/crossDomainOverview/questions/0", "terms", "[]"),
            Triple("/context/answers/crossDomainOverview/questions/1", "status", "\"none-found\"")
        )) {
            assertFailsWith<IllegalArgumentException>(field) {
                edited { (it.at(pointer) as ObjectNode).set<JsonNode>(field, json.readTree(value)) }
            }
        }
        assertFails { DocumentReader.read(previous + previous) }
        assertFails { DocumentReader.read("""{"version":1,"version":1,"format":"json"}""".toByteArray()) }
    }

    @Test fun `typed cells preserve lexical form language directions and nested triples with local blank nodes`() {
        val b = factory.createBNode("private-source-label")
        val c = factory.createBNode("other-source-label")
        val statement = factory.createTripleTerm(b, RDF.TYPE, factory.createTripleTerm(c, RDF.TYPE, b))
        val values = listOf(null, iri("urn:test:item"), factory.createLiteral("001", XSD.INTEGER),
            factory.createLiteral("", XSD.STRING), factory.createLiteral("é", "fr"),
            factory.createLiteral("abc", "en", Literal.BaseDirection.LTR),
            factory.createLiteral("שלום", "he", Literal.BaseDirection.RTL), b, c, statement)
        val table = Table(values.indices.map { "column$it" }, listOf(values, values)).localBlankNodes()
        val columns = json.valueToTree<JsonNode>(table.columns)
        val cells = json.valueToTree<JsonNode>(table.rows.map { row -> row.map { it.cell() } })
        assertFalse("source-label" in cells.toString())
        val result = readTable(columns, cells)
        assertEquals(table, result.localBlankNodes())
        val row = result.rows.first()
        assertNull(row[0])
        assertEquals("001", row[2]!!.stringValue())
        assertNotEquals(row[7], row[8])
        assertSame(row[7], result.rows.last()[7])
        val outer = row.last() as TripleTerm
        assertEquals(row[7], outer.subject)
        assertEquals(row[7], (outer.getObject() as TripleTerm).getObject())
        assertNotEquals(row[7], readTable(columns, cells).rows.first()[7])
    }

    @Test fun `a malformed RDF cell cannot be read as a missing binding`() {
        val columns = json.readTree("""["term"]""")
        val iri = """{"type":"iri","value":"urn:test:item"}"""
        val literal = """{"type":"literal","datatype":"${XSD.STRING}","value":"x"}"""
        for (cell in listOf("""{"type":"iri","value":"relative"}""", """{"type":"bnode","value":""}""",
            """{"type":"literal","value":1}""", """{"type":"unexpected","value":"x"}""",
            """{"type":"literal","value":"x","datatype":"${XSD.STRING}","language":"en"}""",
            """{"type":"literal","value":"x","datatype":"${RDF.DIRLANGSTRING}","language":"en"}""",
            """{"type":"triple","value":[$literal,$iri,$iri]}""",
            """{"type":"triple","value":[$iri,$literal,$iri]}""",
            """{"type":"triple","value":[$iri,$iri,null]}""", "$iri,$iri"
        )) {
            assertFailsWith<IllegalArgumentException>(cell) { readTable(columns, json.readTree("[[$cell]]")) }
        }
    }
}
