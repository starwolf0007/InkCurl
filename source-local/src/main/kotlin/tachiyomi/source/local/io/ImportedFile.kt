package tachiyomi.source.local.io

import com.hippo.unifile.UniFile
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal fun <T> UniFile.publishImportedFile(
    name: String,
    input: InputStream,
    maxBytes: Long,
    validate: (UniFile) -> T,
): Pair<UniFile, T> {
    val staged = createFile(".import-${UUID.randomUUID()}")
        ?: throw IOException("Unable to create temporary file for $name")
    var published = false
    try {
        staged.openOutputStream().use { output -> input.copyWithinLimit(output, maxBytes) }
        val result = validate(staged)
        if (!staged.renameTo(name) || staged.name != name) {
            throw IOException("Unable to publish imported $name")
        }
        published = true
        return staged to result
    } finally {
        if (!published) staged.delete()
    }
}

private fun InputStream.copyWithinLimit(output: OutputStream, maxBytes: Long) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var remaining = maxBytes
    while (true) {
        val count = read(buffer)
        if (count == -1) return
        // Check actual expanded bytes before writing this chunk.
        if (count > remaining) throw IOException("Imported file exceeds $maxBytes bytes")
        output.write(buffer, 0, count)
        remaining -= count
    }
}
