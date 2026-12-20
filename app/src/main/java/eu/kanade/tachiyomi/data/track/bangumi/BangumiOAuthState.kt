package eu.kanade.tachiyomi.data.track.bangumi

import java.util.UUID

internal class BangumiOAuthState(private val elapsedRealtime: () -> Long) {
    private var pending: Pending? = null

    @Synchronized
    fun start(): String {
        val state = UUID.randomUUID().toString()
        pending = Pending(state, elapsedRealtime() + LOGIN_TIMEOUT_MS)
        return state
    }

    @Synchronized
    fun consume(state: String?): Boolean {
        val attempt = pending ?: return false
        if (elapsedRealtime() >= attempt.expiresAt) {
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

    private data class Pending(val state: String, val expiresAt: Long)

    private companion object {
        const val LOGIN_TIMEOUT_MS = 10 * 60 * 1000L
    }
}
