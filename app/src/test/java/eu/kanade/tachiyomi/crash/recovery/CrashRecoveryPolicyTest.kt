package eu.kanade.tachiyomi.crash.recovery

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * The crash-loop guard (Anchor 1 verification gate 2): Safe 2D Mode becomes
 * the default after 2 consecutive WebGPU crashes (or when the crash itself
 * originated in the WebGPU viewer), and a clean render/session resets it.
 */
class CrashRecoveryPolicyTest {

    private fun snapshot(
        consecutive: Int = 0,
        lastCrashInWebGpu: Boolean = false,
        cleanExit: Boolean = false,
        timestampUtc: Long = 1_000_000L,
    ) = ReaderSessionSnapshot(
        mangaId = 42L,
        chapterId = 7L,
        pageIndex = 3,
        viewerMode = "LEFT_TO_RIGHT/WEBGPU",
        postureBucket = ReaderPostureBucket.INNER_SQUARE,
        cleanExit = cleanExit,
        consecutiveWebGpuCrashes = consecutive,
        timestampUtc = timestampUtc,
        lastCrashInWebGpu = lastCrashInWebGpu,
    )

    @Test
    fun `safe mode is the default after 2 consecutive webgpu crashes`() {
        var count = 0
        count = CrashRecoveryPolicy.nextConsecutiveWebGpuCrashes(count, crashedInWebGpu = true, cleanRenderOrExit = false)
        count shouldBe 1
        count = CrashRecoveryPolicy.nextConsecutiveWebGpuCrashes(count, crashedInWebGpu = true, cleanRenderOrExit = false)
        count shouldBe 2

        val snap = snapshot(consecutive = count, lastCrashInWebGpu = true)
        CrashRecoveryPolicy.shouldHighlightSafeMode(snap) shouldBe true
        CrashRecoveryPolicy.defaultAction(snap) shouldBe CrashRecoveryPolicy.RecoveryAction.RESUME_SAFE_2D
    }

    @Test
    fun `a crash originating in the webgpu viewer highlights safe mode`() {
        val snap = snapshot(consecutive = 1, lastCrashInWebGpu = true)
        CrashRecoveryPolicy.shouldHighlightSafeMode(snap) shouldBe true
    }

    @Test
    fun `plain resume is the default below the threshold without a webgpu crash`() {
        val snap = snapshot(consecutive = 1, lastCrashInWebGpu = false)
        CrashRecoveryPolicy.shouldHighlightSafeMode(snap) shouldBe false
        CrashRecoveryPolicy.defaultAction(snap) shouldBe CrashRecoveryPolicy.RecoveryAction.RESUME

        val noCrashes = snapshot(consecutive = 0, lastCrashInWebGpu = false)
        CrashRecoveryPolicy.defaultAction(noCrashes) shouldBe CrashRecoveryPolicy.RecoveryAction.RESUME
    }

    @Test
    fun `a clean render or clean session resets the crash-loop counter`() {
        val reset = CrashRecoveryPolicy.nextConsecutiveWebGpuCrashes(
            previous = 2,
            crashedInWebGpu = false,
            cleanRenderOrExit = true,
        )
        reset shouldBe 0

        val snap = snapshot(consecutive = reset, lastCrashInWebGpu = false)
        CrashRecoveryPolicy.defaultAction(snap) shouldBe CrashRecoveryPolicy.RecoveryAction.RESUME
    }

    @Test
    fun `an unrelated crash neither trips nor clears the webgpu counter`() {
        CrashRecoveryPolicy.nextConsecutiveWebGpuCrashes(
            previous = 1,
            crashedInWebGpu = false,
            cleanRenderOrExit = false,
        ) shouldBe 1
    }

    @Test
    fun `recovery is offered only for a recent unclean exit with a resume target`() {
        val now = 1_000_000L + 5 * 60 * 1000L
        CrashRecoveryPolicy.shouldOfferRecovery(snapshot(), now) shouldBe true

        // Older than the 10-minute window: history, not an offer.
        CrashRecoveryPolicy.shouldOfferRecovery(
            snapshot(),
            1_000_000L + CrashRecoveryPolicy.RECENT_CRASH_WINDOW_MS + 1,
        ) shouldBe false

        // Clean exit: nothing to recover.
        CrashRecoveryPolicy.shouldOfferRecovery(snapshot(cleanExit = true), now) shouldBe false

        // No snapshot at all.
        CrashRecoveryPolicy.shouldOfferRecovery(null, now) shouldBe false
    }

    @Test
    fun `webgpu attribution follows stack frames and thread names`() {
        val webGpuCrash = RuntimeException("boom").apply {
            stackTrace = arrayOf(
                StackTraceElement(
                    "ca.mpreg.webgpuviewer.renderer.WebGpuRenderer",
                    "render",
                    "WebGpuRenderer.kt",
                    10,
                ),
            )
        }
        CrashRecoveryPolicy.isWebGpuCrash("main", webGpuCrash) shouldBe true
        CrashRecoveryPolicy.isWebGpuCrash("WebGPU-Render-Thread", RuntimeException("x")) shouldBe true
        CrashRecoveryPolicy.isWebGpuCrash("main", RuntimeException("plain")) shouldBe false
        CrashRecoveryPolicy.isWebGpuCrash(null, null) shouldBe false
    }

