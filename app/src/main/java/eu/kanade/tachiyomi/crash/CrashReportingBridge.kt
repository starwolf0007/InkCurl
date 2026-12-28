package eu.kanade.tachiyomi.crash

import eu.kanade.tachiyomi.BuildConfig

internal fun interface CrashlyticsCollectionBackend {
    fun setCollectionEnabled(enabled: Boolean)
}

/**
 * Safe, zero-link-dependency bridge to Firebase Crashlytics.
 *
 * When `app/google-services.json` is absent at build time, Crashlytics is not linked and
 * [BuildConfig.CRASHLYTICS_AVAILABLE] is `false`, so [applyPreference] is a pure no-op.
 * When present, Crashlytics auto-collection is disabled in AndroidManifest.xml and only
 * activated once the user explicitly enables Crash reporting in Settings -> Advanced.
 */
object CrashReportingBridge {

    private val reflectiveBackend = CrashlyticsCollectionBackend { enabled ->
        val clazz = Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics")
        val instance = clazz.getMethod("getInstance").invoke(null)
        clazz.getMethod("setCrashlyticsCollectionEnabled", Boolean::class.javaPrimitiveType)
            .invoke(instance, enabled)
    }

    fun applyPreference(enabled: Boolean): Boolean {
        return applyPreference(
            available = BuildConfig.CRASHLYTICS_AVAILABLE,
            enabled = enabled,
            backend = reflectiveBackend,
        )
    }

    internal fun applyPreference(
        available: Boolean,
        enabled: Boolean,
        backend: CrashlyticsCollectionBackend,
    ): Boolean {
        if (!available) return false
        return runCatching {
            backend.setCollectionEnabled(enabled)
            true
        }.getOrDefault(false)
    }
}
