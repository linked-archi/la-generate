package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.repository.Repository
import org.eclipse.rdf4j.repository.sail.SailRepository
import org.eclipse.rdf4j.repository.sparql.SPARQLRepository
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.eclipse.rdf4j.sail.memory.MemoryStore
import java.io.File

/** A SELECT result: the projected variables in order, and one list of values per row. */
data class Table(val columns: List<String>, val rows: List<List<Value?>>)

/**
 * Abstraction over a SPARQL-queryable graph — either in-memory (local files)
 * or remote (SPARQL endpoint).
 *
 * Local files are read as ONE graph: every triple goes into the default graph, whatever graph a
 * TriG or N-Quads file puts it in, so a triple written into several graphs is there once. That is
 * how the questions are written (for the model and its metamodel together, as meta's question
 * check runs them merged) and how a section query has always read its data.
 */
class GraphSource private constructor(private val repo: Repository) {

    companion object {
        fun fromFiles(files: List<File>, debug: Boolean = false): GraphSource {
            val repo = SailRepository(MemoryStore())
            repo.init()
            repo.connection.use { conn ->
                files.forEach { f ->
                    require(f.isFile) { "File not found: ${f.path}" }
                    val format = Rio.getParserFormatForFileName(f.name).orElse(RDFFormat.TURTLE)
                    if (debug) println("[debug] Loading: ${f.name} (${format.name})")
                    // A null context puts every statement in the default graph, ignoring the graph
                    // the file names: the dataset read as one graph, each triple once.
                    conn.add(f, f.toURI().toString(), format, null as Resource?)
                }
            }
            if (debug) {
                repo.connection.use { conn ->
                    println("[debug] Graph: ${conn.size()} triples")
                }
            }
            return GraphSource(repo)
        }

        fun fromEndpoint(url: String, debug: Boolean = false): GraphSource {
            val repo = SPARQLRepository(url)
            repo.init()
            if (debug) println("[debug] Connected to endpoint: $url")
            return GraphSource(repo)
        }
    }

    /** Rows as strings: what a section query's rows have always been. */
    fun select(sparql: String): List<Map<String, String?>> {
        val results = mutableListOf<Map<String, String?>>()
        repo.connection.use { conn ->
            conn.prepareTupleQuery(sparql).evaluate().use { res ->
                while (res.hasNext()) {
                    val bindings = res.next()
                    val row = mutableMapOf<String, String?>()
                    res.bindingNames.forEach { name ->
                        row[name] = bindings.getValue(name)?.let { valueToString(it) }
                    }
                    results.add(row)
                }
            }
        }
        return results
    }

    /** Rows as RDF values, in the order the query projects its variables. */
    fun table(sparql: String): Table {
        repo.connection.use { conn ->
            conn.prepareTupleQuery(sparql).evaluate().use { res ->
                val columns = res.bindingNames.toList()
                val rows = mutableListOf<List<Value?>>()
                while (res.hasNext()) {
                    val bindings = res.next()
                    rows.add(columns.map { bindings.getValue(it) })
                }
                return Table(columns, rows)
            }
        }
    }

    fun ask(sparql: String): Boolean = repo.connection.use { conn ->
        conn.prepareBooleanQuery(sparql).evaluate()
    }

    /** The prefixes the loaded files declare (the first file to declare a prefix wins). */
    fun namespaces(): Map<String, String> = try {
        repo.connection.use { conn ->
            conn.namespaces.use { ns ->
                buildMap { while (ns.hasNext()) ns.next().let { put(it.prefix, it.name) } }
            }
        }
    } catch (e: Exception) {
        emptyMap() // an endpoint need not say
    }

    fun close() {
        repo.shutDown()
    }

    private fun valueToString(value: Value): String = when (value) {
        is Literal -> value.stringValue()
        is IRI -> value.stringValue()
        else -> value.toString()
    }
}

/**
 * Where definitions are looked up: the template file, then the data. A question, a viewpoint's
 * label or a template may be in either; the data is what questions are asked of.
 */
class Sources(val data: GraphSource, val definitions: GraphSource? = null) {

    /** The rows of [sparql] from the definitions and then the data, concatenated. */
    fun lookup(sparql: String): List<Map<String, Value?>> =
        listOfNotNull(definitions, data).flatMap { source ->
            val table = source.table(sparql)
            table.rows.map { row -> table.columns.zip(row).toMap() }
        }

    fun close() {
        definitions?.close()
        data.close()
    }
}
