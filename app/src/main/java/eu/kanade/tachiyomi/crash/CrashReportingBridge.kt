package eu.kanade.tachiyomi.crash

import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean

internal interface CrashlyticsBackend {
    fun setCollectionEnabled(enabled: Boolean)
    fun deleteUnsentReports()
    fun setCustomKey(key: String, value: String)
    fun log(message: String)
    fun recordException(throwable: Throwable)
}

internal interface ProtectedPurgeStore {
    var isProtectedPurgePending: Boolean
}

data class CrashReportingPolicyResult(
    val active: Boolean,
    val purgedUnsentReports: Boolean,
    val backendApplied: Boolean,
)

/**
 * Safe, zero-link-dependency bridge to Firebase Crashlytics.
 *
 * Guarantees:
 * - `foss` builds never link Firebase plugins or SDK bytes (`BuildConfig.CRASHLYTICS_AVAILABLE == false`).
 * - `personal` builds with `app/google-services.json` keep auto-collection disabled in AndroidManifest.xml
 *   until the user explicitly opts in via Settings -> Advanced.
 * - Protected Family Mode sessions immediately disable collection, purge unsent reports, and persist
 *   a protected-purge marker so a crash during Family Mode can never be uploaded after a later opt-in.
 * - Turning Crash reporting OFF takes effect immediately on the current process (synchronous gate
 *   cutoff + `setCrashlyticsCollectionEnabled(false)` + `deleteUnsentReports()`).
 * - All in-process diagnostic keys, breadcrumbs, and non-fatal exceptions pass through
 *   [CrashReportSanitizer] before touching the Crashlytics backend.
 * - Scope note: Phase 0 covers sanitized JVM/Kotlin crashes only. Native/WebGPU C++ crashes are not
 *   captured by Crashlytics NDK and remain tracked locally via InkCurl's crash recovery policy.
 */
object CrashReportingBridge {

    private val collectionActive = AtomicBoolean(false)

    private val reflectiveBackend = object : CrashlyticsBackend {
        private fun getInstance(): Pair<Class<*>, Any> {
            val clazz = Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics")
            val instance = clazz.getMethod("getInstance").invoke(null)
                ?: throw IllegalStateException("FirebaseCrashlytics.getInstance() returned null")
            return clazz to instance
        }

        override fun setCollectionEnabled(enabled: Boolean) {
            val (clazz, instance) = getInstance()
            clazz.getMethod("setCrashlyticsCollectionEnabled", Boolean::class.javaPrimitiveType)
                .invoke(instance, enabled)
        }

        override fun deleteUnsentReports() {
            val (clazz, instance) = getInstance()
            clazz.getMethod("deleteUnsentReports").invoke(instance)
        }

        override fun setCustomKey(key: String, value: String) {
            val (clazz, instance) = getInstance()
            clazz.getMethod("setCustomKey", String::class.java, String::class.java)
                .invoke(instance, key, value)
        }

        override fun log(message: String) {
            val (clazz, instance) = getInstance()
            clazz.getMethod("log", String::class.java).invoke(instance, message)
        }

        override fun recordException(throwable: Throwable) {
            val (clazz, instance) = getInstance()
            clazz.getMethod("recordException", Throwable::class.java).invoke(instance, throwable)
        }
    }

    fun isCollectionActive(): Boolean = collectionActive.get()

    fun syncPolicy(
        basePreferences: BasePreferences,
        familyModeActive: Boolean,
        userOptInOverride: Boolean? = null,
    ): CrashReportingPolicyResult {
        val userOptIn = userOptInOverride ?: basePreferences.crashReportingEnabled.get()
        val purgeStore = object : ProtectedPurgeStore {
            override var isProtectedPurgePending: Boolean
                get() = basePreferences.crashReportingProtectedPurgePending.get()
                set(value) {
                    basePreferences.crashReportingProtectedPurgePending.set(value)
                }
        }
        return applyPolicy(
            available = BuildConfig.CRASHLYTICS_AVAILABLE,
            userOptIn = userOptIn,
            familyModeActive = familyModeActive,
            purgeStore = purgeStore,
            backend = reflectiveBackend,
        )
    }

    /**
     * Best-effort synchronous hook invoked from [eu.kanade.tachiyomi.crash.recovery.InkCurlCrashHandler]
     * when a fatal crash occurs while collection is inactive (opt-out or Family Mode). Ensures
     * Crashlytics collection stays disabled and any cached unsent reports are deleted immediately.
     */
    fun onSuppressedCrash() {
        onSuppressedCrash(
            available = BuildConfig.CRASHLYTICS_AVAILABLE,
            backend = reflectiveBackend,
        )
    }

