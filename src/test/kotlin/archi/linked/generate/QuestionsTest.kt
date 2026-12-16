package archi.linked.generate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class QuestionsTest {

    private fun question(text: String, parameters: List<String> = listOf("focus"), dataset: String? = null, metamodels: List<String> = emptyList()) =
        Question(
            iri = "https://example.org/q#q", identifier = "test/q", label = "Q?", description = null, answers = null,
            doesNotProve = null, isFinding = false, severity = null, resultKey = null, defaultLimit = 10,
            dataset = dataset, metamodels = metamodels, concerns = emptyList(),
            parameters = parameters.mapIndexed { i, v -> Parameter(v, v, false, null, i) },
            prefixes = mapOf("arch" to "https://meta.linked.archi/core#", "skos" to "http://www.w3.org/2004/02/skos/core#"),
            text = text
        )

    @Test
    fun `VALUES goes at the start of the outermost WHERE group`() {
        val q = question("""
            SELECT ?x WHERE {
              ?x arch:source ?focus .
              { SELECT ?y WHERE { ?y ?p ?o } }
            }
        """)
        val built = Questions.buildQuery(q, mapOf("focus" to "https://example.org/e1"), 11)
        assertTrue(built.startsWith("PREFIX arch: <https://meta.linked.archi/core#>\nPREFIX skos: <http://www.w3.org/2004/02/skos/core#>\n\n"))
        assertTrue("SELECT ?x WHERE {\n  VALUES ?focus { <https://example.org/e1> }\n  ?x arch:source ?focus ." in built, built)
        assertTrue(built.trimEnd().endsWith("LIMIT 11"))
    }

    @Test
    fun `a WHERE or brace in a string, a comment or an IRI is not the group`() {
        val q = question("""
            # WHERE { is mentioned here }
            SELECT ?x (CONCAT("WHERE {", "}") AS ?s) WHERE {
              ?x skos:prefLabel "a { WHERE" ; arch:source <https://example.org/v#{x}> .
            }
        """)
        val built = Questions.buildQuery(q, mapOf("focus" to "https://example.org/e1"), null)
        assertTrue(") AS ?s) WHERE {\n  VALUES ?focus { <https://example.org/e1> }" in built, built)
    }

    @Test
    fun `only a declared parameter is bound, and only to an IRI`() {
        val q = question("SELECT ?x WHERE { ?x ?p ?o }")
        assertFailsWith<IllegalArgumentException> { Questions.buildQuery(q, mapOf("model" to "https://example.org/m"), null) }
        assertFailsWith<IllegalArgumentException> { Questions.buildQuery(q, mapOf("focus" to "not an iri> . ?s ?p <x"), null) }
    }

    @Test
    fun `what a query reads, its prefixed names expanded`() {
        val q = question("""SELECT ?v WHERE { ?v arch:includesConcept ?c . ?c a <https://example.org/T> . FILTER(?x != "arch:unqualifiedForm") }""")
        val terms = Questions.termsRead(q)
        assertTrue("https://meta.linked.archi/core#includesConcept" in terms)
        assertTrue("https://example.org/T" in terms)
        assertTrue("https://meta.linked.archi/core#unqualifiedForm" !in terms, "a name in a string is not read")
    }

    @Test
    fun `a question reading the metamodel is probed for it, as linked-archi-query probes`() {
        val q = question(
            "SELECT ?v WHERE { ?v arch:includesConcept ?c . ?r arch:unqualifiedForm ?p }",
            dataset = "https://meta.linked.archi/core#ModelAndMetamodelDataset",
            metamodels = listOf("https://meta.linked.archi/archimate4/onto#")
        )
        val probes = Questions.metamodelProbes(q)
        assertEquals(3, probes.size)
        assertEquals("https://meta.linked.archi/archimate4/onto/ontology.ttl", probes[0].load)
        assertEquals("https://meta.linked.archi/archimate4/viewpoints/ontology.ttl", probes[1].load)
        assertTrue(Questions.metamodelProbes(q.copy(dataset = "https://meta.linked.archi/core#ModelDataset")).isEmpty())
    }

    @Test
    fun `meta's question sets load with their parameters and prefixes`() {
        val language = Fixtures.Language.ARCHIMATE4
        val sources = Sources(GraphSource.fromFiles(language.documents()))
        try {
            val iri = "https://meta.linked.archi/archimate4/questions#plateau-difference"
            val q = Questions.load(sources, listOf(iri, "https://example.org/missing#q"))
            assertEquals(setOf(iri), q.keys)
            val pd = q.getValue(iri)
            assertEquals(listOf("from", "to"), pd.parameters.map { it.variable }.sorted())
            assertTrue(pd.parameters.none { it.optional })
            assertEquals("https://meta.linked.archi/archimate4/onto#", pd.prefixes["am4"])
            assertEquals(listOf("https://meta.linked.archi/archimate4/onto#"), pd.metamodels)
        } finally {
            sources.close()
        }
    }
}
