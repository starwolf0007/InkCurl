package tachiyomi.domain.diagnostics

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test

class DiagnosticRedactorTest {

    @Test
    fun `redacts authorization headers, cookies, bearer tokens, and basic auth`() {
        val raw = """
            Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.abc123XYZ
            Cookie: cf_clearance=secret_cookie_value; session_id=98765
            X-API-Key: sk_live_super_secret_token_999
            Basic dXNlcjpwYXNzMTIz
        """.trimIndent()

        val redacted = DiagnosticRedactor.redact(raw)

        redacted shouldNotContain "secret_cookie_value"
        redacted shouldNotContain "sk_live_super_secret_token_999"
        redacted shouldNotContain "dXNlcjpwYXNzMTIz"
        redacted shouldNotContain "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
        redacted shouldContain "[redacted]"
        redacted shouldContain "[redacted header]"
    }

    @Test
    fun `redacts url credentials, query parameters, emails, and local storage paths`() {
        val raw = """
            Target: https://alice:hunter2@manga.example.org/series?token=abc123&page=2#frag
            User: reader@example.com
            Path: /storage/emulated/0/InkCurl/backups/my_library.tachibk
        """.trimIndent()

        val redacted = DiagnosticRedactor.redact(raw)

        redacted shouldNotContain "hunter2"
        redacted shouldNotContain "token=abc123"
        redacted shouldNotContain "reader@example.com"
        redacted shouldNotContain "/storage/emulated/0/InkCurl"
        redacted shouldContain "https://manga.example.org/series"
    }

    @Test
    fun `redacts Hikka auth headers and Kavita query keys in Logcat output`() {
        val raw = """
            2026-12-20 12:00:00.000 123 456 I okhttp.OkHttpClient: AuTh: fake-hikka-token
            2026-12-20 12:00:00.001 123 456 I okhttp.OkHttpClient: --> POST https://example.org/authenticate?apiKey=fake-kavita-key
            2026-12-20 12:00:00.002 123 456 E Reader: Failed to load chapter
        """.trimIndent()

        val redacted = DiagnosticRedactor.redact(raw)

        redacted shouldNotContain "fake-hikka-token"
        redacted shouldNotContain "fake-kavita-key"
        redacted shouldContain "https://example.org/authenticate"
        redacted shouldContain "Failed to load chapter"
    }

    @Test
    fun `sanitizeUrlTarget keeps scheme host and path while stripping creds and query`() {
        val target = DiagnosticRedactor.sanitizeUrlTarget(
            "https://user:pass@scan.example.net:8443/catalog/list?api_key=secret#top",
        )
        target shouldBe "https://scan.example.net:8443/catalog/list"
    }
}
