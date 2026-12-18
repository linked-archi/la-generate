package archi.linked.generate

import archi.linked.generate.Fixtures.Language
import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RDF4J
import org.eclipse.rdf4j.model.vocabulary.RDFS
import org.eclipse.rdf4j.query.impl.SimpleDataset
import org.eclipse.rdf4j.repository.sail.SailRepository
import org.eclipse.rdf4j.sail.memory.MemoryStore
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercise the real exporter alongside independent named and merged metamodel layouts. */
internal class QuestionParity(private val tree: File) {
    private val json = ObjectMapper()

    fun write(file: File) {
        val languages = Language.entries.map { checkLanguage(it) }
        file.parentFile.mkdirs()
        json.writeValue(file, mapOf("version" to 1,
            "lockDigest" to File("gradle/meta.properties").readBytes().sha256(), "languages" to languages))
    }

    private fun checkLanguage(language: Language): Map<String, Any> {
        val am4 = language == Language.ARCHIMATE4
        val manifest = "https://meta.linked.archi/" + if (am4) "archimate4/metamodel#ArchiMate4"
            else "archimate3/metamodel#ArchiMate3.2"
        val input = ModelInput.read(language.example, null, manifest)
        val definitions = MetaAssets.open(null).resolve(input.manifests)
        val cases = tree.resolve("examples/${language.stem}-questions-example.expected.tsv")
        val lines = cases.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val prefixes = lines.filter { it.first() == "@prefix" }.associate { it[1] to it[2] }
        fun expand(term: String) = prefixes.getValue(term.substringBefore(':')) + term.substringAfter(':')
        fun items(text: String) = if (text == "-") emptyList() else text.split(" ")
        fun bindings(text: String) = items(text).associate { it.substringBefore('=') to expand(it.substringAfter('=')) }
        val defaults = bindings(lines.single { it.first() == "*" }[1])
        val expected = lines.filter { it.first() !in setOf("@prefix", "*") }
        assertEquals(if (am4) 50 else 47, expected.size)
        val ids = definitions.graph.individuals("ModelQuestion").map { it.stringValue() }
        val questions = Sources(GraphSource.fromModel(definitions.graph)).use { Questions.load(it, ids) }
        assertEquals(if (am4) 41 else 40, questions.size)

        // A query repeated by two expected columns is evaluated once per variant.
        val requests = linkedMapOf<Pair<String, Map<String, String>>, Request>()
        fun schedule(q: Question, values: Map<String, String>, scenario: String): Request {
            val args = q.parameters.map { it.variable }.filter { it in values }.associateWith { values.getValue(it) }
            return requests.getOrPut(q.iri to args) {
                Request(q, args, Questions.buildQuery(q, args, null))
            }.also { it.scenarios.add(scenario) }
        }
        for (q in questions.values.sortedBy { it.iri }) {
            val required = q.parameters.filterNot { it.optional }.associate { it.variable to defaults.getValue(it.variable) }
            schedule(q, defaults, "all")
            schedule(q, required, "required")
        }
        for (line in expected) {
            require(line.size == 4) { "Invalid expected row in ${cases.name}" }
            val (name, params, column, values) = line
            val request = schedule(questions.getValue(expand(name)), defaults + bindings(params), "expected")
            request.checks.add(Check(column, items(values).map(::expand).toSortedSet()))
        }

        val inferred = inferTypes(input.graph, definitions.facts)
        assertTrue(inferred.isNotEmpty())
        val results = linkedMapOf<Request, Table>()
        for (expanded in listOf(false, true)) {
            val graph = LinkedHashModel(input.graph).apply { if (expanded) addAll(inferred) }
            Sources.local(graph, definitions, ExecutionPolicy(false)).use { sources ->
                val repository = SailRepository(MemoryStore())
                repository.init()
                try {
                    repository.connection.use { connection ->
                        val meta = iri("urn:test:metamodel")
                        connection.add(graph)
                        connection.add(definitions.facts, meta)
                        val named = SimpleDataset().apply {
                            addDefaultGraph(RDF4J.NIL)
                            addNamedGraph(meta)
                        }
                        val merged = SimpleDataset().apply {
                            addDefaultGraph(RDF4J.NIL)
                            addDefaultGraph(meta)
                        }
                        for (request in requests.values) {
                            val label = "$language ${request.question.iri} ${request.bindings} expanded=$expanded"
                            val actual = sources.forQuestion(request.question).questionTable(request.query)
                            val baseline = results.getOrPut(request) { actual }
                            if (expanded) compare(baseline, actual, "$label export")
                            val query = connection.prepareTupleQuery(request.query)
                            query.maxExecutionTime = 30
                            for ((layout, dataset) in listOf("named" to named, "merged" to merged)) {
                                query.dataset = dataset
                                val reference = query.evaluate().use { result ->
                                    val names = result.bindingNames
                                    Table(names, buildList {
                                        while (result.hasNext()) {
                                            val row = result.next()
                                            add(names.map { row.getValue(it) })
                                        }
                                    })
                                }
                                compare(baseline, reference, "$label $layout")
                            }
                        }
                    }
                } finally {
                    repository.shutDown()
                }
            }
        }

        val runs = results.map { (request, table) ->
            for (check in request.checks) {
                val index = table.columns.indexOf(check.column)
                assertTrue(index >= 0, "Missing ${check.column} for ${request.question.iri}")
                val actual = table.rows.mapNotNull { it[index]?.stringValue() }.toSet()
                assertEquals(check.values, actual, "${request.question.iri} ${request.bindings} ${check.column}")
            }
            mapOf("iri" to request.question.iri, "bindings" to request.bindings,
                "scenarios" to request.scenarios, "checks" to request.checks, "columns" to table.columns,
                "rows" to table.rows.map { row -> row.map { it.cell() } })
        }
        return mapOf(
            "stem" to language.stem, "directory" to language.dir, "manifest" to manifest,
            "templates" to definitions.owners.keys.sorted(), "modelDigest" to input.digest,
            "inferred" to inferred.map { listOf(it.subject.stringValue(), it.getObject().stringValue()) },
            "questions" to questions.size, "runs" to runs
        )
    }

