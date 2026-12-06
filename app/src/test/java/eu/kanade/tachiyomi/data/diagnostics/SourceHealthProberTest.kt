package eu.kanade.tachiyomi.data.diagnostics

import ca.mpreg.webgpuviewer.diagnostics.WebGpuDiagnosticRingBuffer
import eu.kanade.tachiyomi.crash.recovery.ReaderPostureBucket
import eu.kanade.tachiyomi.crash.recovery.ReaderSessionSnapshot
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.runBlocking
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import tachiyomi.domain.diagnostics.SourceHealthCategory
import tachiyomi.domain.diagnostics.SourceProbeOutcome

class SourceHealthProberTest {

    @Test
    fun `timeout and body cap constants match 15s and 16 MiB fences`() {
        SourceHealthProber.DEFAULT_TIMEOUT_MS shouldBe 15_000L
        SourceHealthProber.MAX_PROBE_BYTES shouldBe 16L * 1024L * 1024L
        SourceHealthProber.MAX_CONCURRENT_PROBES shouldBe 3
    }

    @Test
    fun `probeClientFrom disables cookies and cache and sets 15s timeouts`() {
        val base = OkHttpClient.Builder().build()
        val probeClient = SourceHealthProber.probeClientFrom(base, SourceHealthProber.DEFAULT_TIMEOUT_MS)

        probeClient.cookieJar shouldBe CookieJar.NO_COOKIES
        probeClient.cache shouldBe null
        probeClient.callTimeoutMillis shouldBe 15_000
        probeClient.connectTimeoutMillis shouldBe 15_000
        probeClient.readTimeoutMillis shouldBe 15_000
    }

    @Test
    fun `readBoundedBytes rejects payloads larger than maxBytes`() {
        val body = ByteArray(1024) { 1 }.toResponseBody("application/octet-stream".toMediaType())
        shouldThrow<IllegalStateException> {
            SourceHealthProber.readBoundedBytes(body, maxBytes = 512L)
        }
    }

    @Test
    fun `probeSourceBaseUrl returns OFFLINE non-failure when device is offline`() = runBlocking<Unit> {
        val outcome = SourceHealthProber.probeSourceBaseUrl(
            client = OkHttpClient(),
            sourceId = 42L,
            sourceName = "OfflineTestSource",
            targetUrl = "https://example.org/manga?secret=123",
            isNetworkAvailable = { false },
        )

        outcome.category shouldBe SourceHealthCategory.OFFLINE
        outcome.countAsFailure shouldBe false
        outcome.isDeadOrFailing shouldBe false
        outcome.sanitizedTarget shouldBe "https://example.org/manga"
    }

    @Test
    fun `AppDiagnosticsCollector renderRedactedMarkdown strips secrets and includes snapshot and ring buffer`() {
        val snapshot = ReaderSessionSnapshot(
            pageIndex = 7,
            viewerMode = "WEBGPU",
            postureBucket = ReaderPostureBucket.TABLET_WIDE,
            cleanExit = true,
            consecutiveWebGpuCrashes = 0,
        )
        val ringEntries = listOf(
            WebGpuDiagnosticRingBuffer.Entry(
                monotonicMs = 120L,
                category = WebGpuDiagnosticRingBuffer.Category.WRITE_BUFFER,
                label = "page-upload",
                message = "Authorization: Bearer super_secret_jwt_token_12345",
            ),
        )
        val outcomes = listOf(
            SourceProbeOutcome(
                sourceId = 9L,
                sourceName = "BrokenSource",
                isSuccess = false,
                category = SourceHealthCategory.HTTP_ERROR,
                httpStatusCode = 500,
                latencyMs = 200L,
                sanitizedTarget = "https://broken.example.org",
                sanitizedSummary = "HTTP 500",
                countAsFailure = true,
            ),
        )

        val md = AppDiagnosticsCollector.renderRedactedMarkdown(
            appVersion = "1.8.22 (100)",
            deviceSummary = "TCL NXTPAPER 11",
            performanceTier = "CONSTRAINED",
            postureSummary = "EXPANDED/MEDIUM",
            sessionSnapshot = snapshot,
            ringEntries = ringEntries,
            sourceOutcomes = outcomes,
        )

        md shouldContain "# InkCurl Local Diagnostics"
        md shouldContain "TABLET_WIDE"
        md shouldContain "page-upload"
        md shouldContain "BrokenSource (HTTP_ERROR)"
        md shouldNotContain "super_secret_jwt_token_12345"
        md shouldContain "[redacted header]"
    }
}
