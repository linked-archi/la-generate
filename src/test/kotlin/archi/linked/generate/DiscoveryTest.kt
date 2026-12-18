package archi.linked.generate

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.*

class DiscoveryTest {
    @TempDir lateinit var dir: File
    private val sample = File("examples/reviews/architecture.trig")
    private val index = File("examples/reviews/scopes.json")
    private val base = "https://example.org/retail/"
    private val manifest = "https://meta.linked.archi/archimate4/metamodel#ArchiMate4"
    private val add = "ArchitectureDefinitionDocument"
    private val scopeArgs = arrayOf("--scope-file", index.path)
    private val json = ObjectMapper()

    private fun command(vararg args: String, expected: Int = 0, file: File = sample): String {
        val out = StringWriter()
        val err = StringWriter()
        val code = cli().setOut(PrintWriter(out, true)).setErr(PrintWriter(err, true))
            .execute(*args, "--model", file.path)
        assertEquals(expected, code, err.toString())
        if (code != 0) assertEquals("", out.toString())
        return (if (code == 0) out else err).toString()
    }

    private fun modelWith(extra: String): File = dir.resolve("changed.trig").apply {
        writeText(sample.readText() + "\n" + extra)
    }

    @Test fun `one manifest resolves all four individuals and the three implicit Core templates once`() {
        val list = json.readTree(command("list", "--json"))
        val templates = list["templates"]
        assertEquals(7, templates.size())
        assertEquals(7, templates.map { it["iri"].asText() }.distinct().size)
        val impacts = templates.filter { it["iri"].asText().endsWith("#ChangeImpactAssessment") }
        assertEquals(2, impacts.size)
        val error = command("inspect", "--template", "ChangeImpactAssessment", expected = 1)
        val diagnostic = json.readTree(command("inspect", "--template", "ChangeImpactAssessment",
            "--json", expected = 1))["diagnostics"].single()
        assertEquals("invalid-template", diagnostic["code"].asText())
        for (impact in impacts) {
            assertContains(error, impact["iri"].asText())
            assertContains(diagnostic["message"].asText(), impact["iri"].asText())
            assertTrue(impact["gaps"].any { it["code"].asText() == "missing-parameter" })
        }
        assertContains(command("inspect", "--template", impacts.first()["iri"].asText()), "missing-parameter")
        assertContains(command("inspect", "--template", add, "--format", "pdf"), "[unsupported]")
        val inspect = json.readTree(command("inspect", "--template", add, "--section", "5", "--json"))
        assertFalse(list.has("runId") || inspect.has("runId"))
        val excerpt = inspect["templates"][0]["sections"].single()
        val full = templates.single { it["iri"].asText().endsWith("#$add") }["sections"]
        assertEquals(full.single { it["order"].asInt() == 5 }["sectionId"], excerpt["sectionId"])
        assertEquals("8ba51846a79b37f22d62e537d02e04b2589a5c7fb1f8c9b4278b2e7ec741b50a",
            excerpt.path("sectionId").asText())
    }

    @Test fun `multiple conformances share Core and model data cannot define executable assets`() {
        val file = modelWith("""
            ex:model arch:modelConformsToMetamodel <https://meta.linked.archi/archimate3/metamodel#ArchiMate3.2> .
            ex:other a arch:Model ; arch:modelConformsToMetamodel mm:ArchiMate4 .
            mm:ArchiMate4 arch:hasDeliverableTemplate ex:Foreign .
            ex:Foreign a arch:DeliverableTemplate ; skos:prefLabel "Foreign" .
            <https://meta.linked.archi/archimate4/deliverable-templates#ArchitectureDefinitionDocument>
                arch:templateHasSection ex:Extra .
            ex:Extra arch:sectionQuery "broken" ; arch:sectionOrder 9 .
        """.trimIndent())
        assertContains(command("list", expected = 1, file = file), "model=IRI")
        val list = json.readTree(command("list", "--param", "model=${base}model", "--json", file = file))
        assertEquals(11, list["templates"].size())
        assertFalse("Foreign" in list.toString())
        val document = list["templates"].single { it["iri"].asText().endsWith("/archimate4/deliverable-templates#$add") }
        assertEquals(8, document["sections"].size())
        assertContains(command("list", "--param", "model=${base}missing", expected = 1, file = file), "Unknown model")
    }

