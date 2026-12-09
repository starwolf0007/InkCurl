package eu.kanade.tachiyomi.ui.reader.upscale

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Once-per-viewer-session gate for the missing upscaler models notice shown in
 * [eu.kanade.tachiyomi.ui.reader.viewer.webgpu.WebGpuViewer].
 *
 * Pure and UI-free so the gating can be unit-tested: the notice itself (a Toast on
 * `Dispatchers.Main`) is shown by the viewer only when [claim] returns `true`.
 */
internal class JaNaiMissingWeightsNotice {

    private val shown = AtomicBoolean(false)

    /**
     * Returns `true` at most once per session (until [reset]), and only when [missingWeights] is `true`.
     * Pages that already have models or are skipped (high-res, animated, HDR, incompatible)
     * neither trigger the notice nor spend the session's single showing.
     */
    fun claim(missingWeights: Boolean): Boolean {
        if (!missingWeights) return false
        return shown.compareAndSet(false, true)
    }

    fun reset() {
        shown.set(false)
    }
}
