package eu.kanade.tachiyomi.crash

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CrashReportingBridgeTest {

    @Test
    fun `applyPreference is a no-op when Crashlytics is not bundled`() {
        var calls = 0
        val applied = CrashReportingBridge.applyPreference(
            available = false,
            enabled = true,
            backend = { calls++ },
        )

        assertFalse(applied)
        assertEquals(0, calls)
    }

    @Test
    fun `applyPreference forwards opt-in and opt-out when Crashlytics is available`() {
        val observed = mutableListOf<Boolean>()
        val backend = CrashlyticsCollectionBackend { observed += it }

        assertTrue(CrashReportingBridge.applyPreference(available = true, enabled = false, backend = backend))
        assertTrue(CrashReportingBridge.applyPreference(available = true, enabled = true, backend = backend))
        assertEquals(listOf(false, true), observed)
    }

    @Test
    fun `applyPreference swallows backend initialization failures safely`() {
        val applied = CrashReportingBridge.applyPreference(
            available = true,
            enabled = true,
            backend = { throw IllegalStateException("FirebaseApp not initialized") },
        )

        assertFalse(applied)
    }
}
