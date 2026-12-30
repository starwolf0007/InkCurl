package eu.kanade.tachiyomi.crash

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CrashReportingBridgeTest {

    private class FakePurgeStore(
        override var isProtectedPurgePending: Boolean = false,
    ) : ProtectedPurgeStore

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
    fun `FOSS or unavailable build is a pure no-op and never enables collection`() {
        val backend = FakeBackend()
        val purgeStore = FakePurgeStore()

        val result = CrashReportingBridge.applyPolicy(
            available = false,
            userOptIn = true,
            familyModeActive = false,
            purgeStore = purgeStore,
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
        val purgeStore = FakePurgeStore()

        // Opt in first
        val enabledResult = CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = true,
            familyModeActive = false,
            purgeStore = purgeStore,
            backend = backend,
        )
        assertTrue(enabledResult.active)
        assertTrue(CrashReportingBridge.isCollectionActive())

        // Opt out mid-session — must take effect immediately, not wait for next launch
        backend.hasCachedUnsentReport = true
        val disabledResult = CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = false,
            familyModeActive = false,
            purgeStore = purgeStore,
            backend = backend,
        )

        assertFalse(disabledResult.active)
        assertTrue(disabledResult.purgedUnsentReports)
        assertFalse(CrashReportingBridge.isCollectionActive())
        assertFalse(backend.hasCachedUnsentReport)
        assertEquals(
            listOf("setCollectionEnabled:true", "setCollectionEnabled:false", "deleteUnsentReports"),
            backend.events,
        )

        // Subsequent in-process non-fatals and custom keys must be dropped immediately
        assertFalse(CrashReportingBridge.setDiagnosticContext(true, "renderer_mode", "webgpu", backend))
        assertFalse(CrashReportingBridge.recordNonFatal(true, RuntimeException("boom"), "ctx", backend))
        assertTrue(backend.customKeys.isEmpty())
        assertTrue(backend.exceptions.isEmpty())
    }

    @Test
    fun `protected Family Mode crash cannot upload after exiting Family Mode and later opting in`() {
        val backend = FakeBackend()
        val purgeStore = FakePurgeStore()

        // Launch 1: protected Family Mode session runs even if user previously opted in.
        val protectedStart = CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = true,
            familyModeActive = true,
            purgeStore = purgeStore,
            backend = backend,
        )
        assertFalse(protectedStart.active)
        assertFalse(CrashReportingBridge.isCollectionActive())
        assertTrue(purgeStore.isProtectedPurgePending)

        // Simulate a fatal crash during the protected session that leaves a cached report on disk.
        backend.hasCachedUnsentReport = true
        CrashReportingBridge.onSuppressedCrash(available = true, backend = backend)
        // Even if the native SDK wrote a report after the handler, simulate a stale cached report
        // still on disk when Launch 2 boots.
        backend.hasCachedUnsentReport = true
        CrashReportingBridge.resetForTest()
        backend.events.clear()

        // Launch 2: user exits Family Mode and explicitly opts in to Crash reporting.
        // Bridge MUST disable + purge unsent reports BEFORE enabling collection.
        val launch2OptIn = CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = true,
            familyModeActive = false,
            purgeStore = purgeStore,
            backend = backend,
        )

        assertTrue(launch2OptIn.active)
        assertTrue(launch2OptIn.purgedUnsentReports)
        assertFalse(purgeStore.isProtectedPurgePending)
        assertFalse(backend.hasCachedUnsentReport)
        assertEquals(
            listOf("setCollectionEnabled:false", "deleteUnsentReports", "setCollectionEnabled:true"),
            backend.events,
        )
    }

    @Test
    fun `protected-crash purge failure fails closed and refuses to enable collection`() {
        val backend = FakeBackend(failDeleteUnsent = true)
        val purgeStore = FakePurgeStore(isProtectedPurgePending = true)

        val result = CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = true,
            familyModeActive = false,
            purgeStore = purgeStore,
            backend = backend,
        )

        assertFalse(result.active)
        assertFalse(result.purgedUnsentReports)
        assertFalse(CrashReportingBridge.isCollectionActive())
        assertTrue(purgeStore.isProtectedPurgePending)
        assertFalse(backend.events.contains("setCollectionEnabled:true"))
    }

    @Test
    fun `recordNonFatal and setDiagnosticContext sanitize payloads and reject non-allowlisted keys`() {
        val backend = FakeBackend()
        val purgeStore = FakePurgeStore()
        CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = true,
            familyModeActive = false,
            purgeStore = purgeStore,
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
    fun `applyPolicy swallows backend initialization failures safely`() {
        val backend = FakeBackend(failSetEnabled = true)
        val purgeStore = FakePurgeStore()

        val result = CrashReportingBridge.applyPolicy(
            available = true,
            userOptIn = true,
            familyModeActive = false,
            purgeStore = purgeStore,
            backend = backend,
        )

        assertFalse(result.active)
        assertFalse(result.backendApplied)
        assertFalse(CrashReportingBridge.isCollectionActive())
    }
}
