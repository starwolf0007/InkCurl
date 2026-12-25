package eu.kanade.tachiyomi.crash.recovery

import eu.kanade.tachiyomi.crash.recovery.CrashRecoveryPolicy.ExitEvidence
import eu.kanade.tachiyomi.crash.recovery.CrashRecoveryPolicy.ExitRecord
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
    fun `recovery is offered only for a recent confirmed crash with a resume target`() {
        val now = 1_000_000L + 5 * 60 * 1000L
        CrashRecoveryPolicy.shouldOfferRecovery(snapshot(), now, ExitEvidence.CRASH) shouldBe true

        // Older than the 10-minute window: history, not an offer.
        CrashRecoveryPolicy.shouldOfferRecovery(
            snapshot(),
            1_000_000L + CrashRecoveryPolicy.RECENT_CRASH_WINDOW_MS + 1,
            ExitEvidence.CRASH,
        ) shouldBe false

        // Clean exit: nothing to recover.
        CrashRecoveryPolicy.shouldOfferRecovery(snapshot(cleanExit = true), now, ExitEvidence.CRASH) shouldBe false

        // No snapshot at all.
        CrashRecoveryPolicy.shouldOfferRecovery(null, now, ExitEvidence.CRASH) shouldBe false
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
    fun `intentional and resource terminations never trigger a crash sheet`() {
        val saved = snapshot().copy(crashRecordedAtUtc = 1_000_000L)
        val now = 1_002_000L
        CrashRecoveryPolicy.shouldOfferRecovery(saved, now, ExitEvidence.INTENTIONAL) shouldBe false
        CrashRecoveryPolicy.shouldOfferRecovery(saved, now, ExitEvidence.SYSTEM_INTERRUPTION) shouldBe false
    }

    @Test
    fun `explicit recent crash marker is recovery evidence when exit history is absent`() {
        val now = 1_002_000L
        val saved = snapshot().copy(crashRecordedAtUtc = 1_000_000L)
        CrashRecoveryPolicy.shouldOfferRecovery(saved, now) shouldBe true
        CrashRecoveryPolicy.shouldOfferRecovery(saved, now, ExitEvidence.SAME_PROCESS) shouldBe true
        CrashRecoveryPolicy.shouldOfferRecovery(saved.copy(cleanExit = true), now) shouldBe false
        CrashRecoveryPolicy.shouldOfferRecovery(saved.copy(crashRecordedAtUtc = 1L), 2_000_000L) shouldBe false
    }

    @Test
    fun `exit history ignores stale wrong process and wrong pid records`() {
        val saved = snapshot().copy(processId = 7775)
        val records = listOf(
            ExitRecord(7775, "app:worker", 1_001_000L, ExitEvidence.CRASH),
            ExitRecord(7775, "app", 999_999L, ExitEvidence.CRASH),
            ExitRecord(3333, "app", 1_001_000L, ExitEvidence.CRASH),
            ExitRecord(7775, "app", 1_003_000L, ExitEvidence.CRASH),
            ExitRecord(9999, "app", 1_001_000L, ExitEvidence.CRASH),
        )
        CrashRecoveryPolicy.classifyExit(saved, 1_002_000L, 9999, "app", records) shouldBe ExitEvidence.UNKNOWN
        CrashRecoveryPolicy.classifyExit(saved, 1_002_000L, 7775, "app", records) shouldBe ExitEvidence.SAME_PROCESS
        val matching = records + ExitRecord(7775, "app", 1_001_100L, ExitEvidence.CRASH)
        CrashRecoveryPolicy.classifyExit(saved, 1_002_000L, 9999, "app", matching) shouldBe ExitEvidence.CRASH
        val intentional = matching + ExitRecord(7775, "app", 1_001_200L, ExitEvidence.INTENTIONAL)
        CrashRecoveryPolicy.classifyExit(saved, 1_002_000L, 9999, "app", intentional) shouldBe ExitEvidence.INTENTIONAL
    }

    @Test
    fun `legacy snapshots retain unknown fields and correlate only recent main process exits`() {
        val legacy = ReaderSessionSnapshotCodec.decode(
            """{"mangaId":42,"chapterId":7,"cleanExit":false,"timestampUtc":1000000,"futureField":"keep"}""",
        ) as ReaderSessionSnapshotCodec.ParseResult.Ok
        legacy.snapshot.processId shouldBe 0
        legacy.snapshot.crashRecordedAtUtc shouldBe 0L
        CrashRecoveryPolicy.shouldOfferRecovery(legacy.snapshot, 1_002_000L) shouldBe false
        CrashRecoveryPolicy.classifyExit(
            legacy.snapshot, 1_002_000L, 9999, "app",
            listOf(ExitRecord(7775, "app", 1_001_000L, ExitEvidence.INTENTIONAL)),
        ) shouldBe ExitEvidence.INTENTIONAL
        val roundTrip = ReaderSessionSnapshotCodec.decode(
            ReaderSessionSnapshotCodec.encode(legacy.snapshot.copy(processId = 7775, crashRecordedAtUtc = 1_000_000L)),
        ) as ReaderSessionSnapshotCodec.ParseResult.Ok
        roundTrip.snapshot.processId shouldBe 7775
        roundTrip.snapshot.crashRecordedAtUtc shouldBe 1_000_000L
        roundTrip.snapshot.unknownFields shouldBe legacy.snapshot.unknownFields
    }

    @Test
    fun `android exit reasons distinguish real failures and resource kills`() {
        ReaderExitEvidence.mapReason(android.app.ApplicationExitInfo.REASON_USER_REQUESTED) shouldBe ExitEvidence.INTENTIONAL
        ReaderExitEvidence.mapReason(android.app.ApplicationExitInfo.REASON_PACKAGE_UPDATED) shouldBe ExitEvidence.INTENTIONAL
        ReaderExitEvidence.mapReason(android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE) shouldBe ExitEvidence.SYSTEM_INTERRUPTION
        ReaderExitEvidence.mapReason(android.app.ApplicationExitInfo.REASON_CRASH) shouldBe ExitEvidence.CRASH
        ReaderExitEvidence.mapReason(android.app.ApplicationExitInfo.REASON_CRASH_NATIVE) shouldBe ExitEvidence.CRASH
        ReaderExitEvidence.mapReason(android.app.ApplicationExitInfo.REASON_ANR) shouldBe ExitEvidence.CRASH
    }

    @Test
    fun `ambiguous android exit reasons defer to an explicit crash marker`() {
        val now = 1_002_000L
        val saved = snapshot().copy(crashRecordedAtUtc = 1_000_000L)
        val ambiguous = listOf(
            android.app.ApplicationExitInfo.REASON_SIGNALED,
            android.app.ApplicationExitInfo.REASON_OTHER,
            android.app.ApplicationExitInfo.REASON_UNKNOWN,
            android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED,
            999,
        )
        for (reason in ambiguous) {
            val evidence = ReaderExitEvidence.mapReason(reason)
            evidence shouldBe ExitEvidence.UNKNOWN
            CrashRecoveryPolicy.shouldOfferRecovery(saved, now, evidence) shouldBe true
            CrashRecoveryPolicy.shouldOfferRecovery(saved.copy(crashRecordedAtUtc = 0L), now, evidence) shouldBe false
        }
        CrashRecoveryPolicy.shouldOfferRecovery(saved, now, ExitEvidence.SYSTEM_INTERRUPTION) shouldBe false
        CrashRecoveryPolicy.shouldOfferRecovery(saved, now, ExitEvidence.INTENTIONAL) shouldBe false
    }

    @Test
    fun `unrelated app crashes cannot reopen a completed reader`() {
        val completed = snapshot(cleanExit = true).copy(processId = 7775)
        CrashRecoveryPolicy.recordCrash(completed, 7775, 1_002_000L, true) shouldBe completed
        val active = completed.copy(cleanExit = false)
        CrashRecoveryPolicy.recordCrash(active, 9999, 1_002_000L, true) shouldBe active
        val crashed = CrashRecoveryPolicy.recordCrash(active, 7775, 1_002_000L, true)
        crashed.crashRecordedAtUtc shouldBe 1_002_000L
        crashed.consecutiveWebGpuCrashes shouldBe 1
        crashed.lastCrashInWebGpu shouldBe true
        CrashRecoveryPolicy.shouldOfferRecovery(crashed, 1_003_000L) shouldBe true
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
