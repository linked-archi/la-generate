package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.Value
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.vocabulary.RDF4J
import org.eclipse.rdf4j.model.vocabulary.SKOS
import org.eclipse.rdf4j.query.QueryLanguage
import org.eclipse.rdf4j.query.impl.SimpleDataset
import org.eclipse.rdf4j.query.algebra.Service
import org.eclipse.rdf4j.query.algebra.StatementPattern
import org.eclipse.rdf4j.query.algebra.helpers.AbstractQueryModelVisitor
import org.eclipse.rdf4j.query.parser.QueryParserUtil
import org.eclipse.rdf4j.repository.Repository
import org.eclipse.rdf4j.repository.sail.SailRepository
import org.eclipse.rdf4j.repository.sparql.SPARQLRepository
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.eclipse.rdf4j.sail.memory.MemoryStore
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** A SELECT result: the projected variables in order, and one list of values per row. */
data class Table(val columns: List<String>, val rows: List<List<Value?>>) {
    fun records(): Records = Records(columns, rows.map { row ->
        columns.zip(row.map { value -> if (value is Literal || value is IRI) value.stringValue() else value?.toString() }).toMap()
    })
}
data class Records(val columns: List<String>, val rows: List<Map<String, String?>>)

internal fun checkCancellation() {
    if (Thread.currentThread().isInterrupted) throw CancellationException("Generation cancelled.")
}

internal class QueryLimit(val explanation: String) : IllegalArgumentException(explanation)

/** A generation owns one counter across preflight, model data, combined data,
 * definitions and labels. Count empty bindings as cells, even on a very wide row. */
internal class RunBudget(
    private val rowLimit: Long = 100_000,
    private val cellLimit: Long = 1_000_000,
    private val byteLimit: Long = 64L * 1024 * 1024
) {
    private var rows = 0L
    private var cells = 0L
    private var bytes = 0L

    fun consume(width: Int, size: Long) {
        checkCancellation()
        val reason = when {
            rows >= rowLimit -> "$rowLimit rows"
            width > cellLimit - cells -> "$cellLimit cells"
            size > byteLimit - bytes -> "$byteLimit bytes of RDF values"
            else -> null
        }
        if (reason != null) throw GenerationFailure.single("run-limit",
            "Combined SELECT results exceed $reason. Reduce the selection or request one section.")
        rows++
        cells += width
        bytes += size
    }
}

/** RDF4J also interrupts long evaluations. Check the deadline while reading and before
 * accepting even an empty result, so a stopped iterator cannot imply a clean finding. */
internal class LocalQueryBudget(clock: TimeSource = TimeSource.Monotonic, private val run: RunBudget = RunBudget()) {
    companion object {
        const val TIMEOUT_SECONDS = 30
    }

    private val start = clock.markNow()
    private var rows = 0
    private var bytes = 0L

    fun ensureActive() {
        checkCancellation()
        if (start.elapsedNow() >= TIMEOUT_SECONDS.seconds) throw QueryLimit("Local query exceeded $TIMEOUT_SECONDS seconds.")
    }

    fun consume(row: List<Value?>) {
        ensureActive()
        if (++rows > 10_000) throw QueryLimit("SELECT exceeded the 10,000 row limit.")
        val size = row.sumOf { it?.toString()?.toByteArray()?.size?.toLong() ?: 0L }
        bytes += size
        if (bytes > 16_777_216) throw QueryLimit("SELECT exceeded the 16 MiB result limit.")
        run.consume(row.size, size)
    }
}

/**
 * Abstraction over a SPARQL-queryable graph — either in-memory (local files)
 * or remote (SPARQL endpoint).
 *
 * Input graph names are discarded. The default graph holds each selected statement once.
 * Model-driven questions can additionally consult verified metamodel facts.
 */
