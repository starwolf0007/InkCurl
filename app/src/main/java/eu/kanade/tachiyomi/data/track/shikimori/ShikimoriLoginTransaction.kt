package eu.kanade.tachiyomi.data.track.shikimori

import eu.kanade.tachiyomi.util.PkceUtil
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class ShikimoriLoginTransaction(private val clock: TimeSource = TimeSource.Monotonic) {
    private var pending: Attempt? = null
    private var exchanging: Attempt? = null

    class Attempt(val state: String, val deadline: TimeMark)

    @Synchronized
    fun begin(): String {
        val attempt = Attempt(PkceUtil.generateCodeVerifier(), clock.markNow() + 30.minutes)
        pending = attempt
        exchanging = null
        return attempt.state
    }

    @Synchronized
    fun consume(state: String?): Attempt? {
        val attempt = pending ?: return null
        if (attempt.deadline.hasPassedNow()) {
            pending = null
            return null
        }
        if (state != attempt.state) return null

        pending = null
        exchanging = attempt
        return attempt
    }

    @Synchronized
    fun commit(attempt: Attempt, save: () -> Unit) {
        if (exchanging !== attempt) return
        exchanging = null
        save()
    }

    @Synchronized
    fun clear() {
        pending = null
        exchanging = null
    }
}
