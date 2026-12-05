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
}
