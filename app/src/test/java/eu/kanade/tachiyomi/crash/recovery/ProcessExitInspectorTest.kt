package eu.kanade.tachiyomi.crash.recovery

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Pure-JVM verification of `ApplicationExitInfo` filtering, PID matching, and reason codes. */
class ProcessExitInspectorTest {

    private val mainPkg = "app.foldchiyomi.foss.dev"

    private fun summary(
        pid: Int,
        timestampUtc: Long,
        processName: String = mainPkg,
        reason: ProcessExitReason = ProcessExitReason.USER_REQUESTED,
    ) = ProcessExitSummary(
        pid = pid,
        processName = processName,
        reason = reason,
        reasonCode = reason.code,
        status = 0,
        importance = CrashRecoveryPolicy.IMPORTANCE_CACHED,
        timestampUtc = timestampUtc,
        pssKb = 0L,
        rssKb = 500L * 1024L,
        description = null,
    )

    @Test
    fun `ignores webview sandboxed child and error_handler processes`() {
        val snapshot = ReaderSessionSnapshot(
            mangaId = 1L,
            chapterId = 2L,
            cleanExit = false,
            timestampUtc = 1_000_000L,
            processPid = 3614,
        )
        val exits = listOf(
            summary(
                pid = 3614,
                timestampUtc = 1_002_000L,
                processName = "com.google.android.webview:sandboxed_process1:3614_0",
                reason = ProcessExitReason.LOW_MEMORY,
            ),
            summary(
                pid = 3614,
                timestampUtc = 1_002_000L,
                processName = "$mainPkg:error_handler",
                reason = ProcessExitReason.CRASH,
            ),
        )

        ProcessExitInspector.selectMatchingExit(exits, snapshot, mainPkg) shouldBe null
    }

    @Test
    fun `matches exact processPid when available`() {
        val snapshot = ReaderSessionSnapshot(
            mangaId = 1L,
            chapterId = 2L,
            cleanExit = false,
            timestampUtc = 1_000_000L,
            processPid = 3614,
        )
        val olderSamePid = summary(pid = 3614, timestampUtc = 900_000L, reason = ProcessExitReason.OTHER)
        val otherPidCloser = summary(pid = 9999, timestampUtc = 1_000_500L, reason = ProcessExitReason.CRASH)
        val matchingPid = summary(pid = 3614, timestampUtc = 1_002_311L, reason = ProcessExitReason.USER_REQUESTED)

        ProcessExitInspector.selectMatchingExit(
            listOf(olderSamePid, otherPidCloser, matchingPid),
            snapshot,
            mainPkg,
        ) shouldBe matchingPid
    }

    @Test
    fun `legacy snapshot without processPid matches closest exit within window`() {
        val snapshot = ReaderSessionSnapshot(
            mangaId = 1L,
            chapterId = 2L,
            cleanExit = false,
            timestampUtc = 1_000_000L,
            processPid = 0,
        )
        val tooEarly = summary(pid = 1, timestampUtc = 1_000_000L - 10_000L)
        val closer = summary(pid = 2, timestampUtc = 1_002_000L, reason = ProcessExitReason.USER_REQUESTED)
        val farther = summary(pid = 3, timestampUtc = 1_050_000L, reason = ProcessExitReason.EXCESSIVE_RESOURCE_USAGE)
        val tooLate = summary(
            pid = 4,
            timestampUtc = 1_000_000L + CrashRecoveryPolicy.RECENT_CRASH_WINDOW_MS + 1_000L,
        )

        ProcessExitInspector.selectMatchingExit(
            listOf(tooEarly, closer, farther, tooLate),
            snapshot,
            mainPkg,
        ) shouldBe closer
    }

    @Test
    fun `reason codes 0 through 16 map cleanly and unknown codes fall back to UNKNOWN`() {
        for (code in 0..16) {
            ProcessExitReason.fromCode(code).code shouldBe code
        }
        ProcessExitReason.fromCode(99) shouldBe ProcessExitReason.UNKNOWN
        ProcessExitReason.fromCode(-1) shouldBe ProcessExitReason.UNKNOWN
    }
}
