package archi.linked.generate

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonInclude
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.model.vocabulary.SKOS
import org.eclipse.rdf4j.query.MalformedQueryException
import org.eclipse.rdf4j.query.QueryLanguage
import org.eclipse.rdf4j.query.algebra.helpers.collectors.StatementPatternCollector
import org.eclipse.rdf4j.query.parser.QueryParserUtil

internal data class Evidence(val viewpoint: String, val defined: Boolean, val views: List<String>)
internal data class Step(
    val order: Int, val title: String, val key: String, val viewpoint: String?,
    val concerns: List<String>, val questions: List<String>, val queryDigest: String?, val sectionId: String
) {
    // Inline results are keyed arrays, so their identity lives on the owning section.
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val occurrenceId = queryDigest?.let { DocumentIds.inline(sectionId, it) }
    @get:JsonIgnore
    val occurrences = occurrenceId?.let { listOf(it) } ?: questions.mapIndexed { index, iri ->
        DocumentIds.question(sectionId, index, iri)
    }

    fun diagnostic(state: String, code: String, message: String, position: Int? = null) =
        Diagnostic(Gap(state, code, message, order), sectionId,
            position?.let { occurrences[it] } ?: occurrenceId, position?.let { questions[it] })
}

internal fun TemplateSection.step(template: String) = Step(
    order, label, resultKey, viewpoint, concerns, asks,
    query.takeIf(String::isNotBlank)?.toByteArray()?.sha256(), DocumentIds.section(template, resultKey)
)

internal data class Inspection(
    val iri: String, val label: String, val metamodels: Set<String>, val source: String?,
    val purposes: List<String>, val stakeholders: List<String>, val declaredFormats: List<String>,
    val formats: List<String>, val layout: String?, val parameters: List<Parameter>,
    val sections: List<Step>, val evidence: List<Evidence>,
    @get:JsonInclude(JsonInclude.Include.NON_EMPTY) val diagnostics: List<Diagnostic>,
    @get:JsonIgnore val template: DeliverableTemplate?,
    @get:JsonIgnore val layoutText: String?
) {
    val gaps = diagnostics.filterNot { it.excluded }.map { it.gap }.distinct()
    val unavailableQuestions = diagnostics.filter { it.excluded }.map { requireNotNull(it.question) }.distinct()
    /** A declared exclusion leaves a template ready: it is not among these states. */
    val readiness: String = listOf("unsupported", "blocked", "incomplete")
        .firstOrNull { state -> diagnostics.any { it.gap.state == state } } ?: "ready"
    /** The occurrences that no review asks, however complete its evidence. */
    @get:JsonIgnore val exclusions = diagnostics.filter { it.excluded }.map { requireNotNull(it.occurrenceId) }.toSet()
}

internal data class InspectionReport(
    val model: String, val modelDigest: String, val manifests: List<String>, val explicitManifest: Boolean,
    val bindings: Map<String, String>, val scope: Selection, val templates: List<Inspection>,
    val inventory: String, val revisions: Map<String, String>, val assets: Map<String, String>,
    /** The organization's modules whose definitions were read. A request without one does not name the field. */
    @get:JsonInclude(JsonInclude.Include.NON_EMPTY) val modules: List<RecordedModule> = emptyList(),
    val version: Int = 1
)

/** The layout one document format is written with, and what stops it. [text] is set for a layout
 * the template declares: those exact verified bytes are rendered. */
internal class LayoutChoice(val name: String?, val text: String?, val problems: List<Diagnostic>)

/**
 * The layout the template declares beside its definition, read from the verified assets, or the
 * bundled one for ordered sections. An excerpt uses the bundled one: a declared layout can name
 * every section of the document. The same choice serves a run and a later rendering of its result.
 */
internal fun MetaAssets.chooseLayout(
    source: String?, template: DeliverableTemplate?, formats: List<String>, format: String?,
    excerpt: Boolean, steps: List<Step>
): LayoutChoice {
    val target = format ?: formats.firstOrNull()
    val bundled = if (target == "html") "templates/questions-html.hbs" else "templates/questions.hbs"
    val resource = template?.templateResource
    if (resource == null || source == null || (RendererPipeline.layoutFormat(resource) ?: target) != target) {
        return LayoutChoice(bundled.takeIf { target in formats }, null, emptyList())
    }
    val (name, text) = layout(source, resource) ?: return LayoutChoice(null, null, listOf(
        Diagnostic(Gap("blocked", "missing-layout", "Supply the declared layout $resource beside $source."))))
    if (excerpt) return LayoutChoice(bundled, null, emptyList())
    val problems = RendererPipeline.omittedSections(text, template.sections).map { omitted ->
        steps.single { it.order == omitted.order }
            .diagnostic("blocked", "layout-omission", "Add ${omitted.resultKey} to $resource.")
    }
    return LayoutChoice(name, text, problems)
}

/** Static checks only. The repository for definition lookups never contains the instance graph. */
internal class Inspector(private val assets: MetaAssets, val model: ModelInput) {
    val definitions = assets.resolve(model.manifests)
    private val graph = definitions.graph

