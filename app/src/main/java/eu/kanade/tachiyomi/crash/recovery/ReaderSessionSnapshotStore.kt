package eu.kanade.tachiyomi.crash.recovery

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Persists the [ReaderSessionSnapshot] to `filesDir/reader_session_snapshot.json`.
 *
 * Writes are atomic — serialize to a sibling temp file, fsync, rename over
 * the target (the same temp+rename shape as the layout prefs store) — so a
 * crash mid-write can never leave a torn snapshot behind; the reader of the
 * file either sees the whole previous snapshot or the whole new one.
 *
 * All IO here is plain `java.io` on a caller-provided directory, which keeps
 * the store JVM-testable; [fromContext] is the Android entry point. Access is
 * serialized on a process-wide lock because the reader, the crash handler
 * (arbitrary dying thread) and the launcher can all touch the file.
 */
class ReaderSessionSnapshotStore(private val snapshotFile: File) {

    fun load(): ReaderSessionSnapshot? {
        synchronized(LOCK) {
            if (!snapshotFile.exists()) return null
            val raw = try {
                snapshotFile.readText()
            } catch (e: Exception) {
                return null
            }
            return when (val result = ReaderSessionSnapshotCodec.decode(raw)) {
                is ReaderSessionSnapshotCodec.ParseResult.Ok -> result.snapshot
                else -> null
            }
        }
    }

    fun save(snapshot: ReaderSessionSnapshot) {
        synchronized(LOCK) {
            writeAtomically(ReaderSessionSnapshotCodec.encode(snapshot))
        }
    }

    /** Read-modify-write under the same lock, so concurrent updaters cannot lose each other's fields. */
    fun update(transform: (ReaderSessionSnapshot) -> ReaderSessionSnapshot): ReaderSessionSnapshot? {
        synchronized(LOCK) {
            val current = loadLocked() ?: return null
            val updated = transform(current)
            writeAtomically(ReaderSessionSnapshotCodec.encode(updated))
            return updated
        }
    }

    private fun loadLocked(): ReaderSessionSnapshot? {
        if (!snapshotFile.exists()) return null
        val raw = try {
            snapshotFile.readText()
        } catch (e: Exception) {
            return null
        }
        return when (val result = ReaderSessionSnapshotCodec.decode(raw)) {
            is ReaderSessionSnapshotCodec.ParseResult.Ok -> result.snapshot
            else -> null
        }
    }

    private fun writeAtomically(text: String) {
        val parent = snapshotFile.parentFile ?: return
        parent.mkdirs()
        val temp = File.createTempFile(snapshotFile.name, ".tmp", parent)
        try {
            temp.outputStream().use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.flush()
                stream.fd.sync()
            }
            // renameTo is atomic on the same filesystem on Android/Linux;
            // fall back to delete+rename if the platform refuses the overwrite.
            if (!temp.renameTo(snapshotFile)) {
                snapshotFile.delete()
                temp.renameTo(snapshotFile)
            }
        } finally {
            temp.delete()
        }
    }

    companion object {
        private val LOCK = Any()

        /**
         * Process-wide FIFO writer so [eu.kanade.tachiyomi.ui.reader.ReaderActivity.onDestroy]
         * cannot cancel an in-flight `cleanExit = true` write and sequential reader instances
         * cannot overtake one another.
         */
        private val writeScope = CoroutineScope(
            SupervisorJob() + Dispatchers.IO.limitedParallelism(1),
        )

        const val FILE_NAME = "reader_session_snapshot.json"

        fun enqueueWrite(block: () -> Unit) {
            writeScope.launch {
                try {
                    block()
                } catch (_: Exception) {
                    // Snapshot persistence is best-effort; never crash the app.
                }
            }
        }

        fun fromContext(context: Context): ReaderSessionSnapshotStore =
            ReaderSessionSnapshotStore(File(context.filesDir, FILE_NAME))
    }
}