    @Test fun `a packaged extension is an input for the models that conform to it and for no other`() {
        val decisions = dir.resolve("decisions.trig").apply {
            writeText(sample.readText() + File("examples/reviews/decisions.trig").readText())
        }
        fun assets(report: JsonNode) = report["assets"].properties().associate { it.key to it.value.asText() }
        val plain = json.readTree(command("list", "--json"))
        val list = json.readTree(command("list", "--json", file = decisions))
        assertEquals(listOf("https://meta.linked.archi/arch-decision/metamodel#ArchitectureDecisions", manifest),
            list["manifests"].map { it.asText() })
        assertEquals(plain["templates"].map { it["iri"] }, list["templates"].map { it["iri"] })
        assertEquals(plain["inventory"], list["inventory"])
        assertTrue(assets(plain).keys.none { it.startsWith("extensions/") })
        assertEquals(assets(plain) + listOf("metamodel", "onto", "tax").associate {
            val path = "extensions/arch-decision/arch-decision-$it.ttl"
            path to File("src/test/resources/meta/$path").readBytes().sha256()
        }, assets(list))
        // No catalogue of a review lists the decision record, so each review selects what it did before.
        for ((project, cycle) in listOf("checkout" to "c1", "checkout" to "c2", "returns" to "r1")) {
            fun scope(file: File) = json.readTree(command("inspect", "--template", add, *scopeArgs,
                "--project", base + project, "--cycle", base + cycle, "--json", file = file))["scope"]
            assertEquals(scope(sample), scope(decisions), cycle)
        }
    }

    @Test fun `no implicit language guess and no fallback when an explicit stage is invalid`() {
        val file = Fixtures.Language.ARCHIMATE4.example
        assertContains(command("list", expected = 1, file = file), "--manifest")
        assertEquals(7, json.readTree(command("list", "--manifest", manifest, "--json", file = file))["templates"].size())
        dir.resolve("inventory.json").writeText("{}")
        assertContains(command("list", "--assets", dir.path, expected = 1), "Inventory mismatch")
        assertContains(command("list", "--manifest", "https://example.org/missing", file = file, expected = 1), "Unknown metamodel")
        assertContains(command("list", "--param", "project=${base}checkout", expected = 1), "--project")
    }

    @Test fun `inspection gives only the selected evidence and six actionable coverage gaps`() {
        for ((project, cycle, counts) in listOf(Triple("checkout","c1",3 to 0),
            Triple("checkout","c2",1 to 1), Triple("returns","r1",2 to 1))) {
            val text = command("inspect", "--template", add, "--format", "html", *scopeArgs,
                "--project", base + project, "--cycle", base + cycle, "--json")
            val report = json.readTree(text)
            val chosen = report["scope"]["selected"]
            assertEquals(counts, chosen["change"].size() to chosen["context"].size())
            val template = report["templates"][0]
            assertEquals("incomplete", template["readiness"].asText())
            assertEquals(6, template["gaps"].size())
            assertTrue(template["gaps"].all { it["code"].asText() == "missing-view" })
            assertEquals(listOf("$base$cycle-view"), template["evidence"].flatMap { it["views"].map { v -> v.asText() } })
            assertFalse((if (project == "checkout") base + "returns" else base + "checkout") in text)
            if (cycle == "c2") assertFalse(base + "payment" in text)
        }
    }

    @Test fun `new views count only after approval and do not change review membership`() {
        val viewpoints = listOf("ApplicationStructure", "ImplementationAndDeployment",
            "ImplementationAndMigration", "Organization", "ProcessCooperation", "Technology")
        val expanded = modelWith(viewpoints.joinToString("\n") { name ->
            """ex:$name a arch:View ; arch:inModel ex:model ; arch:viewConformsToViewpoint vp:${name}Viewpoint .
               ex:shop arch:inView ex:$name ."""
        })
        fun report(scopes: File) = json.readTree(command("inspect", "--template", add, "--scope-file", scopes.path,
            "--project", base + "checkout", "--cycle", base + "c1", "--json", file = expanded))
        val before = report(index)
        assertEquals(6, before["templates"][0]["gaps"].size())
        val approved = dir.resolve("approved.json")
        val updated = json.readTree(index)
        val views = updated["cycles"][0]["views"] as com.fasterxml.jackson.databind.node.ArrayNode
        viewpoints.forEach { views.add(base + it) }
        json.writeValue(approved, updated)
        val after = report(approved)
        val document = after["templates"][0]
        // Every required viewpoint has an approved view. What no review asks is declared, not missing.
        assertEquals("ready", document["readiness"].asText())
        assertTrue(document["unavailableQuestions"].any { it.asText().endsWith("#orphans") })
        assertTrue(document["diagnostics"].all { it["state"].asText() == "excluded" })
        assertEquals(7, document["evidence"].size())
        assertTrue(document["gaps"].isEmpty)
        val first = before["scope"]["selected"]
        val second = after["scope"]["selected"]
        assertEquals(first["membershipHash"], second["membershipHash"])
        assertNotEquals(first["evidenceHash"], second["evidenceHash"])
    }

