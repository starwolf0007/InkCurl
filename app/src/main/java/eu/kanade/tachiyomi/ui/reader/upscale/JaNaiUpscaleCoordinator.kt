package eu.kanade.tachiyomi.ui.reader.upscale

import android.content.ComponentCallbacks2
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * Zero-dependency lifecycle coordinator decoupling [eu.kanade.tachiyomi.App] memory trim
 * callbacks and [JaNaiModelManager] cleanup hooks from lazy [JaNaiPageUpscaler] ORT
 * initialization.
 */
@Inject
@SingleIn(AppScope::class)
class JaNaiUpscaleCoordinator {

    private val lock = Any()
    private var onReleaseUpscaler: (() -> Unit)? = null
    private var onTrimUpscaler: ((Int) -> Unit)? = null

    fun bindUpscaler(
        onRelease: () -> Unit,
        onTrim: (level: Int) -> Unit,
    ) {
        synchronized(lock) {
            onReleaseUpscaler = onRelease
            onTrimUpscaler = onTrim
        }
    }

    fun releaseUpscaler() {
        val action = synchronized(lock) { onReleaseUpscaler }
        action?.invoke()
    }

    fun onTrimMemory(level: Int) {
        val action = synchronized(lock) { onTrimUpscaler }
        action?.invoke(level)
    }

    fun onLowMemory() {
        @Suppress("DEPRECATION")
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }
}
