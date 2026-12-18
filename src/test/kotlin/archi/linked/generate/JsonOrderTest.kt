package archi.linked.generate

import com.fasterxml.jackson.databind.JavaType
import com.fasterxml.jackson.databind.ObjectMapper
import kotlin.test.*

/** The same request gives the same bytes on every platform, so the order of the fields of a result
 * cannot be left to the JVM. */
class JsonOrderTest {
    /** Jackson places a property where its field is declared. A property with a getter alone comes
     * after those, in the order in which the JVM lists the class's methods, and no JVM promises
     * one: two such properties of a class changed places between runs on Windows. One alone has
     * nowhere else to go. */
    @Test fun `no class of a result or report leaves the order of two fields to the JVM`() {
        val mapper = ObjectMapper()
        val seen = linkedSetOf<Class<*>>()
        val unordered = mutableListOf<String>()
        fun visit(type: JavaType) {
            if (type.isContainerType) {
                type.keyType?.let(::visit)
                type.contentType?.let(::visit)
                return
            }
            val raw = type.rawClass
            if (raw.packageName != "archi.linked.generate" || raw.isEnum || !seen.add(raw)) return
            val written = mapper.serializationConfig.introspect(type).findProperties()
                .filter { it.couldSerialize() }
            val computed = written.filter { !it.hasField() }.map { it.name }
            if (computed.size > 1) unordered += "${raw.simpleName}: $computed"
            written.forEach { visit(it.primaryType) }
        }
        listOf(DocumentRun::class.java, InspectionReport::class.java, Diagnostic::class.java, Gap::class.java)
            .forEach { visit(mapper.constructType(it)) }
        assertEquals(emptyList(), unordered)
        for (expected in listOf(Review::class.java, Inspection::class.java, Step::class.java, RenderContext::class.java,
            SectionAnswers::class.java, Answer::class.java, Diagnostic::class.java, Gap::class.java)) {
            assertContains(seen, expected, "The walk no longer reaches ${expected.simpleName}")
        }
    }
}
