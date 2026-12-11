package eu.kanade.tachiyomi.ui.main

import android.os.SystemClock
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * Duplicate suppression for the cover splash (gap round 2, item 4).
 *
 * Remembers the last title shown in this process and suppresses an
 * immediate repeat of the same title. This short window is only a
 * backstop: telling a configuration-change replay apart from a genuine
 * re-open is the host's job (CoverSplashHost tracks the splashed entry
 * in saveable state, which survives recreation and never expires),
 * because a time window cannot make that distinction once it lapses.
 */
@Inject
@SingleIn(AppScope::class)
class CoverSplashController {

    private var lastMangaId: Long = -1L
    private var lastShownAtMs: Long = 0L

    /** Records a show; returns false when this show is a duplicate to skip. */
    fun shouldShow(mangaId: Long, nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val duplicate = mangaId == lastMangaId && nowMs - lastShownAtMs < DUPLICATE_WINDOW_MS
        if (!duplicate) {
            lastMangaId = mangaId
            lastShownAtMs = nowMs
        }
        return !duplicate
    }

    companion object {
        const val DUPLICATE_WINDOW_MS = 3000L
    }
}
