package archi.linked.generate

import org.eclipse.rdf4j.model.Resource
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.RDFS
import org.eclipse.rdf4j.model.vocabulary.XSD
import java.io.File
import kotlin.test.*

class ParameterChecksTest {
    private val factory = SimpleValueFactory.getInstance()
    private val input = ModelInput.read(File("examples/reviews/architecture.trig"), null, null)
    private val inspector = Inspector(MetaAssets.open(null), input)
    private val graph = inspector.definitions.graph
    private val base = "https://example.org/retail/"
    private val scope = ReviewScopes(input, graph).select(File("examples/reviews/scopes.json"),
        base + "returns", base + "r1", false, true)
    private val add = "ArchitectureDefinitionDocument"
    private val impact = "https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment"
    private val question = iri("https://meta.linked.archi/archimate4/questions#elements-by-domain")
    private fun sh(name: String) = iri("http://www.w3.org/ns/shacl#$name")
    private val focus = graph.filter(iri(impact), arch("templateParameter"), null).objects()
        .filterIsInstance<Resource>().single { graph.contains(it, sh("path"), arch("focus")) }

    private fun check(template: String = add, value: String? = null, section: Int? = null): Inspection =
        inspector.inspect(scope, template, value?.let { mapOf("focus" to base + it) }.orEmpty(), "json", section)
            .templates.single()

    @Test fun `missing paths duplicate variables and conflicting declarations cannot disappear during lookup`() {
        val parameter = factory.createBNode()
        graph.add(iri(impact), arch("templateParameter"), parameter)
        fun blocked() {
            val result = check(impact, "payment")
            assertEquals("blocked", result.readiness)
            assertTrue(result.gaps.any { it.code == "invalid-parameter" })
        }
        blocked()
        graph.add(parameter, sh("path"), iri("https://example.org/other#focus"))
        blocked()
        graph.remove(iri(impact), arch("templateParameter"), parameter)
        graph.add(focus, sh("optional"), factory.createLiteral(true))
        blocked()
        graph.remove(focus, sh("optional"), factory.createLiteral(true))
        graph.add(focus, sh("nodeKind"), sh("Literal"))
        blocked()
        graph.remove(focus, sh("nodeKind"), sh("Literal"))
        graph.add(focus, sh("pattern"), factory.createLiteral("unhandled"))
        blocked()
        graph.remove(focus, sh("pattern"), null)
        assertFalse(check(impact, "payment").gaps.any { it.code == "invalid-parameter" })
    }

    @Test fun `cardinality and boolean constraints apply to a question before execution`() {
        val optional = factory.createBNode()
        graph.add(question, sh("parameter"), optional)
        graph.add(optional, sh("path"), arch("focus"))
        graph.add(optional, sh("optional"), factory.createLiteral("1", XSD.BOOLEAN))
        assertEquals("ready", check(section = 5).readiness)
        graph.add(optional, sh("minCount"), factory.createLiteral("1", XSD.INTEGER))
        val missing = check(section = 5).diagnostics.single()
        assertEquals("missing-binding", missing.gap.code)
        assertEquals(question.stringValue(), missing.question)
        assertEquals(5, missing.gap.section)
        graph.add(optional, sh("maxCount"), factory.createLiteral("0", XSD.INTEGER))
        assertEquals("invalid-parameter", check(section = 5).gaps.single().code)
        graph.remove(optional, sh("minCount"), null)
        assertEquals("ready", check(section = 5).readiness)
        graph.add(optional, sh("minCount"), factory.createLiteral("two"))
        assertEquals("invalid-parameter", check(section = 5).gaps.single().code)
        graph.remove(optional, sh("minCount"), null)
        graph.add(optional, sh("optional"), factory.createLiteral("true"))
        assertEquals("invalid-parameter", check(section = 5).gaps.single().code)
    }

