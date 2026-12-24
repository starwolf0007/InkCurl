package eu.kanade.tachiyomi.crash.recovery

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlin.math.abs

/**
 * Pure-Kotlin mirror of Android `ApplicationExitInfo` reason codes (0..16),
 * so exit classification and report rendering are directly JVM-testable.
 */
enum class ProcessExitReason(val code: Int) {
    UNKNOWN(0),
    EXIT_SELF(1),
    SIGNALED(2),
    LOW_MEMORY(3),
    CRASH(4),
    CRASH_NATIVE(5),
    ANR(6),
    INITIALIZATION_FAILURE(7),
    PERMISSION_CHANGE(8),
    EXCESSIVE_RESOURCE_USAGE(9),
    USER_REQUESTED(10),
    USER_STOPPED(11),
    DEPENDENCY_DIED(12),
    OTHER(13),
    FREEZER(14),
    PACKAGE_STATE_CHANGE(15),
    PACKAGE_UPDATED(16),
    ;

    companion object {
        fun fromCode(code: Int): ProcessExitReason =
            entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Snapshot of one OS-recorded process exit (`ApplicationExitInfo`). */
data class ProcessExitSummary(
    val pid: Int,
    val processName: String,
    val reason: ProcessExitReason,
    val reasonCode: Int,
    val status: Int,
    val importance: Int,
    val timestampUtc: Long,
    val pssKb: Long,
    val rssKb: Long,
    val description: String?,
)

/**
 * Queries and matches Android `ApplicationExitInfo` records (API 30+) against
 * a [ReaderSessionSnapshot] so cold-start recovery can tell a real crash or
 * OS kill apart from a Recents swipe-away, package update, or empty-proc trim.
 */
object ProcessExitInspector {

    const val MAX_HISTORY_REASONS = 16
    const val PID_MATCH_PRE_TOLERANCE_MS = 30_000L
    const val LEGACY_MATCH_PRE_TOLERANCE_MS = 5_000L

    /**
     * Pure JVM-testable matcher over historical exits.
     *
     * Only entries whose [ProcessExitSummary.processName] equals
     * [mainProcessName] are considered, ignoring WebView sandboxed child
     * processes and `:error_handler`.
     */
    fun selectMatchingExit(
        exits: List<ProcessExitSummary>,
        snapshot: ReaderSessionSnapshot,
        mainProcessName: String,
        windowMs: Long = CrashRecoveryPolicy.RECENT_CRASH_WINDOW_MS,
    ): ProcessExitSummary? {
        val mainExits = exits.filter { it.processName == mainProcessName }
        if (mainExits.isEmpty()) return null

        if (snapshot.processPid > 0) {
            return mainExits
                .filter {
                    it.pid == snapshot.processPid &&
                        it.timestampUtc >= snapshot.timestampUtc - PID_MATCH_PRE_TOLERANCE_MS
                }
                .maxByOrNull { it.timestampUtc }
        }

        val start = snapshot.timestampUtc - LEGACY_MATCH_PRE_TOLERANCE_MS
        val end = snapshot.timestampUtc + windowMs
        return mainExits
            .filter { it.timestampUtc in start..end }
            .minByOrNull { abs(it.timestampUtc - snapshot.timestampUtc) }
    }

    /** Android entry point; returns `null` below API 30 or if the platform call fails. */
    fun findMatchingExit(
        context: Context,
        snapshot: ReaderSessionSnapshot,
    ): ProcessExitSummary? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val history = try {
            context.getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(context.packageName, 0, MAX_HISTORY_REASONS)
        } catch (_: Exception) {
            null
        } ?: return null

        val summaries = history.map { info ->
            ProcessExitSummary(
                pid = info.pid,
                processName = info.processName,
                reason = ProcessExitReason.fromCode(info.reason),
                reasonCode = info.reason,
                status = info.status,
                importance = info.importance,
                timestampUtc = info.timestamp,
                pssKb = info.pss,
                rssKb = info.rss,
                description = info.description,
            )
        }
        return selectMatchingExit(
            exits = summaries,
            snapshot = snapshot,
            mainProcessName = context.packageName,
        )
    }
}
