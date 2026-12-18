package archi.linked.generate

import org.eclipse.rdf4j.model.IRI
import org.eclipse.rdf4j.model.Model
import org.eclipse.rdf4j.model.impl.SimpleValueFactory
import org.eclipse.rdf4j.model.vocabulary.RDF
import org.eclipse.rdf4j.rio.ParseErrorListener
import org.eclipse.rdf4j.rio.ParserConfig
import org.eclipse.rdf4j.rio.RDFFormat
import org.eclipse.rdf4j.rio.RDFParseException
import org.eclipse.rdf4j.rio.Rio
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.MessageDigest

internal fun ByteArray.sha256() = MessageDigest.getInstance("SHA-256").digest(this).toHexString()

internal fun iri(value: String): IRI {
    require(URI(value).isAbsolute) { "Expected an absolute IRI: $value" }
    return SimpleValueFactory.getInstance().createIRI(value)
}

internal fun arch(term: String) = iri(Questions.ARCH + term)

// Rio's default listener also writes parser messages to stderr. In model commands
// the caller owns that stream and returns a single JSON error or a human message.
private object LocalParseErrors : ParseErrorListener {
    override fun warning(message: String, lineNo: Long, columnNo: Long) = Unit
    override fun error(message: String, lineNo: Long, columnNo: Long): Nothing =
        throw RDFParseException(message, lineNo, columnNo)
    override fun fatalError(message: String, lineNo: Long, columnNo: Long) = error(message, lineNo, columnNo)
}

internal fun InputStream.parseLocal(base: String, format: RDFFormat): Model =
    Rio.parse(this, base, format, ParserConfig(), SimpleValueFactory.getInstance(), LocalParseErrors)

/** Hash the very stream the parser reads. A preliminary size check alone would miss a
 * file that grows during the read. Keep ownership of the stream until hashing finishes. */
internal fun <T> File.readLocal(limitMiB: Int, parse: (InputStream) -> T): Pair<T, String> {
    val limit = limitMiB * 1024L * 1024
    fun checkSize(size: Long) {
        checkCancellation()
        if (size > limit) throw GenerationFailure.single("run-limit",
            "An input exceeds the $limitMiB MiB limit. Export a smaller input.")
    }
    require(isFile) { "Expected a regular local file." }
    checkSize(length())
    val digest = MessageDigest.getInstance("SHA-256")
    return Files.newInputStream(toPath()).use { file ->
        val source = object : FilterInputStream(DigestInputStream(file, digest)) {
            private var size = 0L
            override fun read(): Int = super.read().also { if (it >= 0) checkSize(++size) }
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                super.read(bytes, offset, length).also {
                    if (it > 0) {
                        size += it
                        checkSize(size)
                    }
                }
            override fun close() = Unit
        }
        val value = parse(source)
        source.transferTo(java.io.OutputStream.nullOutputStream())
        value to digest.digest().toHexString()
    }
}

internal fun Model.individuals(type: String): List<IRI> =
    filter(null, RDF.TYPE, arch(type)).subjects().map {
        require(it is IRI) { "arch:$type must have a stable IRI" }
        it
    }.sortedBy { it.stringValue() }

internal fun Model.links(subject: IRI, predicate: String): List<IRI> =
    filter(subject, arch(predicate), null).objects().map {
        require(it is IRI) { "$subject needs IRIs for arch:$predicate" }
        it
    }.sortedBy { it.stringValue() }

internal data class ModelInput(
    val graph: Model, val id: IRI, val digest: String, val manifests: List<IRI>, val explicitManifest: Boolean
) {
    fun belongs(resource: IRI) = graph.links(resource, "inModel") == listOf(id)

    companion object {
        fun read(file: File, model: String?, manifest: String?): ModelInput {
            val format = Rio.getParserFormatForFileName(file.name).orElseThrow {
                IllegalArgumentException("Expected a Turtle, TriG, N-Triples or N-Quads model")
            }
            val (graph, digest) = try {
                file.readLocal(64) { it.parseLocal(file.toURI().toString(), format) }
            } catch (e: RDFParseException) {
                val location = if (e.lineNumber > 0) " at line ${e.lineNumber}" else ""
                throw GenerationFailure.single("invalid-model", "Check the RDF syntax$location in the model file.", e)
            }
            val models = graph.individuals("Model")
            require(models.isNotEmpty()) { "No arch:Model in ${file.name}" }
            val selected = model?.let(::iri) ?: models.singleOrNull()
                ?: error("Choose --param model=IRI from ${models.joinToString()}")
            require(selected in models) { "Unknown model $selected" }
            val declared = graph.links(selected, "modelConformsToMetamodel")
            require(declared.isEmpty() || manifest == null) { "--manifest is only for models without conformance" }
            val ids = manifest?.let { listOf(iri(it)) } ?: declared
            require(ids.isNotEmpty()) { "Missing arch:modelConformsToMetamodel. Supply --manifest IRI." }
            return ModelInput(graph, selected, digest, ids, manifest != null)
        }
    }
}
