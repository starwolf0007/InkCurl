package eu.kanade.tachiyomi.crash.recovery

/**
 * Pure decision logic for crash recovery (Extension Track, Priority Anchor 1).
 *
 * Kept free of Android and file IO so the crash-loop guard is directly
 * JVM-testable: after [SAFE_MODE_CRASH_THRESHOLD] consecutive WebGPU crashes
 * the default recovery action becomes Safe 2D Mode, and a clean render /
 * clean session resets the counter so a fixed driver (or a one-off) does
 * not leave the reader stuck in the fallback viewer.
 */
object CrashRecoveryPolicy {

    /** A crash older than this is history, not a recovery offer. */
    const val RECENT_CRASH_WINDOW_MS: Long = 10 * 60 * 1000L

    /** Consecutive WebGPU crashes at/above which Safe 2D becomes the default. */
    const val SAFE_MODE_CRASH_THRESHOLD: Int = 2

    enum class RecoveryAction { RESUME, RESUME_SAFE_2D }

    enum class ExitEvidence { UNKNOWN, SAME_PROCESS, INTENTIONAL, SYSTEM_INTERRUPTION, CRASH }

    data class ExitRecord(
        val processId: Int,
        val processName: String,
        val timestampUtc: Long,
        val evidence: ExitEvidence,
    )

    /** Correlate only the old reader's actual process and a subsequent exit.
     * Legacy snapshots without a PID can use a recent main-process exit.
     */
    fun classifyExit(
        snapshot: ReaderSessionSnapshot,
        nowUtc: Long,
        currentPid: Int,
        mainProcessName: String,
        records: List<ExitRecord>,
    ): ExitEvidence {
        if (snapshot.processId > 0 && snapshot.processId == currentPid) return ExitEvidence.SAME_PROCESS
        return records.asSequence()
            .filter { it.processName == mainProcessName && it.processId != currentPid }
            .filter { snapshot.processId <= 0 || it.processId == snapshot.processId }
            .filter { it.timestampUtc in snapshot.timestampUtc..nowUtc }
            .maxByOrNull { it.timestampUtc }
            ?.evidence ?: ExitEvidence.UNKNOWN
    }

    /**
     * A live/paused snapshot is a resume position, not crash evidence.
     * Confirmed intentional or system exits override a marker; a confirmed
     * crash is sufficient; ambiguous/missing evidence requires a fresh marker.
     */
    fun shouldOfferRecovery(
        snapshot: ReaderSessionSnapshot?,
        nowUtc: Long,
        evidence: ExitEvidence = ExitEvidence.UNKNOWN,
    ): Boolean {
        if (snapshot == null || snapshot.cleanExit) return false
        if (snapshot.mangaId <= 0L || snapshot.chapterId <= 0L) return false
        val age = nowUtc - snapshot.timestampUtc
        if (age !in 0..RECENT_CRASH_WINDOW_MS) return false
        return when (evidence) {
            ExitEvidence.INTENTIONAL, ExitEvidence.SYSTEM_INTERRUPTION -> false
            ExitEvidence.CRASH -> true
            ExitEvidence.UNKNOWN, ExitEvidence.SAME_PROCESS ->
                snapshot.crashRecordedAtUtc > 0L &&
                    snapshot.crashRecordedAtUtc <= snapshot.timestampUtc &&
                    nowUtc - snapshot.crashRecordedAtUtc in 0..RECENT_CRASH_WINDOW_MS
        }
    }

    /**
     * Safe 2D is highlighted when the crash loop guard has tripped: enough
     * consecutive WebGPU crashes, or this crash itself originated in the
     * WebGPU viewer (per the spec's verification gate wording).
     */
    fun shouldHighlightSafeMode(snapshot: ReaderSessionSnapshot): Boolean =
        snapshot.consecutiveWebGpuCrashes >= SAFE_MODE_CRASH_THRESHOLD || snapshot.lastCrashInWebGpu

    fun defaultAction(snapshot: ReaderSessionSnapshot): RecoveryAction =
        if (shouldHighlightSafeMode(snapshot)) RecoveryAction.RESUME_SAFE_2D else RecoveryAction.RESUME

    /**
     * The crash-loop counter transition:
     * - a clean render/session resets it to 0;
     * - a WebGPU-attributed crash increments it;
     * - any other crash leaves it unchanged (an unrelated crash must neither
     *   trip nor clear the WebGPU guard).
     */
    fun nextConsecutiveWebGpuCrashes(
        previous: Int,
        crashedInWebGpu: Boolean,
        cleanRenderOrExit: Boolean,
    ): Int = when {
        cleanRenderOrExit -> 0
        crashedInWebGpu -> previous + 1
        else -> previous
    }

    /** Never turn a completed or unrelated reader session into a crash resume target. */
    fun recordCrash(
        snapshot: ReaderSessionSnapshot,
        processId: Int,
        nowUtc: Long,
        inWebGpu: Boolean,
        processToken: String? = null,
    ): ReaderSessionSnapshot {
        if (snapshot.cleanExit || snapshot.processId != processId) return snapshot
        if (processToken != null && snapshot.readerProcessToken != processToken) return snapshot
        return snapshot.copy(
            cleanExit = false,
            crashRecordedAtUtc = nowUtc,
            consecutiveWebGpuCrashes = nextConsecutiveWebGpuCrashes(
                previous = snapshot.consecutiveWebGpuCrashes,
                crashedInWebGpu = inWebGpu,
                cleanRenderOrExit = false,
            ),
            lastCrashInWebGpu = inWebGpu,
            timestampUtc = nowUtc,
        )
    }

    /** Heuristic attribution: the dying thread or any stack frame names the WebGPU stack. */
    fun isWebGpuCrash(threadName: String?, throwable: Throwable?): Boolean {
        if (threadName != null && threadName.contains("webgpu", ignoreCase = true)) return true
        var cause: Throwable? = throwable
        while (cause != null) {
            if (cause.stackTrace.any { frame ->
                    frame.className.contains("webgpu", ignoreCase = true) ||
                        frame.className.contains("WebGpu", ignoreCase = false)
                }
            ) {
                return true
            }
            cause = cause.cause
        }
        return false
    }
}
