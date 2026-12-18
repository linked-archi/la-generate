package archi.linked.generate

import archi.linked.generate.Fixtures.Language
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AssemblyTest {

    private val am4 = Language.ARCHIMATE4

    private fun answers(run: Fixtures.Run) = run.assembly.context.answers.values.flatMap { it.questions }
    private fun answer(run: Fixtures.Run, local: String) = answers(run).single { it.question.iri.endsWith("#$local") }

    // ── Reading the data ──────────────────────────────────────────

    @Test
    fun `TriG and N-Quads are read as one graph, each triple once`() {
        val trig = Fixtures.turtle("""
            ex:g1 { ex:a skos:prefLabel "A"@en . ex:r rdf:reifies <<( ex:a ex:p ex:b )>> . }
            ex:g2 { ex:a skos:prefLabel "A"@en . }
        """, ".trig")
        val nq = File.createTempFile("la-generate-", ".nq").apply {
            deleteOnExit()
            writeText("<https://example.org/test/a> <http://www.w3.org/2004/02/skos/core#prefLabel> \"A\"@en <https://example.org/test/g3> .\n")
        }
        val source = GraphSource.fromFiles(listOf(trig, nq))
        try {
            val rows = source.table("SELECT ?l WHERE { <https://example.org/test/a> <http://www.w3.org/2004/02/skos/core#prefLabel> ?l }").rows
            assertEquals(1, rows.size)
            assertTrue(source.ask("ASK { ?r <http://www.w3.org/1999/02/22-rdf-syntax-ns#reifies> ?t }"))
            assertTrue(!source.ask("ASK { GRAPH ?g { ?s ?p ?o } }"), "no named graphs remain")
        } finally {
            source.close()
        }
    }

    @Test
    fun `a data file that is not there is an error, not an empty graph`() {
        assertFailsWith<IllegalArgumentException> { GraphSource.fromFiles(listOf(File("no-such-file.ttl"))) }
    }

    // ── Not asked, and refused ────────────────────────────────────

    @Test
    fun `a question whose metamodel is not loaded is not asked, and says what to load`() {
        val run = Fixtures.generate(am4.templates, "ArchitectureDefinitionDocument", listOf(am4.example) + am4.documents(ontology = false))
        val scope = run.assembly.context.answers.getValue("businessDomain").questions.first()
        assertEquals(AnswerStatus.NOT_ASKED, scope.status)
        assertTrue("load https://meta.linked.archi/archimate4/onto/ontology.ttl" in scope.reason!!, scope.reason)
        assertTrue("*Not asked:* the data does not include the ontology https://meta.linked.archi/archimate4/onto#" in run.text)
    }

    @Test
    fun `a question not in the loaded question sets is not asked, and says which set to load`() {
        val run = Fixtures.generate(am4.templates, "ArchitectureDefinitionDocument", listOf(am4.example) + am4.documents(questions = false))
        val scope = run.assembly.context.answers.getValue("businessDomain").questions.first()
        assertEquals(AnswerStatus.NOT_ASKED, scope.status)
        assertTrue("load https://meta.linked.archi/archimate4/questions/ontology.ttl" in scope.reason!!, scope.reason)
        // The core questions are still asked.
        assertEquals(AnswerStatus.ANSWERED, answer(run, "orphans").status)
    }

    @Test
    fun `a question whose required parameter the deliverable does not give is not asked`() {
        val run = Fixtures.generate(
            am4.templates, "ChangeImpactAssessment", listOf(am4.example) + am4.documents(),
            mapOf("focus" to am4.exampleNamespace + "crm")
        )
        val difference = answer(run, "plateau-difference")
        assertEquals(AnswerStatus.NOT_ASKED, difference.status)
        val reason = requireNotNull(difference.reason)
        assertTrue(reason.startsWith("it needs ?from (") && "?to (" in reason, reason)
        assertEquals(AnswerStatus.ANSWERED, answer(run, "neighbours").status)
    }

    @Test
    fun `a required template parameter is refused when missing or not in the data`() {
        val data = listOf(am4.example) + am4.documents()
        assertFailsWith<IllegalArgumentException> { Fixtures.generate(am4.templates, "ChangeImpactAssessment", data) }
            .also { assertTrue("--param focus=<IRI>" in it.message!!) }
        assertFailsWith<IllegalArgumentException> {
            Fixtures.generate(am4.templates, "ChangeImpactAssessment", data, mapOf("focus" to am4.exampleNamespace + "nothing"))
        }.also { assertTrue("is not in the data" in it.message!!) }
        assertFailsWith<IllegalArgumentException> {
            Fixtures.generate(am4.templates, "ChangeImpactAssessment", data, mapOf("focus" to "crm"))
        }.also { assertTrue("absolute IRI" in it.message!!) }
    }

    @Test
    fun `the model is the data's only one, and must be named when there are several`() {
        val run = Fixtures.generate(am4.templates, "ArchitecturePrinciplesDocument", listOf(am4.example) + am4.documents())
        assertEquals(am4.exampleNamespace + "model", (run.assembly.context.meta["model"] as Map<*, *>)["iri"])

        val second = Fixtures.turtle("ex:other a arch:Model ; skos:prefLabel \"Other\"@en .")
        assertFailsWith<IllegalArgumentException> {
            Fixtures.generate(am4.templates, "ArchitecturePrinciplesDocument", listOf(am4.example, second) + am4.documents())
        }.also { assertTrue("pick one with --param model=<IRI>" in it.message!!) }
    }

    @Test
    fun `a model that states no member with arch_inModel is not asked about, rather than found clean`() {
        val model = Fixtures.turtle("""
            @prefix dcterms: <http://purl.org/dc/terms/> .
            ex:m a arch:Model ; skos:prefLabel "Older"@en .
            ex:p a am4:Process ; dcterms:isPartOf ex:m ; skos:prefLabel "Handle"@en .
        """)
        val run = Fixtures.generate(am4.templates, "ArchitectureDefinitionDocument", listOf(model) + am4.documents())
        val orphans = answer(run, "orphans")
        assertEquals(AnswerStatus.NOT_ASKED, orphans.status)
        assertTrue("nothing in the data is arch:inModel Older" in orphans.reason!!, orphans.reason)
        // A question that does not read the model is still asked.
        assertEquals(AnswerStatus.NONE_FOUND, answer(run, "relationship-integrity").status)
    }

    // ── Answers ───────────────────────────────────────────────────

    @Test
    fun `a finding with no answers reads none found, for its concern`() {
        val model = Fixtures.turtle("""
            ex:m a arch:Model ; skos:prefLabel "Small"@en .
            ex:v a arch:Diagram ; arch:inModel ex:m ; skos:prefLabel "Processes"@en ;
                arch:viewConformsToViewpoint am4vp:ProcessCooperationViewpoint .
            ex:p a am4:Process ; arch:inModel ex:m ; skos:prefLabel "Handle"@en ; arch:inView ex:v .
            ex:s a am4:Service ; arch:inModel ex:m ; skos:prefLabel "Serve"@en ; arch:inView ex:v .
            ex:r a am4:Realization ; arch:inModel ex:m ; arch:source ex:p ; arch:target ex:s ;
                rdf:reifies <<( ex:p am4:realizes ex:s )>> .
            ex:p am4:realizes ex:s .
        """)
        val template = Fixtures.turtle("""
            ex:T a arch:DeliverableTemplate ; skos:prefLabel "Test"@en ; arch:templateHasSection ex:S1 ;
                arch:templateParameter [ a sh:Parameter ; sh:path arch:model ; sh:optional false ] .
            ex:S1 a arch:TemplateSection ; arch:sectionOrder 1 ; arch:sectionResultKey "s1" ;
                skos:prefLabel "1. Services"@en ;
                arch:sectionViewpoint am4vp:ProcessCooperationViewpoint ;
                arch:sectionAddressesConcern am4vp:Completeness ;
                arch:sectionAsks ( am4q:unrealised-services archq:orphans am4q:viewpoint-scope ) .
        """)
        val run = Fixtures.generate(template, "T", listOf(model) + am4.documents())
        val section = run.assembly.context.answers.getValue("s1")

        assertEquals(listOf("unrealised-services", "orphans", "viewpoint-scope"), section.questions.map { Questions.localName(it.question.iri) })
        assertEquals(AnswerStatus.NONE_FOUND, section.questions[0].status)
        assertEquals(AnswerStatus.NONE_FOUND, section.questions[1].status)
        // Not a finding: no answers is no more than that. ArchiMate 4.0 admits a process or a service
        // to a viewpoint only through a domain-specific element related to it, and there is none.
        assertEquals(AnswerStatus.EMPTY, section.questions[2].status)
        assertTrue("**None found** — Completeness." in run.text, run.text)
        assertTrue("*None in this model.*" in run.text, run.text)
        // The section's views, with the elements each shows.
        assertEquals(listOf("Processes"), section.views.map { it.view.label })
        assertEquals(listOf("Handle", "Serve"), section.views.single().elements.map { it.label })
        assertTrue("- Processes — 2 elements: Handle, Serve" in run.text, run.text)
    }

    @Test
    fun `a section that asks nothing presents its viewpoint, concerns and views`() {
        val model = Fixtures.turtle("""
            ex:m a arch:Model ; skos:prefLabel "Small"@en .
            ex:v a arch:Diagram ; arch:inModel ex:m ; skos:prefLabel "Processes"@en ;
                arch:viewConformsToViewpoint am4vp:ProcessCooperationViewpoint .
            ex:p a am4:Process ; arch:inModel ex:m ; skos:prefLabel "Handle"@en ; arch:inView ex:v .
        """)
        val template = Fixtures.turtle("""
            ex:T a arch:DeliverableTemplate ; skos:prefLabel "Test"@en ; arch:templateHasSection ex:S1, ex:S2 ;
                arch:templateParameter [ a sh:Parameter ; sh:path arch:model ; sh:optional false ] .
            ex:S1 a arch:TemplateSection ; arch:sectionOrder 1 ; arch:sectionResultKey "s1" ;
                skos:prefLabel "1. Asks"@en ; arch:sectionAsks ( archq:orphans ) .
            ex:S2 a arch:TemplateSection ; arch:sectionOrder 2 ; arch:sectionResultKey "s2" ;
                skos:prefLabel "2. Presents"@en ;
                arch:sectionViewpoint am4vp:ProcessCooperationViewpoint ;
                arch:sectionAddressesConcern am4vp:ProcessDependencies .
        """)
        val run = Fixtures.generate(template, "T", listOf(model) + am4.documents())
        val section = run.assembly.context.answers.getValue("s2")
        assertTrue(section.questions.isEmpty())
        assertEquals(listOf("Processes"), section.views.map { it.view.label })
        val text = run.text.substringAfter("## 2. Presents")
        assertTrue("*Viewpoint:* Process Cooperation Viewpoint · *Concerns:* " in text, text)
        assertTrue("- Processes — 1 element: Handle" in text, text)
        assertTrue("No elements found" !in text, text)
    }

    @Test
    fun `a label column folds into its IRI's, and an unlabelled IRI shows its name`() {
        val vf = SimpleValueFactory.getInstance()
        val data = Fixtures.turtle("""ex:t skos:prefLabel "Thing type"@en . ex:b skos:prefLabel "Bee"@fr .""")
        val sources = Sources(GraphSource.fromFiles(listOf(data)))
        try {
            val labels = Labels(sources, mapOf("ex" to "https://example.org/test/"))
            val (columns, rows) = ContextAssembler.display(
                listOf("element", "label", "type", "other", "otherLabel", "count"),
                listOf(listOf(
                    vf.createIRI("https://example.org/test/a"), vf.createLiteral("Aye", "en"),
                    vf.createIRI("https://example.org/test/t"), vf.createIRI("https://example.org/test/b"), null,
                    vf.createLiteral(3)
                )),
                labels
            )
            assertEquals(listOf("Element", "Type", "Other", "Count"), columns)
            assertEquals(listOf("Aye", "Thing type", "Bee", "3"), rows.single())
            assertEquals("ex:a", labels.label("https://example.org/test/a"))
        } finally {
            sources.close()
        }
    }

    // ── Section queries ───────────────────────────────────────────

    @Test
    fun `a section query runs as before, with typed parameter bindings`() {
        val model = Fixtures.turtle("""
            ex:p1 a arch:Element ; skos:prefLabel "One"@en ; ex:in ex:project .
            ex:p2 a arch:Element ; skos:prefLabel "Two"@en ; ex:in ex:elsewhere .
        """)
        val template = Fixtures.turtle("""
            ex:T a arch:DeliverableTemplate ; skos:prefLabel "Old"@en ; arch:templateHasSection ex:S1 .
            ex:S1 a arch:TemplateSection ; arch:sectionOrder 1 ; arch:sectionResultKey "elements" ;
                skos:prefLabel "Elements"@en ;
                arch:sectionQuery '''
                    PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
                    SELECT ?label WHERE { ?e <https://example.org/test/in> ${'$'}project ; skos:prefLabel ?label }
                ''' .
        """)
        val run = Fixtures.generate(template, "T", listOf(model), mapOf("project" to "https://example.org/test/project"))
        assertEquals(listOf(mapOf("label" to "One")), run.assembly.context.data["elements"])
        assertTrue(run.assembly.context.answers.isEmpty())
        assertTrue("| label |\n| --- |\n| One |" in run.text, run.text)
    }

    @Test
    fun `parameters are single valued and bound outside string literals and comments only`() {
        assertFails { ContextAssembler.parseParams("""{"x":"1","x":"2"}""") }
        assertFails { ContextAssembler.parseParams("""{"x":"1"}""", listOf("x=2")) }
        assertFails { ContextAssembler.parseParams("invalid") }
        assertEquals("a=b", ContextAssembler.parseParams(null, listOf("x=a=b"))["x"])
        val query = """SELECT (${'$'}tag AS ?bound) ("${'$'}tag" AS ?literal) WHERE {} # ${'$'}unused"""
        val section = TemplateSection("urn:one", 1, "First", null, "values", query, null, null)
        val template = DeliverableTemplate("urn:test", "Inputs", null, null, emptyList(), listOf(section))
        val tag = "a \"quoted\" value"
        Sources(GraphSource.fromFiles(emptyList())).use { sources ->
            val result = ContextAssembler.assemble(template, sources, null, mapOf("tag" to tag), null)
            assertEquals(emptyList(), result.failures)
            assertEquals(mapOf("bound" to tag, "literal" to "\$tag"), result.context.data.getValue("values").single())
            assertTrue(ContextAssembler.assemble(template, sources, null, emptyMap(), null).failures.isNotEmpty())
        }
    }
}
