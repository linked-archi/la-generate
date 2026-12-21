package archi.linked.generate

import com.fasterxml.jackson.annotation.JsonInclude
import org.eclipse.rdf4j.model.BNode
import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Literal
import org.eclipse.rdf4j.model.TripleTerm
import org.eclipse.rdf4j.model.Value

class UnsupportedDeliverable(message: String) : IllegalArgumentException(message)

/**
 * Represents a loaded arch:DeliverableTemplate with its sections.
 */
data class DeliverableTemplate(
    val iri: String,
    val label: String,
    val description: String?,
    val templateResource: String?,
    val formats: List<String>,
    val sections: List<TemplateSection>,
    /** arch:templateParameter: the values the deliverable is produced for. */
    val parameters: List<Parameter> = emptyList()
) {
    /** True when a section asks questions (arch:sectionAsks). */
    val asksQuestions: Boolean get() = sections.any { it.asks.isNotEmpty() }
}

/**
 * A single arch:TemplateSection within a template.
 */
data class TemplateSection(
    val iri: String,
    val order: Int,
    val label: String,
    val description: String?,
    val resultKey: String,
    val query: String,
    val viewpoint: String?,
    /** Optional renderer hint: "table", "mermaid", "plantuml", "d2", "d3" */
    val renderer: String?,
    /** arch:sectionAsks: the questions the section asks, in reading order. */
    val asks: List<String> = emptyList(),
    /** arch:sectionAddressesConcern */
    val concerns: List<String> = emptyList()
)

/**
 * An sh:Parameter of a template or a question. As in SHACL, the variable it binds is the local
 * name of its sh:path: a parameter on arch:focus binds ?focus.
 */
data class Parameter(
    val variable: String,
    val name: String,
    val optional: Boolean,
    val description: String?,
    val order: Int,
    val nodeKind: String? = null,
    val requiredClass: String? = null,
    val datatype: String? = null
)

/** Lossless RDF cells, independent of display names. An unbound cell is JSON null. */
internal fun Value?.cell(): Map<String, Any>? = when (this) {
    null -> null
    is IRI -> mapOf("type" to "iri", "value" to stringValue())
    is BNode -> mapOf("type" to "bnode", "value" to id)
    is Literal -> buildMap {
        put("type", "literal")
        put("value", label)
        put("datatype", datatype.stringValue())
        language.ifPresent { put("language", it) }
        if (baseDirection != Literal.BaseDirection.NONE) put("direction", baseDirection.name.lowercase())
    }
    is TripleTerm -> mapOf("type" to "triple", "value" to listOf(subject.cell(), predicate.cell(), getObject().cell()))
    else -> error("Unsupported RDF term")
}

/** A resource as a document names it: its label, or its compact IRI when it has none. */
data class Term(val iri: String, val label: String, val curie: String) {
    fun toMap(): Map<String, Any?> = mapOf("iri" to iri, "label" to label, "curie" to curie)
}

/**
 * Assembled rendering context ready for Handlebars.
 */
data class RenderContext(
    val meta: Map<String, Any?>,
    val sections: List<SectionMeta>,
    /** Section results keyed by arch:sectionResultKey */
    val data: Map<String, List<Map<String, String?>>>,
    /** The answers of the sections that ask questions, keyed by arch:sectionResultKey */
    val answers: Map<String, SectionAnswers> = emptyMap(),
    val queryColumns: Map<String, List<String>> = emptyMap(),
    val queryTerms: Map<String, List<List<Map<String, Any>?>>> = emptyMap()
) {
    /** Convenience: build the full Handlebars context map */
    fun toHandlebarsContext(): Map<String, Any?> = buildMap {
        put("meta", meta)
        // Where an issued document first asked each question: a later use points back to it.
        val first = mutableMapOf<String, Map<String, Any?>>()
        put("sections", sections.map { s ->
            buildMap {
                put("order", s.order)
                put("title", s.title)
                put("description", s.description)
                put("resultKey", s.resultKey)
                answers[s.resultKey]?.let { section ->
                    putAll(section.toMap())
                    put("questions", section.questions.mapIndexed { index, answer ->
                        val here = mapOf("title" to s.title, "anchor" to "${s.resultKey}-$index")
                        val earlier = first.putIfAbsent(answer.question.iri, here)
                        answer.toMap() + ("firstAsked" to earlier?.takeIf { answer.occurrenceId != null })
                    })
                }
                // Every inline query is also available to the ordered section layouts.
                data[s.resultKey]?.let { rows ->
                    val columns = queryColumns[s.resultKey] ?: rows.firstOrNull()?.keys?.toList().orEmpty()
                    put("hasQuery", true)
                    put("queryColumns", columns)
                    put("queryRows", rows.map { row -> columns.map { row[it] ?: "" } })
                }
            }
        })
        data.forEach { (key, rows) -> put(key, rows) }
        answers.forEach { (key, section) -> put(key, section.toKeyedMap(data[key])) }
    }
}

