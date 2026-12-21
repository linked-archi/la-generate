package archi.linked.generate

import org.eclipse.rdf4j.model.impl.LinkedHashModel
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.Rio
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.*
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class ReviewDatasetTest {
    @TempDir lateinit var dir: File
    private val source = File("examples/reviews/architecture.trig")
    private val index = File("examples/reviews/scopes.json")
    private val base = "https://example.org/retail/"
    private val am = "https://meta.linked.archi/archimate4/onto#"
    private val vis = "https://meta.linked.archi/core-vis#"
    private val model = ModelInput.read(source, null, null)
    private val definitions = Inspector(MetaAssets.open(null), model).definitions
    private val assets = definitions.graph
    private val count = "SELECT (COUNT(DISTINCT ?t) AS ?total) WHERE { <${base}payment> <${am}serves> ?t }"
    private val named = base + "target-count"
    private val negative = base + "external-dependency"
    private val query = TemplateSection(base + "s1", 1, "Targets", null, "inline", count, null, null)
    private val questions = TemplateSection(base + "s2", 2, "Questions", null, "counts", "", null, null,
        listOf(named, negative))
    private val template = DeliverableTemplate(base + "t", "Targets", null, null, emptyList(), listOf(query, questions))

    private fun select(input: ModelInput, cycle: String) = if (cycle == "all") Selection(true) else
        ReviewScopes(input, assets).select(index, base + if (cycle == "r1") "returns" else "checkout",
            base + cycle, false, true)

    private fun changed(extra: String): ModelInput = ModelInput.read(dir.resolve("other.trig").apply {
        writeText(source.readText() + "\n" + extra)
    }, base + "model", null)

    @Test fun `named question and inline aggregate see 1 0 1 or 2 targets without a model binding`() {
        val testGraph = LinkedHashModel(assets)
        testGraph.addAll(Rio.parse("""
            @prefix arch: <${Questions.ARCH}> .
            @prefix sh: <http://www.w3.org/ns/shacl#> .
            <$named> a arch:ModelQuestion ; sh:select "$count" ;
                arch:requiresDataset arch:ModelAndMetamodelDataset .
            <$negative> a arch:ModelQuestion ; arch:resultIsFinding true ;
                sh:select "SELECT ?target WHERE { <${base}payment> <${am}serves> ?target . FILTER(?target = <${base}refunds>) }" .
        """.byteInputStream(), base, RDFFormat.TURTLE))
        // Same question identity with hostile text in the instance graph is never a definition.
        val input = changed("""<$named> a arch:ModelQuestion ; <http://www.w3.org/ns/shacl#select> "SELECT (99 AS ?total) WHERE {}" .""")
        for ((key, expected) in mapOf("c1" to "1", "c2" to "0", "r1" to "1", "all" to "2")) {
            val selection = select(input, key)
            val policy = ExecutionPolicy(!selection.wholeModel, setOf(named), setOf(count.toByteArray().sha256()))
            Sources.local(input.dataset(selection, testGraph), definitions.copy(graph = testGraph), policy).use { sources ->
                val assembly = ContextAssembler.assemble(template, sources, null, emptyMap(), null)
                assertEquals(emptyList(), assembly.failures)
                val context = assembly.context
                assertEquals(expected, context.data.getValue("inline").single()["total"], key)
                val (answer, dependency) = context.answers.getValue("counts").questions
                assertEquals(expected, answer.rows.single().single(), key)
                assertEquals(answer.terms, context.queryTerms.getValue("inline"))
                assertEquals("http://www.w3.org/2001/XMLSchema#integer", answer.terms.single().single()!!["datatype"])
                assertEquals(if (key == "all") AnswerStatus.ANSWERED else AnswerStatus.NOT_ASKED, dependency.status)
                if (key != "all") assertContains(dependency.reason!!, "whole-model")
                assertFalse(sources.data.ask("ASK { <$named> <http://www.w3.org/ns/shacl#select> ?q }") && key != "all")
            }
        }
    }

    @Test fun `an edge requires its own approved qualification and never leaks through paths or other attributes`() {
        val input = changed("""
            ex:payment arch:inView ex:c2-context .
            ex:shop ex:note [ ex:about ex:refunds ] ; ex:link <<(ex:payment am4:serves ex:refunds)>> ;
                <http://schema.org/image> "FOREIGN" ; a ex:FOREIGN .
            ex:refunds skos:prefLabel "FOREIGN" .
            ex:c2-view <http://schema.org/image> "FOREIGN" .
            ex:shop am4:serves ex:refunds . ex:refunds am4:serves ex:receipts .
        """)
        val c2 = input.dataset(select(input, "c2"), assets)
        assertTrue(c2.contains(iri(base + "payment"), RDF.TYPE, iri(am + "Service")))
        assertTrue(c2.contains(iri(base + "shop"), RDF.TYPE, iri(am + "ApplicationComponent")))
        assertFalse(c2.contains(null, iri(am + "serves"), null))
        assertFalse(c2.contains(null, iri(am + "qualifiedServing"), null))
        assertFalse(c2.contains(null, arch("source"), null))
        assertFalse(c2.contains(null, iri(RDF.NAMESPACE + "reifies"), null))
        for (marker in listOf("FOREIGN", "refunds", "c2-context", "c1-view", "r1-view", "_:", "checkout")) {
            assertFalse(marker in c2.toString(), marker)
        }
        Sources.local(c2, definitions, ExecutionPolicy(true)).use { sources ->
            assertFalse(sources.data.ask("ASK { <${base}shop> <${am}serves>+ <${base}receipts> }"))
            assertFailsWith<UnsupportedDeliverable> {
                ContextAssembler.assemble(template, sources, null, emptyMap(), null)
            }
        }
        val c1 = input.dataset(select(input, "c1"), assets)
        assertTrue(c1.contains(iri(base + "payment"), iri(am + "qualifiedServing"), iri(base + "to-shop")))
        assertEquals(1, c1.filter(null, iri(RDF.NAMESPACE + "reifies"), null).size)
        assertEquals(1, c1.filter(null, arch("target"), null).size)
    }

    @Test fun `duplicate edges derived assertions conflicting propositions and nested evidence fail closed`() {
        for (extra in listOf(
            """ex:payment am4:qualifiedServing ex:dup . ex:dup a am4:Serving ; arch:source ex:payment ;
                arch:target ex:shop ; arch:inModel ex:model ; arch:inView ex:c1-change .""",
            "ex:to-shop <https://meta.linked.archi/archimate4/derivation#derivationCertainty> " +
                "<https://meta.linked.archi/archimate4/derivation#Valid> .",
            "ex:to-shop rdf:reifies <<(ex:payment am4:serves ex:refunds)>> .",
            "ex:node <${vis}view> ex:c1-view ; <${vis}referencesView> ex:r1-view .",
            "ex:node <${vis}view> ex:c1-view . ex:other <${vis}inNode> ex:node ; <${vis}archElement> ex:refunds ."
        )) {
            assertFailsWith<IllegalArgumentException>(extra) { select(changed(extra), "c1") }
        }
        val multiple = changed("ex:another a arch:Model .").graph
        assertFailsWith<IllegalArgumentException> { model.copy(graph = multiple).dataset(Selection(true), assets) }
        assertFailsWith<IllegalArgumentException> { model.dataset(Selection(false), assets) }
    }

    @Test fun `a derived relationship is refused with its own reason`() {
        val refusal = assertFailsWith<GenerationFailure> {
            select(changed("ex:to-shop <https://meta.linked.archi/archimate4/derivation#derivationCertainty> " +
                "<https://meta.linked.archi/archimate4/derivation#Valid> ."), "c1")
        }
        val gap = refusal.diagnostics.single().gap
        assertEquals("derived-relationship", gap.code)
        assertContains(gap.message, base + "to-shop is derived")
        assertEquals(gap.message, refusal.summary)
    }

    @Test fun `a stated relationship with its edit and sources recorded is selected like any other`() {
        val recorded = select(changed("""ex:to-shop <http://www.w3.org/ns/prov#wasGeneratedBy> ex:edit ;
                <http://www.w3.org/ns/prov#wasDerivedFrom> ex:adr-57, ex:recording ."""), "c1")
        assertEquals(select(model, "c1").selected!!.change, recorded.selected!!.change)
        assertContains(recorded.selected!!.change, base + "to-shop")
    }

    @Test fun `model-driven inline results never reuse parser-generated blank node labels`() {
        val section = query.copy(query = "SELECT ?value WHERE { <${base}model> <${base}note> ?value }")
        val input = changed("ex:model ex:note [ ex:about ex:shop ] .")
        val source = input.graph.filter(input.id, iri(base + "note"), null).objects().single().stringValue()
        Sources.local(input.dataset(Selection(true), assets), definitions, ExecutionPolicy(false)).use { sources ->
            val assembly = ContextAssembler.assemble(template.copy(sections = listOf(section)), sources, null, emptyMap(), null)
            assertEquals(emptyList(), assembly.failures)
            val typed = assembly.context.queryTerms.getValue("inline").single().single()
            assertEquals(mapOf("type" to "bnode", "value" to "1"), typed)
            assertNotEquals(source, typed!!["value"])
            assertEquals("_:1", assembly.context.data.getValue("inline").single()["value"])
        }
    }

    @Test fun `only named questions see trusted reference labels and abstract class flags`() {
        val graph = model.dataset(select(model, "c1"), assets)
        val label = "http://www.w3.org/2004/02/skos/core#prefLabel"
        Sources.local(graph, definitions, ExecutionPolicy(true)).use { sources ->
            val data = sources.data
            assertEquals(graph.size, data.table("SELECT * WHERE { ?s ?p ?o }").rows.size)
            assertFalse(data.ask("ASK { <${am}Service> <$label> ?label }"))
            assertFalse(data.ask("ASK { GRAPH ?g { ?s ?p ?o } }"))
            val predicates = data.questionTable("SELECT DISTINCT ?p WHERE { GRAPH ?g { ?s ?p ?o } }")
            assertEquals(setOf(label, arch("isAbstractClass").stringValue()),
                predicates.rows.map { it.single()!!.stringValue() }.toSet())
            val labels = data.questionTable("SELECT ?label WHERE { GRAPH ?g { <${am}Service> <$label> ?label } }")
            assertTrue(labels.rows.isNotEmpty())
            val foreign = data.questionTable("SELECT * WHERE { GRAPH ?g { <${base}refunds> ?p ?o } }")
            assertTrue(foreign.rows.isEmpty())
        }
    }

    @Test fun `the result budget counts UTF-8 bytes and includes the last row`() {
        val source = GraphSource.fromModel(LinkedHashModel(), bounded = true)
        try {
            val factory = SimpleValueFactory.getInstance()
            // Including the literal quotes this value occupies exactly 16 KiB.
            val block = factory.createLiteral("é".repeat(8191))
            assertEquals(16_384, block.toString().toByteArray().size)
            val series = (1..1023).joinToString(" ")
            val query = """
                SELECT ?v WHERE {
                    { VALUES ?n { $series } BIND(?block AS ?v) }
                    UNION { BIND(?last AS ?v) }
                }
            """.trimIndent()
            fun select(bytes: Int) = source.table(query, mapOf("block" to block,
                "last" to factory.createLiteral("x".repeat(bytes - 2))))
            assertEquals(1024, select(16_383).rows.size)
            assertEquals(1024, select(16_384).rows.size)
            val error = assertFailsWith<IllegalArgumentException> { select(16_385) }
            assertContains(error.message!!, "16 MiB")
        } finally {
            source.close()
        }
    }

    @Test fun `a query at its deadline cannot report a successful empty result`() {
        val time = TestTimeSource()
        val budget = LocalQueryBudget(time)
        time += 30.seconds - 1.nanoseconds
        budget.ensureActive()
        time += 1.nanoseconds
        assertFailsWith<IllegalArgumentException> { budget.ensureActive() }
        time += 1.nanoseconds
        assertFailsWith<IllegalArgumentException> { budget.consume(emptyList()) }
    }

    @Test fun `each SELECT can fit individually while the shared result budget is exhausted`() {
        val query = "SELECT ?value WHERE { VALUES ?value { 1 2 3 4 5 } }"
        val graph = model.dataset(select(model, "c1"), assets)
        val budget = RunBudget(rowLimit = 100)
        Sources.local(graph, definitions, ExecutionPolicy(true), budget).use { sources ->
            repeat(5) {
                assertEquals(5, sources.data.table(query).rows.size)
                assertEquals(5, sources.lookup(query).size)
                // Names come from one pool for each term: the definitions for theirs, the model for its own.
                assertEquals(5, sources.describe(listOf("https://example.org/retail/payment")) { query }.size)
                assertEquals(5, sources.data.questionTable(query).rows.size)
            }
            val failure = assertFailsWith<GenerationFailure> { sources.data.table(query) }
            assertEquals("run-limit", failure.diagnostics.single().gap.code)
            assertContains(failure.summary, "100 rows")
        }
        Sources.local(graph, definitions, ExecutionPolicy(true)).use { sources ->
            assertEquals(5, sources.lookup(query).size)
        }
    }

    @Test fun `unbound cells consume space and typed terms use their encoded byte count across queries`() {
        val cells = RunBudget(cellLimit = 4)
        repeat(2) { LocalQueryBudget(run = cells).consume(listOf(null, null)) }
        val overCells = assertFailsWith<GenerationFailure> { LocalQueryBudget(run = cells).consume(listOf(null)) }
        assertContains(overCells.summary, "4 cells")
        val value = SimpleValueFactory.getInstance().createLiteral("éµ")
        val size = value.toString().toByteArray().size.toLong()
        val bytes = RunBudget(byteLimit = size * 10)
        repeat(10) { LocalQueryBudget(run = bytes).consume(listOf(value)) }
        val overBytes = assertFailsWith<GenerationFailure> { LocalQueryBudget(run = bytes).consume(listOf(value)) }
        assertContains(overBytes.summary, "${size * 10} bytes")
    }

    @Test fun `preflight cannot absorb an exhausted run budget as a template error`() {
        val inspector = Inspector(MetaAssets.open(null), model)
        val refusal = assertFailsWith<GenerationFailure> {
            inspector.inspect(select(model, "c1"), "ArchitectureDefinitionDocument", emptyMap(), "json", 5,
                RunBudget(rowLimit = 1))
        }
        assertEquals("run-limit", refusal.diagnostics.single().gap.code)
    }

    @Test fun `reject external datasets services named graphs and results over the local limit`() {
        val graph = model.dataset(select(model, "c1"), assets)
        Sources.local(graph, definitions, ExecutionPolicy(true)).use { sources ->
            val query = "SELECT * WHERE { ?a ?b ?c . ?d ?e ?f . ?g ?h ?i } LIMIT "
            for (rows in listOf(9_999, 10_000)) assertEquals(rows, sources.data.table(query + rows).rows.size)
            for (text in listOf("SELECT * FROM <urn:elsewhere> WHERE { ?s ?p ?o }",
                "SELECT * WHERE { FILTER EXISTS { SERVICE <urn:elsewhere> { ?s ?p ?o } } }",
                "SELECT * WHERE { GRAPH ?g { ?s ?p ?o } }",
                query + 10_001)) {
                assertFailsWith<IllegalArgumentException>(text) { sources.data.table(text) }
            }
        }
    }

    @Test
    fun `a review names its approvers, the distribution first, once a module's approval let it ask`() {
        val core = "https://meta.linked.archi/core-questions#views-showing"
        val own = "https://example.org/acme-services/questions#services"
        val policy = ExecutionPolicy(true, listOf(ExecutionPolicy.distribution,
            Approval("acme-services 1.0.0", setOf(own), setOf("a".repeat(64))), Approval("acme-other 2.0", emptySet(), emptySet())))
        assertEquals(listOf("distribution", "acme-services 1.0.0"), policy.named(listOf(own, core), emptyList()))
        assertEquals(listOf("acme-services 1.0.0"), policy.named(emptyList(), listOf("a".repeat(64))))
        assertEquals(emptyList(), policy.named(listOf(core), emptyList()))
        assertEquals(emptyList(), ExecutionPolicy(false, listOf(ExecutionPolicy.distribution,
            Approval("acme-services 1.0.0", setOf(own), emptySet()))).named(listOf(own), emptyList()))
    }
}
