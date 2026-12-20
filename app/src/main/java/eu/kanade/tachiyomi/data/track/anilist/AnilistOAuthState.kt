package eu.kanade.tachiyomi.data.track.anilist

import eu.kanade.tachiyomi.util.PkceUtil
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class AnilistOAuthState(private val clock: TimeSource = TimeSource.Monotonic) {
    private var pending: Pending? = null

    @Synchronized
    fun begin(): String {
        val state = PkceUtil.generateCodeVerifier()
        pending = Pending(state, clock.markNow() + 10.minutes)
        return state
    }

    @Synchronized
    fun consume(state: String?): Boolean {
        val attempt = pending ?: return false
        if (attempt.deadline.hasPassedNow()) {
            pending = null
            return false
        }
        if (state != attempt.state) return false
        pending = null
        return true
    }

    @Synchronized
    fun clear() {
        pending = null
    }

    private data class Pending(val state: String, val deadline: TimeMark)
}