data class SectionMeta(
    val order: Int,
    val title: String,
    val description: String?,
    val resultKey: String,
    val renderer: String?,
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val sectionId: String? = null,
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val occurrenceId: String? = null
)

/** What a section that asks questions shows: its viewpoint's views and its questions' answers. */
data class SectionAnswers(
    val viewpoint: Term?,
    val concerns: List<Term>,
    val views: List<ViewSummary>,
    val questions: List<Answer>
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "asksQuestions" to questions.isNotEmpty(),
        "viewpoint" to viewpoint?.toMap(),
        "concerns" to concerns.map { it.toMap() },
        "concernText" to concerns.joinToString(", ") { it.label },
        "views" to views.map { it.toMap() },
        "questions" to questions.map { it.toMap() }
    )

    /** The section under its result key: also each question under its own arch:resultKey. */
    fun toKeyedMap(rows: List<Map<String, String?>>?): Map<String, Any?> = buildMap {
        // Not the builder's own toMap(), which copies the empty map being built.
        putAll(this@SectionAnswers.toMap())
        questions.forEach { answer -> answer.resultKey?.let { key -> putIfAbsent(key, answer.toMap()) } }
        rows?.let { put("rows", it) }
    }
}

/** A view that follows a section's viewpoint, with the elements it shows. */
data class ViewSummary(
    val view: Term,
    val image: String?,
    val elements: List<Term>,
    val relationshipCount: Int
) {
    fun toMap(): Map<String, Any?> = view.toMap() + mapOf(
        "image" to image,
        "elements" to elements.map { it.toMap() },
        "elementCount" to elements.size,
        "elementText" to elements.joinToString(", ") { it.label },
        "relationshipCount" to relationshipCount
    )
}

enum class AnswerStatus {
    ANSWERED, NONE_FOUND, EMPTY, NOT_ASKED;

    @com.fasterxml.jackson.annotation.JsonValue
    fun code() = name.lowercase().replace('_', '-')
}

/**
 * A question as a section asked it: what it asks and what a row means, then its rows — or why it
 * was not asked.
 */
data class Answer(
    val question: Term,
    val identifier: String?,
    val description: String?,
    val answers: String?,
    val doesNotProve: String?,
    @get:com.fasterxml.jackson.annotation.JsonProperty("isFinding") val isFinding: Boolean,
    val severity: String?,
    val resultKey: String?,
    val concerns: List<Term>,
    val status: AnswerStatus,
    /** Why it was not asked. */
    val reason: String? = null,
    /** The rows as the query returns them: IRIs compacted, literals by their lexical form. */
    val columns: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    /** The rows as a reader sees them: an IRI by its name, a label column folded into its IRI's. */
    val displayColumns: List<String> = emptyList(),
    val displayRows: List<List<String>> = emptyList(),
    val limit: Int? = null,
    val truncated: Boolean = false,
    /** Asked by an earlier section too: a layout may leave out what it said there. */
    val repeated: Boolean = false,
    val terms: List<List<Map<String, Any>?>> = emptyList(),
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val occurrenceId: String? = null
) {
    fun toMap(): Map<String, Any?> = question.toMap() + mapOf(
        "identifier" to identifier,
        "description" to description,
        "answers" to answers,
        "doesNotProve" to doesNotProve,
        "isFinding" to isFinding,
        "severity" to severity,
        "resultKey" to resultKey,
        "concerns" to concerns.map { it.toMap() },
        "concernText" to concerns.joinToString(", ") { it.label },
        "status" to status.code(),
        "answered" to (status == AnswerStatus.ANSWERED),
        "noneFound" to (status == AnswerStatus.NONE_FOUND),
        "empty" to (status == AnswerStatus.EMPTY),
        "notAsked" to (status == AnswerStatus.NOT_ASKED),
        "reason" to reason,
        "columns" to columns,
        "rows" to rows,
        "records" to rows.map { row -> columns.zip(row).toMap() },
        "rowCount" to rows.size,
        "displayColumns" to displayColumns,
        "displayRows" to displayRows,
        "limit" to limit,
        "truncated" to truncated,
        "repeated" to repeated,
        "occurrenceId" to occurrenceId
    )
}