    internal fun onSuppressedCrash(
        available: Boolean,
        backend: CrashlyticsBackend,
    ): Boolean {
        if (!available || collectionActive.get()) return false
        return runCatching {
            backend.setCollectionEnabled(false)
            backend.deleteUnsentReports()
            true
        }.getOrDefault(false)
    }

    fun setDiagnosticContext(key: String, value: String?): Boolean {
        return setDiagnosticContext(
            available = BuildConfig.CRASHLYTICS_AVAILABLE,
            key = key,
            value = value,
            backend = reflectiveBackend,
        )
    }

    internal fun setDiagnosticContext(
        available: Boolean,
        key: String,
        value: String?,
        backend: CrashlyticsBackend,
    ): Boolean {
        if (!available || !collectionActive.get()) return false
        val sanitized = CrashReportSanitizer.sanitizeAttribute(key, value) ?: return false
        return runCatching {
            backend.setCustomKey(sanitized.first, sanitized.second)
            true
        }.getOrDefault(false)
    }

    fun recordNonFatal(throwable: Throwable, breadcrumb: String? = null): Boolean {
        return recordNonFatal(
            available = BuildConfig.CRASHLYTICS_AVAILABLE,
            throwable = throwable,
            breadcrumb = breadcrumb,
            backend = reflectiveBackend,
        )
    }

    internal fun recordNonFatal(
        available: Boolean,
        throwable: Throwable,
        breadcrumb: String?,
        backend: CrashlyticsBackend,
    ): Boolean {
        if (!available || !collectionActive.get()) return false
        val sanitizedThrowable = CrashReportSanitizer.sanitizeThrowable(throwable)
        val sanitizedBreadcrumb = CrashReportSanitizer.sanitizeMessage(breadcrumb)
        return runCatching {
            if (sanitizedBreadcrumb.isNotEmpty()) {
                backend.log(sanitizedBreadcrumb)
            }
            backend.recordException(sanitizedThrowable)
            true
        }.getOrDefault(false)
    }

    internal fun applyPolicy(
        available: Boolean,
        userOptIn: Boolean,
        familyModeActive: Boolean,
        purgeStore: ProtectedPurgeStore,
        backend: CrashlyticsBackend,
    ): CrashReportingPolicyResult {
        if (!available) {
            collectionActive.set(false)
            if (familyModeActive) {
                purgeStore.isProtectedPurgePending = true
            }
            return CrashReportingPolicyResult(
                active = false,
                purgedUnsentReports = false,
                backendApplied = false,
            )
        }

        // Protected Family Mode hard-off: mark pending purge BEFORE touching backend so even an
        // immediate crash leaves the purge marker persisted for the next launch.
        if (familyModeActive) {
            collectionActive.set(false)
            purgeStore.isProtectedPurgePending = true
            val disableOk = runCatching {
                backend.setCollectionEnabled(false)
                true
            }.getOrDefault(false)
            val purgeOk = runCatching {
                backend.deleteUnsentReports()
                true
            }.getOrDefault(false)
            return CrashReportingPolicyResult(
                active = false,
                purgedUnsentReports = purgeOk,
                backendApplied = disableOk,
            )
        }

        // User opted OUT: stop in-process collection immediately and purge unsent reports now.
        if (!userOptIn) {
            collectionActive.set(false)
            val disableOk = runCatching {
                backend.setCollectionEnabled(false)
                true
            }.getOrDefault(false)
            val purgeOk = runCatching {
                backend.deleteUnsentReports()
                true
            }.getOrDefault(false)
            if (purgeOk && purgeStore.isProtectedPurgePending) {
                purgeStore.isProtectedPurgePending = false
            }
            return CrashReportingPolicyResult(
                active = false,
                purgedUnsentReports = purgeOk,
                backendApplied = disableOk,
            )
        }

        // User opted IN outside Family Mode: if a prior protected session ran, we MUST purge any
        // unsent reports first. If the purge fails, fail closed and keep collection OFF.
        var purged = false
        if (purgeStore.isProtectedPurgePending) {
            val purgeSucceeded = runCatching {
                backend.setCollectionEnabled(false)
                backend.deleteUnsentReports()
                true
            }.getOrDefault(false)
            if (!purgeSucceeded) {
                collectionActive.set(false)
                return CrashReportingPolicyResult(
                    active = false,
                    purgedUnsentReports = false,
                    backendApplied = false,
                )
            }
            purgeStore.isProtectedPurgePending = false
            purged = true
        }

        val enableOk = runCatching {
            backend.setCollectionEnabled(true)
            true
        }.getOrDefault(false)
        collectionActive.set(enableOk)
        return CrashReportingPolicyResult(
            active = enableOk,
            purgedUnsentReports = purged,
            backendApplied = enableOk,
        )
    }

    internal fun resetForTest() {
        collectionActive.set(false)
    }
}
