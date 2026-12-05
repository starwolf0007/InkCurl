package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * The once-per-session gate for the "bubble zoom isn't available on stretched pages"
 * notice - see WebGpuViewer's long-press handler.
 *
 * Pure and UI-free so the gating can be unit-tested: the notice itself (a Toast) is
 * shown by the viewer only when [claim] says yes.
 */
internal class BubbleZoomDeclineNotice {

    private var shown = false

    /**
     * True exactly once per instance, and only for a decline on a stretched page.
     * A decline on an unstretched page neither shows the notice nor spends the one
     * showing - a later decline on a stretched page still gets it.
     */
    fun claim(stretched: Boolean): Boolean {
        if (!stretched || shown) return false
        shown = true
        return true
    }
}
