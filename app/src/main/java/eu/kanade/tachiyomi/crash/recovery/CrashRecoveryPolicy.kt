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

    /** Android `RunningAppProcessInfo.IMPORTANCE_CACHED` (background/empty process). */
    const val IMPORTANCE_CACHED: Int = 400

    enum class RecoveryAction { RESUME, RESUME_SAFE_2D }

    /**
     * Returns true when an OS-recorded process exit is intentional or routine
     * background housekeeping rather than a crash or resource kill.
     */
    fun isNonCrashExit(exit: ProcessExitSummary): Boolean = when (exit.reason) {
        ProcessExitReason.EXIT_SELF,
        ProcessExitReason.USER_REQUESTED,
        ProcessExitReason.USER_STOPPED,
        ProcessExitReason.PACKAGE_UPDATED,
        ProcessExitReason.PACKAGE_STATE_CHANGE,
        ProcessExitReason.PERMISSION_CHANGE,
        ProcessExitReason.FREEZER,
        -> true
        ProcessExitReason.OTHER -> exit.importance >= IMPORTANCE_CACHED
        ProcessExitReason.UNKNOWN,
        ProcessExitReason.SIGNALED,
        ProcessExitReason.LOW_MEMORY,
        ProcessExitReason.CRASH,
        ProcessExitReason.CRASH_NATIVE,
        ProcessExitReason.ANR,
        ProcessExitReason.INITIALIZATION_FAILURE,
        ProcessExitReason.EXCESSIVE_RESOURCE_USAGE,
        ProcessExitReason.DEPENDENCY_DIED,
        -> false
    }

    /** Show the recovery sheet only for a recent, unclean exit from a different process that was not a routine exit. */
    fun shouldOfferRecovery(
        snapshot: ReaderSessionSnapshot?,
        nowUtc: Long,
        currentProcessPid: Int = 0,
        exitSummary: ProcessExitSummary? = null,
    ): Boolean {
        if (snapshot == null || snapshot.cleanExit) return false
        if (snapshot.mangaId <= 0L || snapshot.chapterId <= 0L) return false
        if (isSameProcess(snapshot, currentProcessPid)) return false
        val age = nowUtc - snapshot.timestampUtc
        if (age !in 0..RECENT_CRASH_WINDOW_MS) return false
        if (exitSummary != null && !snapshot.lastCrashInWebGpu && isNonCrashExit(exitSummary)) return false
        return true
    }

    /**
     * True when a persisted unclean snapshot from a prior process should be
     * marked clean silently (expired past the recovery window or explained by
     * a non-crash OS exit), so stale state does not linger.
     */
    fun shouldClearStaleUncleanSnapshot(
        snapshot: ReaderSessionSnapshot?,
        nowUtc: Long,
        currentProcessPid: Int = 0,
        exitSummary: ProcessExitSummary? = null,
    ): Boolean {
        if (snapshot == null || snapshot.cleanExit) return false
        if (isSameProcess(snapshot, currentProcessPid)) return false
        val age = nowUtc - snapshot.timestampUtc
        val expired = age !in 0..RECENT_CRASH_WINDOW_MS
        val explainedNonCrash = exitSummary != null && !snapshot.lastCrashInWebGpu && isNonCrashExit(exitSummary)
        return expired || explainedNonCrash
    }

    /**
     * Maps `ReaderActivity.onPause()` state to the snapshot's `cleanExit` write:
     * `true` to mark a finishing exit clean, `false` for a normal pause, or
     * `null` to skip writing and avoid clobbering an already-queued clean exit.
     */
    fun resolvePauseCleanExit(
        isFinishing: Boolean,
        alreadyExitingCleanly: Boolean,
    ): Boolean? = when {
        isFinishing && !alreadyExitingCleanly -> true
        isFinishing || alreadyExitingCleanly -> null
        else -> false
    }

    private fun isSameProcess(snapshot: ReaderSessionSnapshot, currentProcessPid: Int): Boolean =
        snapshot.processPid > 0 && currentProcessPid > 0 && snapshot.processPid == currentProcessPid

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
