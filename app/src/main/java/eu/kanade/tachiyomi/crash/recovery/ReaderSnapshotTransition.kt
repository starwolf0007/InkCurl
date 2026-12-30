package eu.kanade.tachiyomi.crash.recovery

import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Stable identity for this process and increasing reader activity generations. */
internal object ReaderProcessIdentity {
    val token: String = UUID.randomUUID().toString()
    private val sessions = AtomicLong()

    fun nextSessionId(): Long = sessions.incrementAndGet()
}

/** Pure locked-write transition shared by the reader's queued lifecycle snapshots and tests. */
object ReaderSnapshotTransition {

    fun apply(
        previous: ReaderSessionSnapshot?,
        observation: ReaderSessionSnapshot,
        cleanRender: Boolean = false,
    ): ReaderSessionSnapshot {
        if (previous == null) return observation
        val sameProcess = previous.processId > 0 && previous.processId == observation.processId &&
            previous.readerProcessToken.isNotEmpty() && previous.readerProcessToken == observation.readerProcessToken
        val orderedSessions = sameProcess &&
            previous.readerSessionId > 0L && observation.readerSessionId > 0L
        val sameSession = orderedSessions && previous.readerSessionId == observation.readerSessionId

        // A callback from an older reader cannot replace the newer reader,
        // even when its wall-clock timestamp is equal or later.
        if (orderedSessions && previous.readerSessionId > observation.readerSessionId) return previous
        if (previous.timestampUtc > observation.timestampUtc) return previous

        // Completion is terminal within one activity; the crash handler writes
        // synchronously and may beat an earlier queued lifecycle observation.
        if (sameSession && previous.cleanExit && !observation.cleanExit) return previous
        if (sameSession && previous.crashRecordedAtUtc > 0L &&
            previous.crashRecordedAtUtc >= observation.timestampUtc
        ) return previous

        val sameChapter = sameSession &&
            previous.mangaId == observation.mangaId && previous.chapterId == observation.chapterId
        val reset = observation.cleanExit || cleanRender
        return observation.copy(
            consecutiveWebGpuCrashes = if (reset) 0 else previous.consecutiveWebGpuCrashes,
            lastCrashInWebGpu = !reset && sameChapter && previous.lastCrashInWebGpu,
            crashRecordedAtUtc = if (!reset && sameChapter) previous.crashRecordedAtUtc else 0L,
            unknownFields = previous.unknownFields,
        )
    }
}