    @Test fun `a focus can be shared context but cannot expand a review`() {
        val impact = "https://meta.linked.archi/core-deliverable-templates#ChangeImpactAssessment"
        fun gaps(focus: String) = json.readTree(command("inspect", "--template", impact, *scopeArgs,
            "--project", base + "returns", "--cycle", base + "r1", "--param", "focus=$base$focus",
            "--json"))["templates"][0]["gaps"].map { it["code"].asText() }
        assertFalse("invalid-parameter" in gaps("payment"))
        assertFalse("invalid-parameter" in gaps("refunds"))
        assertContains(gaps("shop"), "invalid-parameter")
        assertContains(gaps("unknown"), "invalid-parameter")
    }

    @Test fun `selection must be explicit and consistent`() {
        val model = ModelInput.read(sample, null, null)
        val scopes = ReviewScopes(model, MetaAssets.open(null).resolve(model.manifests).graph)
        for ((project, cycle) in listOf(null to null, "checkout" to null, null to "c1",
            "missing" to "r1", "checkout" to "r1", "returns" to "ghost")) {
            assertFails { scopes.select(index, project?.let { base + it }, cycle?.let { base + it }, false, true) }
        }
        assertFails { scopes.select(null, base + "checkout", base + "c1", false, true) }
        assertFails { scopes.select(index, base + "checkout", base + "c1", true, true) }
        assertTrue(scopes.select(index, null, null, true, true).wholeModel)
        assertEquals(2, scopes.select(index, base + "checkout", null, false, false).choices.size)
        assertContains(command("inspect", "--template", add, *scopeArgs, expected = 1), "--whole-model")
    }

    @Test fun `a missing viewpoint definition blocks inspection even if its model view exists`() {
        val input = ModelInput.read(sample, null, null)
        val inspector = Inspector(MetaAssets.open(null), input)
        val layered = iri("https://meta.linked.archi/archimate4/viewpoints#LayeredViewpoint")
        inspector.definitions.graph.remove(layered, org.eclipse.rdf4j.model.vocabulary.RDF.TYPE, arch("Viewpoint"))
        val report = inspector.inspect(Selection(true), add, emptyMap(), "html", 5).templates.single()
        assertEquals("blocked", report.readiness)
        assertEquals("undefined-viewpoint", report.gaps.single().code)
        assertEquals(3, report.evidence.single().views.size)
    }

    @Test fun `catalogues determine overlap and impact independently of annotations and other views`() {
        val model = ModelInput.read(sample, null, null)
        val defs = MetaAssets.open(null).resolve(model.manifests).graph
        fun inventory(file: File) = ReviewScopes(ModelInput.read(file, null, null), defs)
            .select(index, null, null, false, false)
        val result = inventory(sample)
        assertEquals(3, result.choices.size)
        assertEquals(setOf(base + "shop", base + "payment"), result.overlaps.map { it.resource }.toSet())
        assertTrue(result.overlaps.all { it.action == "consumer-review" })
        assertEquals(result, inventory(modelWith("""
            ex:unrelated a arch:View ; arch:inModel ex:model .
            ex:payment arch:inView ex:unrelated ; skos:note "tag" ;
                <http://purl.org/dc/terms/isPartOf> ex:folder .
        """.trimIndent())))
        val joint = dir.resolve("joint.trig").apply {
            writeText(sample.readText().replace("ex:r1-context, ex:r1-view", "ex:r1-change, ex:r1-view"))
        }
        assertTrue(inventory(joint).overlaps.any { it.action == "joint-decision" && it.resource == base + "payment" })
    }

    @Test fun `reject conflicting roles dangling endpoints mixed views and malformed indexes`() {
        val model = ModelInput.read(sample, null, null)
        val graph = MetaAssets.open(null).resolve(model.manifests).graph
        for (extra in listOf("ex:payment arch:inView ex:r1-change .", "ex:refunds arch:inView ex:c1-view .",
            "ex:foreign a ex:Unknown ; arch:inModel ex:model ; arch:inView ex:c1-change .",
            "ex:refunds arch:inModel ex:other .", "ex:to-refunds arch:inView ex:c1-change .")) {
            val changed = ModelInput.read(modelWith(extra), null, null)
            assertFails { ReviewScopes(changed, graph).select(index, null, null, false, false) }
        }
        val invalid = dir.resolve("invalid.json")
        for (text in listOf(index.readText().replace("/c2\"", "/c1\""),
            index.readText().replace("\"version\": 1", "\"version\": 1, \"version\": 1"),
            index.readText().replace("\"version\": 1", "\"version\": 2"),
            index.readText().replace("Rollout architect", " "),
            index.readText().replace("/checkout\"", "/payment\""),
            index.readText().replace("c2-context", "c2-change"))) {
            invalid.writeText(text)
            assertFails { ReviewScopes(model, graph).select(invalid, null, null, false, false) }
        }
    }
}
