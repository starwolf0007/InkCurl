package eu.kanade.tachiyomi.crash.recovery

import ca.mpreg.webgpuviewer.diagnostics.WebGpuDiagnosticRingBuffer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Crash reports: retention of the latest 5, and the Markdown export shape. */
class CrashReportWriterTest {

    @Test
    fun `only the latest five crash reports are retained`(@TempDir dir: File) {
        val writer = CrashReportWriter(dir)
        repeat(7) { i ->
            writer.writeCrashReport(
                epochMs = 1_000L + i,
                threadName = "main",
                throwable = RuntimeException("crash-$i"),
                snapshot = null,
                ringEntries = emptyList(),
            )
        }

        val files = writer.reportFiles()
        files.size shouldBe CrashReportWriter.MAX_REPORTS
        files.first().name shouldBe "crash_1002.json"
        files.last().name shouldBe "crash_1006.json"
    }

    @Test
    fun `markdown export carries snapshot, exception and ring buffer`() {
        val writer = CrashReportWriter(File("unused"))
        val snapshot = ReaderSessionSnapshot(
            mangaId = 9L,
            chapterId = 3L,
            pageIndex = 4,
            viewerMode = "VERTICAL/WEBGPU",
            postureBucket = ReaderPostureBucket.TABLET_WIDE,
            cleanExit = false,
            consecutiveWebGpuCrashes = 2,
            timestampUtc = 2_000L,
            lastCrashInWebGpu = true,
        )
        val report = writer.buildReport(
            epochMs = 2_000L,
            threadName = "WebGPU-Render-Thread",
            throwable = RuntimeException("device lost"),
            snapshot = snapshot,
            ringEntries = listOf(
                WebGpuDiagnosticRingBuffer.Entry(
                    monotonicMs = 55L,
                    category = WebGpuDiagnosticRingBuffer.Category.WRITE_BUFFER,
                    label = "tile-uniform",
                    message = "Queue.WriteBuffer label seen",
                ),
            ),
        )
        val markdown = CrashReportWriter.renderMarkdown(report.toString(), "1.8.20")

        markdown shouldContain "# InkCurl crash report"
        markdown shouldContain "tile-uniform"
        markdown shouldContain "TABLET_WIDE"
        markdown shouldContain "Consecutive WebGPU crashes: 2"
    }

    @Test
    fun `fallback report states plainly that no exception was captured`() {
        val writer = CrashReportWriter(File("unused"))
        val report = writer.buildReport(
            epochMs = 3_000L,
            threadName = "export",
            throwable = null,
            snapshot = null,
            ringEntries = emptyList(),
            fallbackNote = CrashReportWriter.FALLBACK_REPORT_NOTE,
        )

        (report["exceptionCaptured"] as? kotlinx.serialization.json.JsonPrimitive)?.content shouldBe "false"
        (report["exceptionNote"] as? kotlinx.serialization.json.JsonPrimitive)?.content shouldBe
            CrashReportWriter.FALLBACK_REPORT_NOTE

        val markdown = CrashReportWriter.renderMarkdown(report.toString(), "1.8.40")
        markdown shouldContain "No exception was captured"
        markdown shouldContain "native crash or system process kill"
        // No empty exception code block masquerading as lost data.
        markdown.contains("```\n\n```") shouldBe false
    }

    @Test
    fun `report without an exception still explains the blank exception`() {
        val writer = CrashReportWriter(File("unused"))
        val report = writer.buildReport(
            epochMs = 4_000L,
            threadName = "WebGPU-DeviceLost",
            throwable = null,
            snapshot = null,
            ringEntries = emptyList(),
        )

        val markdown = CrashReportWriter.renderMarkdown(report.toString(), "1.8.40")
        markdown shouldContain CrashReportWriter.NO_EXCEPTION_NOTE
        markdown.contains("```\n\n```") shouldBe false
    }

