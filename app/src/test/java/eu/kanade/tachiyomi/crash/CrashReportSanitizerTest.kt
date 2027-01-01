package eu.kanade.tachiyomi.crash

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CrashReportSanitizerTest {

    @Test
    fun `sanitizeMessage strips URLs, content URIs, local file paths, emails, and tokens`() {
        val raw = "Failed opening https://mangadex.org/chapter/12345 " +
            "from content://com.android.externalstorage.documents/tree/primary%3AInkCurl%2FManga " +
            "at /storage/emulated/0/InkCurl/local/SecretTitle/ch01.cbz " +
            "for user starwolf0007@gmail.com with Bearer eyJhbGciOiJIUzI1NiJ9.abc " +
            "and api_key=sk-123456789"

        val cleaned = CrashReportSanitizer.sanitizeMessage(raw)

        assertFalse(cleaned.contains("mangadex.org"))
        assertFalse(cleaned.contains("SecretTitle"))
        assertFalse(cleaned.contains("starwolf0007@gmail.com"))
        assertFalse(cleaned.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(cleaned.contains("sk-123456789"))
        assertFalse(cleaned.contains("content://"))
        assertTrue(cleaned.contains("<url>"))
        assertTrue(cleaned.contains("<uri>"))
        assertTrue(cleaned.contains("<path>"))
        assertTrue(cleaned.contains("<email>"))
        assertTrue(cleaned.contains("<redacted>"))
    }

    @Test
    fun `sanitizeAttribute rejects non-allowlisted metadata keys and accepts safe technical keys`() {
        assertNull(CrashReportSanitizer.sanitizeAttribute("manga_title", "Berserk"))
        assertNull(CrashReportSanitizer.sanitizeAttribute("chapter_name", "Chapter 1"))
        assertNull(CrashReportSanitizer.sanitizeAttribute("profile_name", "Patrick"))
        assertNull(CrashReportSanitizer.sanitizeAttribute("source_url", "https://example.com"))

        val allowed = CrashReportSanitizer.sanitizeAttribute("renderer_mode", "webgpu")
        assertNotNull(allowed)
        assertEquals("renderer_mode" to "webgpu", allowed)

        val scrubbedAllowed = CrashReportSanitizer.sanitizeAttribute(
            "crash_category",
            "decode_error /storage/emulated/0/PrivateBook/p1.jpg",
        )
        assertNotNull(scrubbedAllowed)
        assertFalse(scrubbedAllowed!!.second.contains("PrivateBook"))
        assertTrue(scrubbedAllowed.second.contains("<path>"))
    }

    @Test
    fun `sanitizeThrowable scrubs sensitive data across cause chain while preserving stack trace`() {
        val root = IllegalStateException(
            "Cannot read /data/user/0/app.foldchiyomi.foss.dev/files/MangaTitle/ch2.cbz for alice@example.com",
        )
        val wrapper = RuntimeException(
            "Fetch failed for https://example.org/manga/private?token=abc123",
            root,
        )

        val sanitized = CrashReportSanitizer.sanitizeThrowable(wrapper)

        assertEquals("java.lang.RuntimeException", sanitized.originalClassName)
        assertFalse(sanitized.message.orEmpty().contains("example.org"))
        assertFalse(sanitized.message.orEmpty().contains("abc123"))
        assertTrue(sanitized.stackTrace.isNotEmpty())

        val sanitizedCause = sanitized.cause as? SanitizedCrashException
        assertNotNull(sanitizedCause)
        assertEquals("java.lang.IllegalStateException", sanitizedCause!!.originalClassName)
        assertFalse(sanitizedCause.message.orEmpty().contains("MangaTitle"))
        assertFalse(sanitizedCause.message.orEmpty().contains("alice@example.com"))
    }

    @Test
    fun `sanitizeMessage scrubs paths with spaces, punctuation-preceded paths, quoted credentials, hosts, IPs, ws and scheme-relative URLs`() {
        val pathWithSpaces = "/storage/emulated/0/Books/My Secret Manga/chapter 01.cbz: open failed"
        val cleanedSpacePath = CrashReportSanitizer.sanitizeMessage(pathWithSpaces)
        assertFalse(cleanedSpacePath.contains("Secret Manga"))
        assertFalse(cleanedSpacePath.contains("chapter 01.cbz"))
        assertTrue(cleanedSpacePath.contains("<path>"))

        val punctuatedPath = "error:/storage/emulated/0/Private Title/vol 2.cbz"
        val cleanedPunct = CrashReportSanitizer.sanitizeMessage(punctuatedPath)
        assertFalse(cleanedPunct.contains("Private Title"))
        assertFalse(cleanedPunct.contains("vol 2.cbz"))
        assertTrue(cleanedPunct.contains("<path>"))

        val quotedJson = """{"api_key": "sk-secret value 123", "token": "abc def", "password": "hunter 2"}"""
        val cleanedJson = CrashReportSanitizer.sanitizeMessage(quotedJson)
        assertFalse(cleanedJson.contains("sk-secret"))
        assertFalse(cleanedJson.contains("abc def"))
        assertFalse(cleanedJson.contains("hunter 2"))
        assertTrue(cleanedJson.contains("<redacted>"))

        val network = """Unable to resolve host "cdn.example.org": no address; peer 192.168.1.42:8080 ws://ws.example.org/stream //cdn.hidden.org/img.png"""
        val cleanedNet = CrashReportSanitizer.sanitizeMessage(network)
        assertFalse(cleanedNet.contains("cdn.example.org"))
        assertFalse(cleanedNet.contains("192.168.1.42"))
        assertFalse(cleanedNet.contains("ws.example.org"))
        assertFalse(cleanedNet.contains("cdn.hidden.org"))
        assertTrue(cleanedNet.contains("<host>"))
        assertTrue(cleanedNet.contains("<ip>"))
        assertTrue(cleanedNet.contains("<url>"))
    }

    @Test
    fun `sanitizeThrowable discards free-text prose so titles never leak in fatal or non-fatal reports`() {
        val titleError = IllegalStateException("Failed opening Secret Book, Chapter 7")
        val sanitized = CrashReportSanitizer.sanitizeThrowable(titleError)

        assertEquals("java.lang.IllegalStateException", sanitized.originalClassName)
        assertEquals("java.lang.IllegalStateException", sanitized.message)
        assertFalse(sanitized.message.orEmpty().contains("Secret Book"))
        assertFalse(sanitized.message.orEmpty().contains("Chapter 7"))
    }
}
