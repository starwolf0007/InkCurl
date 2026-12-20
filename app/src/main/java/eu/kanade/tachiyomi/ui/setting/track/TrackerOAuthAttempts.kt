package eu.kanade.tachiyomi.ui.setting.track

import android.os.SystemClock
import java.util.UUID

internal enum class OAuthTracker(val callbackHost: String, val credentialKey: String) {
    ANILIST("anilist-auth", "access_token"),
    BANGUMI("bangumi-auth", "code"),
    SHIKIMORI("shikimori-auth", "code"),
}

internal class TrackerOAuthAttempts(private val now: () -> Long) {
    private data class Attempt(val state: String, val expiresAt: Long)

    private val pending = mutableMapOf<OAuthTracker, Attempt>()

    @Synchronized
    fun start(tracker: OAuthTracker): String {
        val state = UUID.randomUUID().toString()
        pending[tracker] = Attempt(state, now() + TIMEOUT_MS)
        return state
    }

    @Synchronized
    fun consume(tracker: OAuthTracker, state: String?): Boolean {
        val attempt = pending[tracker] ?: return false
        if (now() >= attempt.expiresAt) {
            pending.remove(tracker)
            return false
        }
        if (state != attempt.state) return false
        pending.remove(tracker)
        return true
    }

    companion object {
        private const val TIMEOUT_MS = 10 * 60 * 1000L

        // A process restart cancels any pending browser login.
        val current = TrackerOAuthAttempts(SystemClock::elapsedRealtime)
    }
}
