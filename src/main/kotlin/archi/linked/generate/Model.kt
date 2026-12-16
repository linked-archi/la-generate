package archi.linked.generate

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
    val order: Int
)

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
    val answers: Map<String, SectionAnswers> = emptyMap()
) {
    /** Convenience: build the full Handlebars context map */
    fun toHandlebarsContext(): Map<String, Any?> = buildMap {
        put("meta", meta)
        put("sections", sections.map { s ->
            buildMap {
                put("order", s.order)
                put("title", s.title)
                put("description", s.description)
                put("resultKey", s.resultKey)
                answers[s.resultKey]?.let { putAll(it.toMap()) }
                // Every inline query is also available to the ordered section layouts.
                data[s.resultKey]?.let { rows ->
                    val columns = rows.firstOrNull()?.keys?.toList() ?: emptyList()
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
    val renderer: String?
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
        putAll(toMap())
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

enum class AnswerStatus { ANSWERED, NONE_FOUND, EMPTY, NOT_ASKED }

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
    val isFinding: Boolean,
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
    val repeated: Boolean = false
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
        "status" to status.name.lowercase().replace('_', '-'),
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
        "repeated" to repeated
    )
}
