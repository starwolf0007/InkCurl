package eu.kanade.tachiyomi.crash

import eu.kanade.tachiyomi.crash.recovery.CrashReportWriter
import eu.kanade.tachiyomi.crash.recovery.InkCurlCrashHandler
import eu.kanade.tachiyomi.crash.recovery.ReaderSessionSnapshotStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CrashReportingBridgeTest {

    private class FakeBackend(
        var failDeleteUnsent: Boolean = false,
        var failSetEnabled: Boolean = false,
    ) : CrashlyticsBackend {
        val events = mutableListOf<String>()
        val customKeys = mutableListOf<Pair<String, String>>()
        val logs = mutableListOf<String>()
        val exceptions = mutableListOf<Throwable>()
        var hasCachedUnsentReport: Boolean = false

        override fun setCollectionEnabled(enabled: Boolean) {
            if (failSetEnabled) throw IllegalStateException("FirebaseApp not initialized")
            events += "setCollectionEnabled:$enabled"
        }

        override fun deleteUnsentReports() {
            if (failDeleteUnsent) throw IllegalStateException("Purge failed")
            hasCachedUnsentReport = false
            events += "deleteUnsentReports"
        }

        override fun setCustomKey(key: String, value: String) {
            customKeys += key to value
        }

        override fun log(message: String) {
            logs += message
        }

        override fun recordException(throwable: Throwable) {
            exceptions += throwable
        }
    }

    @BeforeEach
    fun setUp() {
        CrashReportingBridge.resetForTest()
    }

    @Test
    fun `build without Crashlytics config is a pure no-op and never enables collection`() {
        val backend = FakeBackend()

        val result = CrashReportingBridge.applyPolicy(
            available = false,
            userEnabled = true,
            backend = backend,
        )

        assertFalse(result.active)
        assertFalse(result.backendApplied)
        assertFalse(CrashReportingBridge.isCollectionActive())
        assertTrue(backend.events.isEmpty())
    }

    @Test
    fun `turning crash reporting off takes effect immediately on the current launch and purges unsent reports`() {
        val backend = FakeBackend()

        // Default ON
        val enabledResult = CrashReportingBridge.applyPolicy(
            available = true,
            userEnabled = true,
            backend = backend,
        )
        assertTrue(enabledResult.active)
        assertTrue(CrashReportingBridge.isCollectionActive())

        // Turn OFF mid-session — must take effect immediately, not wait for next launch
        backend.hasCachedUnsentReport = true
        val disabledResult = CrashReportingBridge.applyPolicy(
            available = true,
            userEnabled = false,
            backend = backend,
        )

        assertFalse(disabledResult.active)
        assertTrue(disabledResult.purgedUnsentReports)
        assertFalse(CrashReportingBridge.isCollectionActive())
        assertFalse(backend.hasCachedUnsentReport)
        assertEquals(
            listOf(
                "setCollectionEnabled:false",
                "deleteUnsentReports",
                "setCollectionEnabled:true",
                "setCollectionEnabled:false",
                "deleteUnsentReports",
            ),
            backend.events,
        )

        // Subsequent in-process non-fatals and custom keys must be dropped immediately
        assertFalse(CrashReportingBridge.setDiagnosticContext(true, "renderer_mode", "webgpu", backend))
        assertFalse(CrashReportingBridge.recordNonFatal(true, RuntimeException("boom"), "ctx", backend))
        assertTrue(backend.customKeys.isEmpty())
        assertTrue(backend.exceptions.isEmpty())
    }

    @Test
    fun `recordNonFatal and setDiagnosticContext sanitize payloads and reject non-allowlisted keys`() {
        val backend = FakeBackend()
        CrashReportingBridge.applyPolicy(
            available = true,
            userEnabled = true,
            backend = backend,
        )

        assertFalse(CrashReportingBridge.setDiagnosticContext(true, "manga_title", "Private Manga", backend))
        assertTrue(CrashReportingBridge.setDiagnosticContext(true, "renderer_mode", "webgpu", backend))
        assertEquals(listOf("renderer_mode" to "webgpu"), backend.customKeys)

        val sent = CrashReportingBridge.recordNonFatal(
            available = true,
            throwable = IllegalStateException("Decode failed at /storage/emulated/0/Comics/Secret.cbz"),
            breadcrumb = "User starwolf0007@gmail.com opened https://private.source/ch1",
            backend = backend,
        )

        assertTrue(sent)
        assertEquals(1, backend.logs.size)
        assertFalse(backend.logs.first().contains("starwolf0007@gmail.com"))
        assertFalse(backend.logs.first().contains("private.source"))
        assertEquals(1, backend.exceptions.size)
        assertFalse(backend.exceptions.first().message.orEmpty().contains("Secret.cbz"))
    }

    @Test
    fun `prepareFatalForForwarding sanitizes fatal exception message, cause, and suppressed chain while preserving stack trace`() {
        val rootCause = IllegalArgumentException("token=ghp_superSecret123 at https://private.example.org/manga/42")
        val suppressed = RuntimeException("Failed for starwolf0007@gmail.com at /storage/emulated/0/Books/Private.cbz")
        val fatal = IllegalStateException("Crash loading content://com.android.externalstorage/SecretTitle", rootCause).apply {
            addSuppressed(suppressed)
        }

        val sanitized = CrashReportingBridge.prepareFatalForForwarding(fatal)

        assertEquals(IllegalStateException::class.java.name, sanitized.originalClassName)
        assertFalse(sanitized.message.orEmpty().contains("SecretTitle"))
        assertFalse(sanitized.message.orEmpty().contains("content://"))
        assertTrue(sanitized.message.orEmpty().contains("<uri>"))
        assertEquals(fatal.stackTrace.toList(), sanitized.stackTrace.toList())

        val sanitizedCause = sanitized.cause as? SanitizedCrashException
        assertNotNull(sanitizedCause)
        assertFalse(sanitizedCause!!.message.orEmpty().contains("ghp_superSecret123"))
        assertFalse(sanitizedCause.message.orEmpty().contains("private.example.org"))

        assertEquals(1, sanitized.suppressed.size)
        val sanitizedSuppressed = sanitized.suppressed.first()
        assertFalse(sanitizedSuppressed.message.orEmpty().contains("starwolf0007@gmail.com"))
        assertFalse(sanitizedSuppressed.message.orEmpty().contains("Private.cbz"))
    }

    @Test
    fun `InkCurlCrashHandler sanitizes fatal exception forwarded to downstream handler while keeping local recovery report intact`(
        @TempDir tempDir: File,
    ) {
        val snapshotStore = ReaderSessionSnapshotStore(File(tempDir, "snapshot.json"))
        val reportsDir = File(tempDir, "crash_reports")
        val reportWriter = CrashReportWriter(reportsDir)

        var forwardedThrowable: Throwable? = null
        val downstreamHandler = Thread.UncaughtExceptionHandler { _, e ->
            forwardedThrowable = e
        }

        val rawFatal = IllegalStateException(
            "Reader failed at /storage/emulated/0/InkCurl/SecretBook.cbz for https://private.host/ch9?api_key=abc123",
        )
        val handler = InkCurlCrashHandler(
            snapshotStore = snapshotStore,
            reportWriter = reportWriter,
            previousHandler = downstreamHandler,
            nowUtc = { 1796596800000L },
            pidProvider = { 12345 },
            isCollectionActive = { true },
            onSuppressedCrash = {},
            onSuppressedTerminate = {},
        )

        handler.uncaughtException(Thread.currentThread(), rawFatal)

        // Downstream handler (Crashlytics fatal handler) MUST receive sanitized exception
        val forwarded = forwardedThrowable
        assertNotNull(forwarded)
        assertTrue(forwarded is SanitizedCrashException)
        assertFalse(forwarded!!.message.orEmpty().contains("SecretBook.cbz"))
        assertFalse(forwarded.message.orEmpty().contains("private.host"))
        assertFalse(forwarded.message.orEmpty().contains("abc123"))

        // Local recovery report remains unchanged and preserves the full local diagnostic context
        val localReports = reportsDir.listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
        assertEquals(1, localReports.size)
        val localContent = localReports.first().readText()
        assertTrue(localContent.contains("SecretBook.cbz"))
    }

    @Test
    fun `opted-out fatal bypasses downstream Crashlytics handler, purges unsent reports, terminates, and preserves local report`(
        @TempDir tempDir: File,
    ) {
        val snapshotStore = ReaderSessionSnapshotStore(File(tempDir, "snapshot.json"))
        val reportsDir = File(tempDir, "crash_reports")
        val reportWriter = CrashReportWriter(reportsDir)

        var downstreamCalled = false
        var suppressedCalled = false
        var terminateCalled = false
        val downstreamHandler = Thread.UncaughtExceptionHandler { _, _ ->
            downstreamCalled = true
        }

        val handler = InkCurlCrashHandler(
            snapshotStore = snapshotStore,
            reportWriter = reportWriter,
            previousHandler = downstreamHandler,
            nowUtc = { 1796596800000L },
            pidProvider = { 12345 },
            isCollectionActive = { false },
            onSuppressedCrash = { suppressedCalled = true },
            onSuppressedTerminate = { terminateCalled = true },
        )

        handler.uncaughtException(Thread.currentThread(), IllegalStateException("Opted-out SecretBook.cbz crash"))

        assertFalse(downstreamCalled)
        assertTrue(suppressedCalled)
        assertTrue(terminateCalled)

        val localReports = reportsDir.listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
        assertEquals(1, localReports.size)
        assertTrue(localReports.first().readText().contains("SecretBook.cbz"))
    }

    @Test
    fun `enabling collection deletes previously stored unsent reports before enabling`() {
        val backend = FakeBackend().apply { hasCachedUnsentReport = true }

        val result = CrashReportingBridge.applyPolicy(
            available = true,
            userEnabled = true,
            backend = backend,
        )

        assertTrue(result.active)
        assertTrue(result.purgedUnsentReports)
        assertTrue(result.backendApplied)
        assertFalse(backend.hasCachedUnsentReport)
        assertEquals(
            listOf("setCollectionEnabled:false", "deleteUnsentReports", "setCollectionEnabled:true"),
            backend.events,
        )
    }

    @Test
    fun `enabling collection fails closed when pre-enable purge throws`() {
        val backend = FakeBackend(failDeleteUnsent = true).apply { hasCachedUnsentReport = true }

        val result = CrashReportingBridge.applyPolicy(
            available = true,
            userEnabled = true,
            backend = backend,
        )

        assertFalse(result.active)
        assertFalse(result.purgedUnsentReports)
        assertFalse(result.backendApplied)
        assertFalse(CrashReportingBridge.isCollectionActive())
        assertTrue(backend.hasCachedUnsentReport)
        assertEquals(listOf("setCollectionEnabled:false"), backend.events)
    }

    @Test
    fun `applyPolicy swallows backend initialization failures safely`() {
        val backend = FakeBackend(failSetEnabled = true)

        val result = CrashReportingBridge.applyPolicy(
            available = true,
            userEnabled = true,
            backend = backend,
        )

        assertFalse(result.active)
        assertFalse(result.backendApplied)
        assertFalse(CrashReportingBridge.isCollectionActive())
    }
}
