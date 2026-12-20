package eu.kanade.tachiyomi.ui.setting.track

import android.net.Uri
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class TrackLoginActivity : BaseOAuthLoginActivity() {

    override fun handleResult(uri: Uri) {
        val tracker = OAuthTracker.entries.firstOrNull { it.callbackHost == uri.host }
        if (tracker != null) {
            handleBoundResult(tracker, uri)
            return
        }

        val data = when {
            !uri.encodedQuery.isNullOrBlank() -> uri.encodedQuery
            !uri.encodedFragment.isNullOrBlank() -> uri.encodedFragment
            else -> null
        }
            ?.split("&")
            ?.filter { it.isNotBlank() }
            ?.associate {
                val parts = it.split("=", limit = 2).map<String, String>(Uri::decode)
                parts[0] to parts.getOrNull(1)
            }
            .orEmpty()

        lifecycleScope.launch {
            when (uri.host) {
                "mangabaka-auth" -> handleMangaBaka(data["code"], data["state"])
                "myanimelist-auth" -> handleMyAnimeList(data["code"])
                "hikka-auth" -> handleHikka(data["reference"])
            }
            returnToSettings()
        }
    }

    private fun handleBoundResult(tracker: OAuthTracker, uri: Uri) {
        if (uri.scheme != "mihon" || uri.encodedAuthority != tracker.callbackHost || !uri.encodedPath.isNullOrEmpty()) {
            finish()
            return
        }

        val parameters = when (tracker) {
            OAuthTracker.ANILIST -> uri.encodedFragment
            OAuthTracker.BANGUMI, OAuthTracker.SHIKIMORI -> uri.encodedQuery
        }
            .orEmpty()
            .split('&')
            .map { it.split('=', limit = 2).map(Uri::decode) }

        fun uniqueValue(key: String): String? = parameters
            .singleOrNull { it[0] == key }
            ?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }

        val credential = uniqueValue(tracker.credentialKey)
        val state = uniqueValue("state")
        if (credential == null || !TrackerOAuthAttempts.current.consume(tracker, state)) {
            finish()
            return
        }

        lifecycleScope.launch {
            when (tracker) {
                OAuthTracker.ANILIST -> trackerManager.aniList.login(credential)
                OAuthTracker.BANGUMI -> trackerManager.bangumi.login(credential)
                OAuthTracker.SHIKIMORI -> trackerManager.shikimori.login(credential)
            }
            returnToSettings()
        }
    }

    private suspend fun handleMangaBaka(code: String?, state: String?) {
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from MangaBaka OAuth" }
            return
        }
        if (code != null) {
            if (!trackerManager.mangaBaka.verifyOAuthState(state)) {
                logcat(LogPriority.WARN) { "Received wrong OAuth state back from MangaBaka" }
                return
            }
            trackerManager.mangaBaka.login(code)
        } else {
            trackerManager.mangaBaka.logout()
        }
    }

    private suspend fun handleMyAnimeList(code: String?) {
        if (code != null) {
            trackerManager.myAnimeList.login(code)
        } else {
            trackerManager.myAnimeList.logout()
        }
    }

    private suspend fun handleHikka(reference: String?) {
        if (reference != null) {
            trackerManager.hikka.login(reference)
        } else {
            trackerManager.hikka.logout()
        }
    }
}