    @Test fun `class checks use only approved instance types and trusted transitive class axioms`() {
        val service = iri("https://meta.linked.archi/archimate4/onto#Service")
        val parent = iri(base + "parent")
        val required = iri(base + "required")
        graph.add(focus, sh("class"), required)
        input.graph.add(service, RDFS.SUBCLASSOF, required)
        input.graph.add(iri(base + "payment"), RDF.TYPE, required)
        fun typeErrors() = check(impact, "payment").gaps.count { it.code == "parameter-type" }
        assertEquals(1, typeErrors())
        graph.add(service, RDFS.SUBCLASSOF, parent)
        graph.add(parent, RDFS.SUBCLASSOF, service)
        assertEquals(1, typeErrors())
        graph.add(parent, RDFS.SUBCLASSOF, required)
        assertEquals(0, typeErrors())
        graph.remove(focus, sh("nodeKind"), null)
        graph.add(focus, sh("nodeKind"), sh("BlankNodeOrIRI"))
        assertEquals(0, typeErrors())
        graph.add(focus, sh("datatype"), XSD.STRING)
        assertEquals(1, typeErrors())
        assertEquals(check(impact, "shop").diagnostics, check(impact, "unknown").diagnostics)
        assertFalse(check(impact, "shop").gaps.any { it.code == "parameter-type" })
    }

    @Test fun `a conflicting named SELECT identifies every occurrence without running a question`() {
        val repeated = iri("https://meta.linked.archi/archimate4/questions#viewpoint-scope")
        graph.add(repeated, sh("select"), factory.createLiteral("SELECT ?x WHERE { ?x ?p ?o }"))
        val inspected = check()
        val invalid = inspected.diagnostics.filter { it.gap.code == "invalid-select" }
        assertEquals(listOf(1, 2, 3, 4, 6), invalid.map { it.gap.section })
        assertEquals(5, invalid.map { it.occurrenceId }.distinct().size)
        for (detail in invalid) {
            val step = inspected.sections.single { it.order == detail.gap.section }
            assertEquals(step.sectionId, detail.sectionId)
            assertEquals(step.occurrences.first(), detail.occurrenceId)
            assertEquals(repeated.stringValue(), detail.question)
        }
        val refusal = assertFailsWith<GenerationFailure> {
            DocumentEngine(inspector).execute(scope, add, emptyMap(), "json", null, true, null)
        }
        assertEquals(inspected.diagnostics, refusal.diagnostics)
        assertEquals("ready", check(section = 5).readiness)
    }

    @Test fun `a query past the row limit reports its occurrence and blocks the draft`() {
        graph.remove(question, sh("select"), null)
        graph.add(question, sh("select"),
            factory.createLiteral("SELECT ?a WHERE { ?a ?b ?c . ?d ?e ?f . ?g ?h ?i . ?j ?k ?l } LIMIT 10001"))
        val inspected = check(section = 5)
        assertEquals("ready", inspected.readiness)
        val problem = assertFailsWith<GenerationFailure> {
            DocumentEngine(inspector).execute(scope, add, emptyMap(), "json", 5, true, null)
        }.diagnostics.single()
        assertEquals("query-failed", problem.gap.code)
        assertFalse(problem.gap.draftEligible)
        assertEquals(question.stringValue(), problem.question)
        assertEquals(inspected.sections.single().occurrences.first(), problem.occurrenceId)
        assertContains(problem.gap.message, "10,000")
        assertFalse("?a" in problem.gap.message)
    }

    @Test fun `inspection rejects malformed external and conflicting dataset requests`() {
        fun replace(text: String): Inspection {
            graph.remove(question, sh("select"), null)
            graph.add(question, sh("select"), factory.createLiteral(text))
            return check(section = 5)
        }
        val malformed = replace("SELECT ?x WHERE { ?x")
        assertEquals("blocked", malformed.readiness)
        assertEquals("invalid-select", malformed.gaps.single().code)
        val external = replace("SELECT ?x FROM <https://example.org/other> WHERE { ?x ?p ?o }")
        assertEquals("unsupported", external.readiness)
        assertEquals("query-policy", external.gaps.single().code)
        graph.add(question, arch("requiresDataset"), arch("ModelDataset"))
        val conflict = replace("SELECT ?x WHERE { ?x ?p ?o }")
        assertEquals("dataset-policy", conflict.gaps.single().code)
        assertEquals(question.stringValue(), conflict.diagnostics.single().question)
    }
}