    private fun exit(
        reason: ProcessExitReason,
        importance: Int = CrashRecoveryPolicy.IMPORTANCE_CACHED,
        pid: Int = 100,
    ) = ProcessExitSummary(
        pid = pid,
        processName = "app.foldchiyomi.foss.dev",
        reason = reason,
        reasonCode = reason.code,
        status = 0,
        importance = importance,
        timestampUtc = 1_002_000L,
        pssKb = 0L,
        rssKb = 512L * 1024L,
        description = reason.name.lowercase(),
    )

    @Test
    fun `same-process unclean snapshot does not trigger recovery or stale clearing`() {
        val now = 1_000_000L + 5_000L
        val sameProcess = snapshot().copy(processPid = 20610)

        CrashRecoveryPolicy.shouldOfferRecovery(sameProcess, now, currentProcessPid = 20610) shouldBe false
        CrashRecoveryPolicy.shouldClearStaleUncleanSnapshot(sameProcess, now, currentProcessPid = 20610) shouldBe false
        // Different process PID still triggers recovery.
        CrashRecoveryPolicy.shouldOfferRecovery(sameProcess, now, currentProcessPid = 20611) shouldBe true
    }

    @Test
    fun `non-crash OS exits suppress recovery and schedule stale clearing`() {
        val now = 1_000_000L + 5_000L
        val snap = snapshot().copy(processPid = 3614)
        val nonCrashReasons = listOf(
            exit(ProcessExitReason.EXIT_SELF),
            exit(ProcessExitReason.USER_REQUESTED),
            exit(ProcessExitReason.USER_STOPPED),
            exit(ProcessExitReason.PACKAGE_UPDATED),
            exit(ProcessExitReason.PACKAGE_STATE_CHANGE),
            exit(ProcessExitReason.PERMISSION_CHANGE),
            exit(ProcessExitReason.FREEZER),
            exit(ProcessExitReason.OTHER, importance = CrashRecoveryPolicy.IMPORTANCE_CACHED),
        )

        for (summary in nonCrashReasons) {
            CrashRecoveryPolicy.isNonCrashExit(summary) shouldBe true
            CrashRecoveryPolicy.shouldOfferRecovery(snap, now, currentProcessPid = 9999, exitSummary = summary) shouldBe false
            CrashRecoveryPolicy.shouldClearStaleUncleanSnapshot(snap, now, currentProcessPid = 9999, exitSummary = summary) shouldBe true
        }
    }

    @Test
    fun `real crash and resource kills keep offering recovery`() {
        val now = 1_000_000L + 5_000L
        val snap = snapshot().copy(processPid = 7775)
        val realKillReasons = listOf(
            exit(ProcessExitReason.UNKNOWN),
            exit(ProcessExitReason.SIGNALED),
            exit(ProcessExitReason.LOW_MEMORY),
            exit(ProcessExitReason.CRASH),
            exit(ProcessExitReason.CRASH_NATIVE),
            exit(ProcessExitReason.ANR),
            exit(ProcessExitReason.INITIALIZATION_FAILURE),
            exit(ProcessExitReason.EXCESSIVE_RESOURCE_USAGE),
            exit(ProcessExitReason.DEPENDENCY_DIED),
            exit(ProcessExitReason.OTHER, importance = 100),
        )

        for (summary in realKillReasons) {
            CrashRecoveryPolicy.isNonCrashExit(summary) shouldBe false
            CrashRecoveryPolicy.shouldOfferRecovery(snap, now, currentProcessPid = 9999, exitSummary = summary) shouldBe true
            CrashRecoveryPolicy.shouldClearStaleUncleanSnapshot(snap, now, currentProcessPid = 9999, exitSummary = summary) shouldBe false
        }
    }

    @Test
    fun `lastCrashInWebGpu still offers recovery even if user later swiped the task away`() {
        val now = 1_000_000L + 5_000L
        val webGpuSnap = snapshot(consecutive = 1, lastCrashInWebGpu = true).copy(processPid = 3614)
        val swipeAway = exit(ProcessExitReason.USER_REQUESTED, pid = 3614)

        CrashRecoveryPolicy.shouldOfferRecovery(webGpuSnap, now, currentProcessPid = 9999, exitSummary = swipeAway) shouldBe true
        CrashRecoveryPolicy.shouldClearStaleUncleanSnapshot(webGpuSnap, now, currentProcessPid = 9999, exitSummary = swipeAway) shouldBe false
    }

    @Test
    fun `resolvePauseCleanExit preserves clean exits and marks finishing pauses clean`() {
        CrashRecoveryPolicy.resolvePauseCleanExit(isFinishing = false, alreadyExitingCleanly = false) shouldBe false
        CrashRecoveryPolicy.resolvePauseCleanExit(isFinishing = true, alreadyExitingCleanly = false) shouldBe true
        CrashRecoveryPolicy.resolvePauseCleanExit(isFinishing = true, alreadyExitingCleanly = true) shouldBe null
        CrashRecoveryPolicy.resolvePauseCleanExit(isFinishing = false, alreadyExitingCleanly = true) shouldBe null
    }

    @Test
    fun `expired unclean snapshot from another process is cleared silently`() {
        val expiredNow = 1_000_000L + CrashRecoveryPolicy.RECENT_CRASH_WINDOW_MS + 1
        val snap = snapshot().copy(processPid = 111)

        CrashRecoveryPolicy.shouldOfferRecovery(snap, expiredNow, currentProcessPid = 222) shouldBe false
        CrashRecoveryPolicy.shouldClearStaleUncleanSnapshot(snap, expiredNow, currentProcessPid = 222) shouldBe true
    }
}