    /** What a project review of [template] may ask, and whose approval lets it. */
    fun policy(scoped: Boolean, template: String) = assets.policy(scoped, template, definitions)

    fun inspect(
        selection: Selection, template: String?, params: Map<String, String>,
        format: String?, section: Int?, budget: RunBudget = RunBudget()
    ): InspectionReport {
        val ids = template?.let { listOf(definitions.select(it)) } ?: definitions.owners.keys
        val sources = Sources(GraphSource.fromModel(graph, budget))
        val bindings = (params + ("model" to model.id.stringValue())).toSortedMap()
        try {
            val approved = if (selection.selected != null) model.dataset(selection, graph) else model.graph
            val checks = ParameterChecks(graph, approved)
            val results = ids.map { check(it, sources, selection, bindings, format, section, checks) }
            return InspectionReport(model.id.stringValue(), model.digest, model.manifests.map { it.stringValue() },
                model.explicitManifest, bindings, selection, results, assets.inventory, assets.revisions, assets.used.toMap(),
                assets.modulesRead)
        } finally {
            sources.close()
        }
    }

    private fun check(
        id: String, sources: Sources, scope: Selection, bindings: Map<String, String>,
        format: String?, section: Int?, checks: ParameterChecks
    ): Inspection {
        val ref = iri(id)
        val path = definitions.paths[id]
        val diagnostics = mutableListOf<Diagnostic>()
        fun report(code: String, message: String, step: Step? = null, position: Int? = null, state: String = "blocked") {
            diagnostics.add(step?.diagnostic(state, code, message, position) ?: Diagnostic(Gap(state, code, message)))
        }
        fun block(code: String, message: String, step: Step? = null) = report(code, message, step)
        definitions.missing.forEach { block("missing-asset", "$it. Check the manifest and asset set.") }
        if (!scope.wholeModel && scope.selected == null) block("selection-required", "Select a project and cycle or --whole-model.")
        if (scope.wholeModel && !model.isSingleModel()) {
            block("invalid-scope", "Whole-model generation needs a single model file. Export that model or choose a review.")
        }
        val loaded = try {
            if (path == null) {
                block("missing-template", "Supply the definition of $id in the selected asset set.")
                null
            } else TemplateLoader.load(sources, id).also {
                if (it == null) block("missing-template", "Check the definition and label of $id.")
            }
        } catch (e: GenerationFailure) {
            throw e
        } catch (e: UnsupportedDeliverable) {
            report("no-sections", "Choose a template with sections.", state = "unsupported")
            null
        } catch (e: IllegalArgumentException) {
            block("invalid-template", "Check section definitions and parameters in $id.")
            null
        }
        val declared = graph.filter(ref, arch("templateHasFormat"), null).objects().map { it.stringValue() }.sorted()
        val formats = RendererPipeline.documentFormats(declared)
        if (format != "json" && (formats.isEmpty() || (format != null && format !in formats))) {
            val choices = (formats + "json").joinToString()
            report("format", "Choose one of the available formats ($choices).", state = "unsupported")
        }
        val active = loaded?.sections.orEmpty().filter { section == null || section == it.order }
        val steps = active.map { it.step(id) }
        val byOrder = steps.associateBy { it.order }
        if (section != null && loaded != null && active.isEmpty()) block("missing-section", "Choose an existing section number.")
        val chosen = if (format == "json") LayoutChoice(null, null, emptyList())
            else assets.chooseLayout(path, loaded, formats, format, section != null, steps)
        diagnostics.addAll(chosen.problems)
        val layout = chosen.name
        val layoutText = chosen.text
        val review = scope.selected
        val allowed = review?.let { (it.change + it.context + it.views).toSet() }
        val parameters = loaded?.parameters.orEmpty()
        val declaredNames = parameters.map { it.variable }.toSet() + "model"
        if ((bindings.keys - declaredNames).isNotEmpty()) {
            block("unknown-parameter", "Use only parameter names declared by this template.")
        }
        if (active.any { it.asks.isNotEmpty() } && model.graph.filter(null, arch("inModel"), model.id).isEmpty()) {
            block("missing-membership", "Supply model members with arch:inModel before asking questions.")
        }
        // Check membership before types, including for question bindings. Excluded
        // resources and unknown ones must yield the same diagnostic.
        val invalid = bindings.filter { (name, value) ->
            name != "model" && (name !in declaredNames || (allowed != null && value !in allowed) ||
                !model.belongs(iri(value)))
        }.keys
        for (name in invalid.intersect(declaredNames)) {
            block("invalid-parameter", "Select an in-scope value for $name.")
        }
        if (loaded != null) checks.check(ref, parameters, bindings, invalid, template = true) { code, message ->
            block(code, message)
        }
        val required = graph.links(ref, "templateRequiresViewpoint").filter { vp ->
            section == null || active.any { it.viewpoint == vp.stringValue() }
        }
        val viewpoints = (required + active.mapNotNull { it.viewpoint?.let(::iri) }).distinct()
        val evidence = viewpoints.map { vp ->
            val exists = graph.contains(vp, RDF.TYPE, arch("Viewpoint"))
            val matches = if (!scope.wholeModel && review == null) emptyList() else
                model.graph.filter(null, arch("viewConformsToViewpoint"), vp).subjects().filterIsInstance<IRI>()
                    .filter { model.belongs(it) && (review == null || it.stringValue() in review.views) &&
                        model.graph.contains(it, RDF.TYPE, arch("View")) }
                    .map { it.stringValue() }.sorted()
            val step = steps.firstOrNull { it.viewpoint == vp.stringValue() }
            if (!exists) block("undefined-viewpoint", "Load the viewpoint definition for $vp.", step)
            else if (vp in required && matches.isEmpty() && (scope.wholeModel || review != null)) {
                report("missing-view", "Provide a matching view for $vp.", step, state = "incomplete")
            }
            Evidence(vp.stringValue(), exists, matches)
        }
        val questions = Questions.load(sources, active.flatMap { it.asks })
        val policy = policy(review != null, id)
        val probes = mutableMapOf<String, Boolean>()
        for (s in active) {
            val step = byOrder.getValue(s.order)
            if (s.query.isNotBlank()) {
                try {
                    policy.checkInline(s.query)
                    checkLocalSelect(s.query)
                    val parsed = QueryParserUtil.parseTupleQuery(QueryLanguage.SPARQL, s.query, null)
                    // A taxonomy individual and an ontology predicate can have the same local name.
                    // Report mismatched order keys instead of silently accepting an empty matrix.
                    val namespaces = graph.filter(null, arch("conceptClassification"), null).objects()
                        .map { it.stringValue() }.toSet()
                    for (pattern in StatementPatternCollector.process(parsed.tupleExpr)) {
                        val term = pattern.predicateVar.value as? IRI ?: continue
                        if (term.namespace !in namespaces || graph.contains(null, term, null)) continue
                        val other = graph.predicates().filter { it.localName == term.localName }
                        if (other.isNotEmpty()) block("predicate-mismatch",
                            "Check $term against the taxonomy. It uses ${other.joinToString()}.", step)
                    }
                } catch (e: MalformedQueryException) {
                    block("invalid-select", "Check the inline SELECT in ${s.resultKey}.", step)
                } catch (e: IllegalArgumentException) {
                    report("query-policy", e.message.orEmpty(), step, state = "unsupported")
                }
            }
            for ((position, question) in s.asks.withIndex()) {
                val definition = questions[question]
                if (definition == null) {
                    report("missing-question", "Load the question set containing $question.", step, position)
                    continue
                }
                if (policy.unavailable(definition)) {
                    report("query-policy", Diagnostic.REVIEW_REQUIRED, step, position, Gap.EXCLUDED)
                }
                val owner = iri(question)
                val datasets = graph.filter(owner, arch("requiresDataset"), null).objects()
                if (datasets.size > 1 || datasets.any { it !is IRI || it !in setOf(
                        arch("ModelDataset"), arch("ModelAndMetamodelDataset")) }) {
                    report("dataset-policy", "Choose a supported dataset for $question.", step, position, "unsupported")
                }
                val values = (bindings - invalid).filterKeys { name -> definition.parameters.any { it.variable == name } }
                    .toMutableMap()
                if (s.viewpoint != null && definition.parameters.any { it.variable == "viewpoint" }) {
                    values["viewpoint"] = s.viewpoint
                }
                checks.check(owner, definition.parameters, values, invalid, template = false) { code, message ->
                    report(code, message, step, position)
                }
                val selects = graph.filter(owner, iri("http://www.w3.org/ns/shacl#select"), null).objects()
                if (selects.singleOrNull() !is Literal) {
                    report("invalid-select", "Declare exactly one sh:select literal for $question.", step, position)
                    continue
                }
                try {
                    checkLocalSelect(Questions.buildQuery(definition, values, null), publishedQuestion = true)
                } catch (_: MalformedQueryException) {
                    report("invalid-select", "Check the SELECT and prefixes for $question.", step, position)
                } catch (_: IllegalArgumentException) {
                    report("query-policy", "Check the local SELECT and input bindings for $question.", step, position, "unsupported")
                }
                for (probe in Questions.metamodelProbes(definition)) {
                    if (!probes.getOrPut(probe.query) { sources.data.ask(probe.query) }) {
                        // A model command loads definitions by conformance and imports only, never a file named here.
                        report("dataset", "$question requires ${probe.needs}. Conform the model to the metamodel " +
                            "that defines it, or import that metamodel (owl:imports) in the manifest of the module that " +
                            "asks the question.", step, position)
                    }
                }
            }
        }
        val label = loaded?.label ?: graph.filter(ref, SKOS.PREF_LABEL, null).objects().firstOrNull()?.stringValue()
            ?: ref.localName
        return Inspection(id, label, definitions.owners.getValue(id), path,
            graph.links(ref, "templateTargetsPurpose").map { it.stringValue() },
            viewpoints.flatMap { graph.links(it, "targetsStakeholder") }.map { it.stringValue() }.distinct().sorted(),
            declared, formats, layout, parameters, steps, evidence, diagnostics.distinct(), loaded, layoutText)
    }
}
