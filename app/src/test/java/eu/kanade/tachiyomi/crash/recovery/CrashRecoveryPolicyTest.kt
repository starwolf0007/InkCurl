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
    fun `recent paused reader snapshot alone is not evidence of a crash`() {
        // Recents task removal: ReaderActivity.onPause persists false, and Android
        // can kill the process without calling finish or the exception handler.
        val now = 1_000_000L + 2_000L
        CrashRecoveryPolicy.shouldOfferRecovery(snapshot(), now) shouldBe false
    }

    @Test
    fun `classic renderer interrupted session alone is not a crash either`() {
        CrashRecoveryPolicy.shouldOfferRecovery(
            snapshot().copy(viewerMode = "LEFT_TO_RIGHT/CLASSIC"),
            1_002_000L,
        ) shouldBe false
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
}