    private class Request(val question: Question, val bindings: Map<String, String>, val query: String) {
        val scenarios = linkedSetOf<String>()
        val checks = mutableListOf<Check>()
    }
    private data class Check(val column: String, val values: Set<String>)

    private fun compare(expected: Table, actual: Table, label: String) {
        assertEquals(expected.columns, actual.columns, label)
        // Keep duplicate counts. Only this aggregate's member order is unspecified.
        fun counts(table: Table) = table.rows.groupingBy { row ->
            row.mapIndexed { i, value ->
                if (table.columns[i] == "outgoing" && value != null)
                    value.cell()!! + ("value" to value.stringValue().split("; ").sorted())
                else value.cell()
            }
        }.eachCount()
        assertEquals(counts(expected), counts(actual), label)
    }

    /** The same bounded RDFS closure as the published question fixtures, only for model members. */
    private fun inferTypes(input: Model, facts: Model): Model {
        val graph = LinkedHashModel(facts).apply { addAll(input) }
        val include = setOf("ModelConcept", "Element", "QualifiedRelationship", "View").map(::arch).toSet()
        val abstract = graph.filter(null, arch("isAbstractClass"), null)
            .filter { it.getObject().stringValue() == "true" }.map { it.subject }.toSet()
        val extra = LinkedHashModel()
        for (member in input.filter(null, arch("inModel"), null).subjects()) {
            require(member is IRI)
            val seen = input.filter(member, RDF.TYPE, null).objects().filterIsInstance<IRI>().toMutableSet()
            val queue = ArrayDeque(seen)
            while (queue.isNotEmpty()) {
                for (parent in graph.filter(queue.removeFirst(), RDFS.SUBCLASSOF, null).objects().filterIsInstance<IRI>()) {
                    if (!seen.add(parent)) continue
                    queue.addLast(parent)
                    if (parent in include || parent in abstract) extra.add(member, RDF.TYPE, parent)
                }
            }
        }
        return extra
    }
}