class GraphSource private constructor(
    private val repo: Repository,
    private val run: RunBudget? = null,
    private val references: Set<IRI> = emptySet()
) {

    companion object {
        fun fromModel(model: Model, bounded: Boolean = false) =
            fromModel(model, if (bounded) RunBudget() else null)

        internal fun fromModel(model: Model, budget: RunBudget?): GraphSource {
            val repo = SailRepository(MemoryStore())
            repo.init()
            repo.connection.use { it.add(model, null as Resource?) }
            return GraphSource(repo, budget)
        }

        /** ModelDataset questions use optional GRAPH branches for type exclusions and labels.
         * Keep the approved model alone in the default graph. Never load the input's graph names. */
        internal fun localData(model: Model, facts: Model, budget: RunBudget): GraphSource {
            val named = LinkedHashModel()
            val allowed = setOf(arch("isAbstractClass"), SKOS.PREF_LABEL)
            for (statement in facts) {
                val subject = statement.subject as? IRI ?: continue
                if (statement.predicate !in allowed || statement.getObject() !is Literal) continue
                named.add(subject, statement.predicate, statement.getObject(), iri(subject.namespace))
            }
            val repo = SailRepository(MemoryStore())
            repo.init()
            repo.connection.use { connection ->
                connection.add(model, null as Resource?)
                connection.add(named)
            }
            return GraphSource(repo, budget, named.contexts().filterIsInstance<IRI>().toSet())
        }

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
    fun select(sparql: String) = records(sparql).rows

    fun records(sparql: String): Records = table(sparql).records()

    /** Rows as RDF values, in the order the query projects its variables. */
    fun table(sparql: String, parameters: Map<String, Value> = emptyMap()): Table =
        selectTable(sparql, parameters, publishedQuestion = false)

    // Only the pinned named questions can read the reference graphs.
    internal fun questionTable(sparql: String) = selectTable(sparql, emptyMap(), publishedQuestion = true)

    private fun dataset(publishedQuestion: Boolean) = SimpleDataset().apply {
        addDefaultGraph(RDF4J.NIL)
        if (publishedQuestion) references.forEach(::addNamedGraph)
    }

    private fun selectTable(sparql: String, parameters: Map<String, Value>, publishedQuestion: Boolean): Table {
        val budget = run?.let { LocalQueryBudget(run = it).apply { ensureActive() } }
        if (budget != null) checkLocalSelect(sparql, publishedQuestion)
        repo.connection.use { conn ->
            val query = conn.prepareTupleQuery(sparql)
            if (references.isNotEmpty()) query.dataset = dataset(publishedQuestion)
            if (budget != null) query.maxExecutionTime = LocalQueryBudget.TIMEOUT_SECONDS
            parameters.forEach(query::setBinding)
            query.evaluate().use { res ->
                val columns = res.bindingNames.toList()
                val rows = mutableListOf<List<Value?>>()
                while (res.hasNext()) {
                    val bindings = res.next()
                    val row = columns.map { bindings.getValue(it) }
                    budget?.consume(row)
                    rows.add(row)
                }
                budget?.ensureActive()
                return Table(columns, rows)
            }
        }
    }

    fun ask(sparql: String): Boolean = repo.connection.use { conn ->
        val budget = run?.let { LocalQueryBudget(run = it).apply { ensureActive() } }
        val query = conn.prepareBooleanQuery(sparql)
        if (references.isNotEmpty()) query.dataset = dataset(false)
        if (budget != null) query.maxExecutionTime = LocalQueryBudget.TIMEOUT_SECONDS
        query.evaluate().also { budget?.ensureActive() }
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

}

/** Disallow external datasets and federation, including inside subqueries and EXISTS. */
internal fun checkLocalSelect(sparql: String, publishedQuestion: Boolean = false) {
    val parsed = QueryParserUtil.parseTupleQuery(QueryLanguage.SPARQL, sparql, null)
    require(parsed.dataset == null) { "FROM is unavailable for local generation." }
    parsed.tupleExpr.visit(object : AbstractQueryModelVisitor<RuntimeException>() {
        override fun meet(node: Service) = throw IllegalArgumentException("SERVICE is unavailable for local generation.")
        override fun meet(node: StatementPattern) {
            require(publishedQuestion || node.contextVar == null) { "GRAPH is unavailable for inline SELECTs." }
        }
    })
}

/** Explicit-file mode allows definitions in data. Manifest runs trust only the resolved assets. */
class Sources private constructor(
    val data: GraphSource, val definitions: GraphSource?, private val combined: GraphSource?,
    internal val policy: ExecutionPolicy?, private val defined: (String) -> Boolean = { false }
) : AutoCloseable {
    constructor(data: GraphSource, definitions: GraphSource? = null) : this(data, definitions, null, null)

    internal companion object {
        fun local(dataset: Model, definitions: Definitions, policy: ExecutionPolicy, budget: RunBudget = RunBudget()): Sources {
            val union = LinkedHashModel(definitions.facts).apply { addAll(dataset) }
            return Sources(GraphSource.localData(dataset, definitions.facts, budget), GraphSource.fromModel(definitions.graph, budget),
                GraphSource.fromModel(union, budget), policy) { definitions.graph.contains(iri(it), null, null) }
        }
    }

    internal fun forQuestion(question: Question) =
        if (question.dataset == Questions.ARCH + "ModelAndMetamodelDataset") combined ?: data else data

    fun lookup(sparql: String): List<Map<String, Value?>> =
        (if (policy == null) listOfNotNull(definitions, data) else listOf(requireNotNull(definitions))).flatMap { it.rows(sparql) }

    private fun GraphSource.rows(sparql: String) = table(sparql).let { table ->
        table.rows.map { row -> table.columns.zip(row).toMap() }
    }

    /** What a document says about [iris]: their names, their types. [query] receives the IRIs
     * as SPARQL terms. In a manifest run the verified definitions answer for every term they
     * describe and the model for the rest, so a model can name its own resources and can
     * never rename or reclassify a metamodel term. Explicit files are one pool of statements. */
    internal fun describe(iris: Collection<String>, query: (String) -> String): List<Map<String, Value?>> {
        fun ask(source: GraphSource, subset: List<String>) =
            if (subset.isEmpty()) emptyList() else source.rows(query(subset.joinToString(" ") { "<$it>" }))
        if (policy == null) return listOfNotNull(definitions, data).flatMap { ask(it, iris.toList()) }
        val (trusted, own) = iris.partition(defined)
        return ask(requireNotNull(definitions), trusted) + ask(data, own)
    }

    override fun close() {
        combined?.close()
        definitions?.close()
        data.close()
    }
}
