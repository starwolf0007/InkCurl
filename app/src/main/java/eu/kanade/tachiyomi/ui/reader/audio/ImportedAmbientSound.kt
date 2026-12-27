package eu.kanade.tachiyomi.ui.reader.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.IOException
import java.io.InputStream

internal class ImportedAmbientSound(
    context: Context,
    private val dir: File = File(context.noBackupFilesDir, "reader-ambient"),
) {
    val file = File(dir, "custom-audio")

    fun save(open: () -> InputStream?, checkActive: () -> Unit) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("No local audio directory")
        val pending = File.createTempFile("sound-", ".pending", dir)
        try {
            val input = open() ?: throw IOException("No audio stream")
            input.use { source ->
                pending.outputStream().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        checkActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMPORT_BYTES) throw IOException("Audio is over 32 MiB")
                        out.write(buffer, 0, count)
                    }
                }
            }
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(pending.absolutePath)
                if (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes" ||
                    metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes" ||
                    (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) <= 0L
                ) {
                    throw IOException("No supported audio track")
                }
            } finally {
                metadata.release()
            }
            checkActive()
            if (!pending.renameTo(file)) throw IOException("Couldn’t save the local copy")
        } finally {
            pending.delete()
        }
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 32L * 1024 * 1024
    }
}
