package tachiyomi.domain.diagnostics

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.SocketTimeoutException

class SourceHealthClassifierTest {

    @Test
    fun `200 fast response classifies as HEALTHY`() {
        val outcome = SourceHealthClassifier.classifyHttpResponse(
            sourceId = 1L,
            sourceName = "FastSource",
            statusCode = 200,
            headers = emptyMap(),
            latencyMs = 240L,
            targetUrl = "https://fast.example.org",
        )
        outcome.category shouldBe SourceHealthCategory.HEALTHY
        outcome.isSuccess shouldBe true
        outcome.countAsFailure shouldBe false
        outcome.isDeadOrFailing shouldBe false
    }

    @Test
    fun `200 slow response classifies as SLOW and remains a success`() {
        val outcome = SourceHealthClassifier.classifyHttpResponse(
            sourceId = 2L,
            sourceName = "SlowSource",
            statusCode = 200,
            headers = emptyMap(),
            latencyMs = 4_500L,
            targetUrl = "https://slow.example.org",
        )
        outcome.category shouldBe SourceHealthCategory.SLOW
        outcome.isSuccess shouldBe true
        outcome.countAsFailure shouldBe false
    }

    @Test
    fun `403 with Cloudflare markers classifies as CLOUDFLARE_BLOCKED non-failure`() {
        val outcome = SourceHealthClassifier.classifyHttpResponse(
            sourceId = 3L,
            sourceName = "CfSource",
            statusCode = 403,
            headers = mapOf("cf-mitigated" to "challenge", "server" to "cloudflare"),
            latencyMs = 310L,
            targetUrl = "https://cf.example.org",
        )
        outcome.category shouldBe SourceHealthCategory.CLOUDFLARE_BLOCKED
        outcome.isSuccess shouldBe false
        outcome.countAsFailure shouldBe false
        outcome.isDeadOrFailing shouldBe false
    }

    @Test
    fun `404 classifies as HTTP_ERROR failure`() {
        val notFound = SourceHealthClassifier.classifyHttpResponse(
            sourceId = 4L,
            sourceName = "DeadSource",
            statusCode = 404,
            headers = emptyMap(),
            latencyMs = 150L,
            targetUrl = "https://dead.example.org",
        )
        notFound.category shouldBe SourceHealthCategory.HTTP_ERROR
        notFound.countAsFailure shouldBe true
        notFound.isDeadOrFailing shouldBe true
    }

    @Test
    fun `offline network classifies as OFFLINE non-failure`() {
        val offline = SourceHealthClassifier.classifyThrowable(
            sourceId = 5L,
            sourceName = "AnySource",
            throwable = IOException("network unreachable"),
            isNetworkAvailable = false,
            latencyMs = 10L,
            targetUrl = "https://any.example.org",
        )
        offline.category shouldBe SourceHealthCategory.OFFLINE
        offline.countAsFailure shouldBe false
        offline.isDeadOrFailing shouldBe false
    }

    @Test
    fun `socket timeout while online classifies as TIMEOUT failure`() {
        val timeout = SourceHealthClassifier.classifyThrowable(
            sourceId = 6L,
            sourceName = "HungSource",
            throwable = SocketTimeoutException("read timed out"),
            isNetworkAvailable = true,
            latencyMs = 15_000L,
            targetUrl = "https://hung.example.org",
        )
        timeout.category shouldBe SourceHealthCategory.TIMEOUT
        timeout.countAsFailure shouldBe true
        timeout.isDeadOrFailing shouldBe true
    }
}
