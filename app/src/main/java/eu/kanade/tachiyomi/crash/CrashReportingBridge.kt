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

data class CrashReportingPolicyResult(
    val active: Boolean,
    val purgedUnsentReports: Boolean,
    val backendApplied: Boolean,
)

/**
 * Safe, zero-link-dependency bridge to Firebase Crashlytics.
 *
 * Guarantees (owner decision Dec 30–31, 2026):
 * - Both `foss` and `personal` builds include Crashlytics when `app/google-services.json` is
 *   supplied at build time (`BuildConfig.CRASHLYTICS_AVAILABLE == true`); builds without it
 *   remain pure no-ops (`BuildConfig.CRASHLYTICS_AVAILABLE == false`).
 * - Crash reporting is ON by default (including in Family Mode), with a user switch in
 *   Settings -> Advanced. AndroidManifest.xml keeps auto-collection disabled so `App.onCreate`
 *   applies the user's preference before any report is sent.
 * - Turning Crash reporting OFF takes effect immediately on the current process (synchronous gate
 *   cutoff + `setCrashlyticsCollectionEnabled(false)` + `deleteUnsentReports()`).
 * - Every diagnostic key, breadcrumb, non-fatal exception, AND fatal uncaught exception passes
 *   through [CrashReportSanitizer] before touching Crashlytics.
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
        userEnabledOverride: Boolean? = null,
    ): CrashReportingPolicyResult {
        val userEnabled = userEnabledOverride ?: basePreferences.crashReportingEnabled.get()
        return applyPolicy(
            available = BuildConfig.CRASHLYTICS_AVAILABLE,
            userEnabled = userEnabled,
            backend = reflectiveBackend,
        )
    }

    /**
     * Sanitizes a fatal uncaught [throwable] before [eu.kanade.tachiyomi.crash.recovery.InkCurlCrashHandler]
     * forwards it to downstream handlers (including Firebase Crashlytics' fatal uncaught-exception
     * handler). Never throws and never leaks the raw exception message even if sanitization fails.
     */
    fun prepareFatalForForwarding(throwable: Throwable): SanitizedCrashException {
        return runCatching {
            CrashReportSanitizer.sanitizeThrowable(throwable)
        }.getOrElse {
            val originalType = throwable.javaClass.name
            SanitizedCrashException(
                originalClassName = originalType,
                sanitizedMessage = originalType,
            ).apply {
                stackTrace = throwable.stackTrace
            }
        }
    }

    /**
     * Best-effort synchronous hook invoked from [eu.kanade.tachiyomi.crash.recovery.InkCurlCrashHandler]
     * when a fatal crash occurs while collection is turned OFF. Ensures Crashlytics collection
     * stays disabled and any cached unsent reports are deleted immediately.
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
        val sanitizedBreadcrumb = CrashReportSanitizer.sanitizeOutboundMessage(breadcrumb)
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
        userEnabled: Boolean,
        backend: CrashlyticsBackend,
    ): CrashReportingPolicyResult {
        if (!available) {
            collectionActive.set(false)
            return CrashReportingPolicyResult(
                active = false,
                purgedUnsentReports = false,
                backendApplied = false,
            )
        }

        // User turned crash reporting OFF: stop in-process collection immediately and purge unsent reports.
        if (!userEnabled) {
            collectionActive.set(false)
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

        // Before enabling collection, keep collection disabled and purge any previously stored
        // unsent reports (e.g. from pre-handler startup or disabled sessions). Fail closed if purge fails.
        collectionActive.set(false)
        val prePurgeOk = runCatching {
            backend.setCollectionEnabled(false)
            backend.deleteUnsentReports()
            true
        }.getOrDefault(false)
        if (!prePurgeOk) {
            return CrashReportingPolicyResult(
                active = false,
                purgedUnsentReports = false,
                backendApplied = false,
            )
        }

        val enableOk = runCatching {
            backend.setCollectionEnabled(true)
            true
        }.getOrDefault(false)
        collectionActive.set(enableOk)
        return CrashReportingPolicyResult(
            active = enableOk,
            purgedUnsentReports = true,
            backendApplied = enableOk,
        )
    }

    internal fun resetForTest() {
        collectionActive.set(false)
    }
}
