package archi.linked.generate

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonUnwrapped
import java.util.concurrent.CancellationException

/** Version 1 keeps the original gaps and distinct unavailable question IRIs.
 * Diagnostics also distinguish repeated uses of the same question. */
internal data class Gap(val state: String, val code: String, val message: String, val section: Int? = null) {
    /** Whether a document can still be written: as a marked draft for incomplete evidence, and
     * as it is for a declared exclusion. */
    val draftEligible get() = state == "incomplete" || state == EXCLUDED

    companion object {
        /** A question that the policy keeps out of every review. It is declared, shown and
         * counted, and it is no gap in the evidence: readiness and the state of a run ignore it. */
        const val EXCLUDED = "excluded"
    }
}

@JsonInclude(JsonInclude.Include.NON_NULL)
internal data class Diagnostic(
    @get:JsonUnwrapped val gap: Gap,
    val sectionId: String? = null,
    val occurrenceId: String? = null,
    val question: String? = null
) {
    val severity get() = when (gap.state) {
        Gap.EXCLUDED -> "info"
        "incomplete" -> "warning"
        else -> "error"
    }
    @get:JsonIgnore val excluded get() = gap.state == Gap.EXCLUDED

    companion object {
        const val REVIEW_REQUIRED =
            "This question requires a separate whole-model review. A project selection cannot establish completeness."

        const val QUERY_FAILED = "Query evaluation failed. Check the bindings and local execution limits."
    }
}

/** Only the supplied diagnostics are safe to serialize. Parser, filesystem and query
 * exceptions can contain paths, source fragments or values from other reviews. */
internal class GenerationFailure(
    val diagnostics: List<Diagnostic>, val summary: String, cause: Exception? = null
) : IllegalArgumentException(cause?.message ?: summary, cause) {
    val unsupported = diagnostics.any { it.gap.state == "unsupported" }

    companion object {
        fun single(code: String, message: String, cause: Exception? = null): GenerationFailure {
            val state = if (cause is UnsupportedDeliverable) "unsupported" else "blocked"
            return GenerationFailure(listOf(Diagnostic(Gap(state, code, message))), message, cause)
        }
    }
}

internal inline fun <T> checkedStep(code: String, remedy: String, action: () -> T): T = try {
    action()
} catch (e: GenerationFailure) {
    throw e
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    // Handlebars and Jackson can wrap failures raised by the streaming writer.
    generateSequence<Throwable>(e) { it.cause }.take(16).firstOrNull {
        it is GenerationFailure || it is CancellationException
    }?.let { throw it }
    throw GenerationFailure.single(code, remedy, e)
}
