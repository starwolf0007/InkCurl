package eu.kanade.tachiyomi.crash.recovery

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ReaderSnapshotTransitionTest {

    private val active = ReaderSessionSnapshot(
        mangaId = 4L,
        chapterId = 7L,
        processId = 123,
        readerSessionId = 10L,
        readerProcessToken = "process-a",
        cleanExit = false,
        timestampUtc = 1000L,
    )

    @Test
    fun `new chapter in same process cannot inherit explicit crash evidence`() {
        val crashed = CrashRecoveryPolicy.recordCrash(active, 123, 1010L, true)
        val next = ReaderSnapshotTransition.apply(crashed, active.copy(chapterId = 8L, timestampUtc = 1020L))
        next.chapterId shouldBe 8L
        next.crashRecordedAtUtc shouldBe 0L
        next.lastCrashInWebGpu shouldBe false
        next.consecutiveWebGpuCrashes shouldBe 1
        CrashRecoveryPolicy.shouldOfferRecovery(next, 1030L) shouldBe false
    }

    @Test
    fun `reopening same chapter in same process starts a new session`() {
        val crashed = CrashRecoveryPolicy.recordCrash(active, 123, 1010L, true)
        val next = ReaderSnapshotTransition.apply(crashed, active.copy(readerSessionId = 11L, timestampUtc = 1010L))
        next.readerSessionId shouldBe 11L
        next.crashRecordedAtUtc shouldBe 0L
        CrashRecoveryPolicy.shouldOfferRecovery(next, 1030L) shouldBe false
    }

    @Test
    fun `queued pause cannot reopen completed reader including equal timestamps`() {
        val complete = ReaderSnapshotTransition.apply(active, active.copy(cleanExit = true, timestampUtc = 1010L))
        ReaderSnapshotTransition.apply(complete, active.copy(timestampUtc = 1009L)) shouldBe complete
        ReaderSnapshotTransition.apply(complete, active.copy(timestampUtc = 1010L)) shouldBe complete
        ReaderSnapshotTransition.apply(complete, active.copy(timestampUtc = 1011L)) shouldBe complete
    }

    @Test
    fun `queued pause and clean render cannot erase newer crash evidence`() {
        val crashed = CrashRecoveryPolicy.recordCrash(active, 123, 1010L, true)
        ReaderSnapshotTransition.apply(crashed, active.copy(timestampUtc = 1009L)) shouldBe crashed
        ReaderSnapshotTransition.apply(crashed, active.copy(timestampUtc = 1010L), cleanRender = true) shouldBe crashed
        val clean = ReaderSnapshotTransition.apply(crashed, active.copy(timestampUtc = 1011L), cleanRender = true)
        clean.crashRecordedAtUtc shouldBe 0L
        clean.consecutiveWebGpuCrashes shouldBe 0
    }

    @Test
    fun `older activity cannot overwrite newer session even at later timestamp`() {
        val next = ReaderSnapshotTransition.apply(active, active.copy(readerSessionId = 11L))
        ReaderSnapshotTransition.apply(next, active.copy(timestampUtc = 1010L)) shouldBe next
        ReaderSnapshotTransition.apply(next, active.copy(cleanExit = true, timestampUtc = 1010L)) shouldBe next
    }

    @Test
    fun `reused pid cannot carry evidence or reject a fresh process session`() {
        val crashed = CrashRecoveryPolicy.recordCrash(active, 123, 1010L, true)
        CrashRecoveryPolicy.recordCrash(active, 123, 1010L, true, "process-b") shouldBe active
        val next = ReaderSnapshotTransition.apply(
            crashed,
            active.copy(readerSessionId = 1L, readerProcessToken = "process-b", timestampUtc = 1020L),
        )
        next.readerProcessToken shouldBe "process-b"
        next.crashRecordedAtUtc shouldBe 0L
        next.readerSessionId shouldBe 1L
    }

    @Test
    fun `session identity round trips and legacy defaults remain neutral`() {
        val saved = ReaderSessionSnapshotCodec.decode(
            ReaderSessionSnapshotCodec.encode(active),
        ) as ReaderSessionSnapshotCodec.ParseResult.Ok
        saved.snapshot shouldBe active
        val legacy = ReaderSessionSnapshotCodec.decode(
            """{"mangaId":4,"chapterId":7}""",
        ) as ReaderSessionSnapshotCodec.ParseResult.Ok
        legacy.snapshot.readerSessionId shouldBe 0L
        legacy.snapshot.readerProcessToken shouldBe ""
    }
}
