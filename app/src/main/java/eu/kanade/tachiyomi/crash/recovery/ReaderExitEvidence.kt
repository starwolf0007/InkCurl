package eu.kanade.tachiyomi.crash.recovery

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import eu.kanade.tachiyomi.crash.recovery.CrashRecoveryPolicy.ExitEvidence
import eu.kanade.tachiyomi.crash.recovery.CrashRecoveryPolicy.ExitRecord

/** Query on an IO dispatcher. Only our own main process, no external data. */
object ReaderExitEvidence {
    fun read(context: Context, snapshot: ReaderSessionSnapshot, nowUtc: Long): ExitEvidence {
        val currentPid = Process.myPid()
        if (snapshot.processId > 0 && snapshot.processId == currentPid) return ExitEvidence.SAME_PROCESS
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ExitEvidence.UNKNOWN
        val records = try {
            val manager = context.getSystemService(ActivityManager::class.java)
            manager?.getHistoricalProcessExitReasons(context.packageName, snapshot.processId.coerceAtLeast(0), 32)
                .orEmpty()
                .map {
                    ExitRecord(it.pid, it.processName, it.timestamp, mapReason(it.reason))
                }
        } catch (e: Exception) {
            Log.w("InkCurlRecovery", "Exit history unavailable: ${e.javaClass.simpleName}")
            emptyList()
        }
        return CrashRecoveryPolicy.classifyExit(snapshot, nowUtc, currentPid, context.packageName, records)
    }

    internal fun mapReason(reason: Int): ExitEvidence = when (reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        -> ExitEvidence.CRASH
        ApplicationExitInfo.REASON_USER_REQUESTED,
        ApplicationExitInfo.REASON_USER_STOPPED,
        ApplicationExitInfo.REASON_PACKAGE_UPDATED,
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
        ApplicationExitInfo.REASON_EXIT_SELF,
        -> ExitEvidence.INTENTIONAL
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_PERMISSION_CHANGE,
        ApplicationExitInfo.REASON_FREEZER,
        -> ExitEvidence.SYSTEM_INTERRUPTION
        // SIGNALED, OTHER, UNKNOWN, initialization/dependency failures and
        // future Android reasons do not establish the nature of the exit.
        else -> ExitEvidence.UNKNOWN
    }
}