    @Test
    fun `zero consecutive WebGPU crashes is rendered as zero, not blank`() {
        val writer = CrashReportWriter(File("unused"))
        val snapshot = ReaderSessionSnapshot(
            mangaId = 15L,
            chapterId = 546L,
            pageIndex = 6,
            viewerMode = "RIGHT_TO_LEFT/WEBGPU",
            postureBucket = ReaderPostureBucket.COVER_NARROW,
            cleanExit = false,
            consecutiveWebGpuCrashes = 0,
            timestampUtc = 5_000L,
            lastCrashInWebGpu = false,
        )
        val report = writer.buildReport(
            epochMs = 5_000L,
            threadName = "export",
            throwable = null,
            snapshot = snapshot,
            ringEntries = emptyList(),
            fallbackNote = CrashReportWriter.FALLBACK_REPORT_NOTE,
        )

        val markdown = CrashReportWriter.renderMarkdown(report.toString(), "1.8.40")
        markdown shouldContain "Consecutive WebGPU crashes: 0"
    }

    @Test
    fun `latestReportForSession ignores stale crash files from earlier sessions`(@TempDir dir: File) {
        val writer = CrashReportWriter(dir)
        writer.writeCrashReport(
            epochMs = 1_000_000L,
            threadName = "main",
            throwable = RuntimeException("old"),
            snapshot = null,
            ringEntries = emptyList(),
        )
        // Session starts well after the old crash (> 30s pre-tolerance).
        writer.latestReportForSession(snapshotTimestampUtc = 1_200_000L) shouldBe null

        // A crash written right after the snapshot matches.
        writer.writeCrashReport(
            epochMs = 1_202_000L,
            threadName = "main",
            throwable = RuntimeException("current"),
            snapshot = null,
            ringEntries = emptyList(),
        )
        writer.latestReportForSession(snapshotTimestampUtc = 1_200_000L)?.name shouldBe "crash_1202000.json"
    }

    @Test
    fun `markdown export renders processPid and OS process exit info`() {
        val writer = CrashReportWriter(File("unused"))
        val snapshot = ReaderSessionSnapshot(
            mangaId = 17L,
            chapterId = 1L,
            pageIndex = 68,
            viewerMode = "LEFT_TO_RIGHT/WEBGPU",
            postureBucket = ReaderPostureBucket.TABLET_WIDE,
            cleanExit = false,
            consecutiveWebGpuCrashes = 0,
            timestampUtc = 1_798_068_190_770L,
            processPid = 7775,
        )
        val exit = ProcessExitSummary(
            pid = 7775,
            processName = "app.foldchiyomi.foss.dev",
            reason = ProcessExitReason.EXCESSIVE_RESOURCE_USAGE,
            reasonCode = ProcessExitReason.EXCESSIVE_RESOURCE_USAGE.code,
            status = 0,
            importance = 400,
            timestampUtc = 1_798_068_192_000L,
            pssKb = 512L * 1024L,
            rssKb = 1_900L * 1024L,
            description = "excessive cpu 231730 during 300050 dur=300826 limit=25",
        )
        val report = writer.buildReport(
            epochMs = 1_798_068_190_770L,
            threadName = "export",
            throwable = null,
            snapshot = snapshot,
            ringEntries = emptyList(),
            fallbackNote = CrashReportWriter.FALLBACK_REPORT_NOTE,
            processExit = exit,
        )

        val markdown = CrashReportWriter.renderMarkdown(report.toString(), "1.8.45")
        markdown shouldContain "- Process PID: 7775"
        markdown shouldContain "## OS process exit info"
        markdown shouldContain "- PID: 7775"
        markdown shouldContain "EXCESSIVE_RESOURCE_USAGE (code=9, status=0)"
        markdown shouldContain "- Importance: 400"
        markdown shouldContain "- RSS: 1900 MB (PSS: 512 MB)"
        markdown shouldContain "excessive cpu 231730"
    }
}
