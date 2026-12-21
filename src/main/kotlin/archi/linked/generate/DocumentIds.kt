package archi.linked.generate

import com.fasterxml.jackson.databind.ObjectMapper

/** Version 1 hashes use compact UTF-8 JSON arrays. Keep null positions and the order of
 * planned sections and question slots. Only the unordered inputs are sorted. */
internal object DocumentIds {
    private val json = ObjectMapper()
    private fun digest(vararg parts: Any?) = json.writeValueAsBytes(parts).sha256()

    fun section(template: String, key: String) = digest(template, key)
    fun question(sectionId: String, index: Int, iri: String) = digest(sectionId, index + 1, iri)
    fun inline(sectionId: String, queryDigest: String) = digest(sectionId, queryDigest)

    /** The recorded request can recur. Job IDs and the digest of the final bytes are separate.
     * The modules read follow the other parts, only when there are any: a request that reads no
     * module keeps the ID it had before modules could be given. */
    fun run(
        format: String, policy: String, excerpt: Int?,
        modelDigest: String, bindings: Map<String, String>, indexDigest: String?, review: List<String>?,
        manifests: List<String>, explicitManifest: Boolean, inventory: String,
        revisions: Map<String, String>, assets: Map<String, String>, template: String,
        plan: List<Pair<String, List<String>>>, date: String, author: String?, documentVersion: String,
        modules: List<RecordedModule> = emptyList()
    ): String {
        val parts = listOf(
            1, format, policy, excerpt, modelDigest, bindings.toSortedMap(), indexDigest, review,
            manifests.sorted(), explicitManifest, inventory, revisions.toSortedMap(), assets.toSortedMap(),
            template, plan.map { (sectionId, occurrences) -> listOf(sectionId, occurrences) },
            date, author, documentVersion
        )
        val read = modules.sortedBy { it.id }.map { listOf(it.id, it.version, it.sha256) }
        return digest(*(if (read.isEmpty()) parts else parts + listOf(read)).toTypedArray())
    }
}
