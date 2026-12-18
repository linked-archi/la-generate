package archi.linked.generate

import java.io.File
import java.io.OutputStream
import java.io.Writer
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal const val MAX_OUTPUT = 64L * 1024 * 1024

internal fun outputLimit(): Nothing = throw GenerationFailure.single("output-limit",
    "Document exceeds the 64 MiB output limit. Choose a smaller excerpt.")

internal data class Artifact(val bytes: Long, val sha256: String)

/** Count encoded bytes, including any final encoder output. Never send the
 * first over-budget chunk to disk, even when a layout emits it in one write. */
internal class DocumentOutput(private val sink: OutputStream, private val limit: Long = MAX_OUTPUT) : OutputStream() {
    private val digest = MessageDigest.getInstance("SHA-256")
    private var bytes = 0L

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        checkCancellation()
        if (length > limit - bytes) outputLimit()
        sink.write(buffer, offset, length)
        digest.update(buffer, offset, length)
        bytes += length
    }

    override fun flush() = sink.flush()
    override fun close() = sink.close()
    fun artifact() = Artifact(bytes, digest.digest().toHexString())
}

internal fun publishDocument(file: File, write: (Writer) -> Unit): Artifact {
    checkCancellation()
    val destination = file.toPath().toAbsolutePath()
    require(!Files.exists(destination) || Files.isRegularFile(destination)) { "Output must be a regular file." }
    Files.createDirectories(destination.parent)
    val temporary = Files.createTempFile(destination.parent, ".la-generate-", ".tmp")
    try {
        val stream = DocumentOutput(Files.newOutputStream(temporary))
        stream.bufferedWriter(Charsets.UTF_8).use(write)
        val result = stream.artifact()
        require(result.bytes > 0) { "Empty document." }
        checkCancellation()
        Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        return result
    } finally {
        Files.deleteIfExists(temporary)
    }
}
