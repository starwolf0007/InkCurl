package eu.kanade.tachiyomi.data.track.shikimori

import eu.kanade.tachiyomi.data.track.shikimori.dto.SMOAuth
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Response
import uy.kohesive.injekt.injectLazy

class ShikimoriInterceptor(private val shikimori: Shikimori) : Interceptor {

    private val json: Json by injectLazy()
    private val refreshLock = Any()

    /**
     * OAuth object used for authenticated requests.
     */
    @Volatile
    private var oauth: SMOAuth? = shikimori.restoreToken()

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()

        var currAuth = oauth ?: throw Exception("Not authenticated with Shikimori")

        // Refresh access token if expired, once for all the requests that found it expired.
        if (currAuth.isExpired()) {
            currAuth = synchronized(refreshLock) {
                val latest = oauth ?: throw Exception("Not authenticated with Shikimori")
                if (!latest.isExpired()) return@synchronized latest

                val response = chain.proceed(ShikimoriApi.refreshTokenRequest(latest.refreshToken!!))
                if (response.isSuccessful) {
                    val refreshed = with(json) { response.parseAs<SMOAuth>() }
                    synchronized(this) {
                        // A login or logout may have changed auth while the refresh was in flight.
                        if (oauth === latest) newAuth(refreshed)
                        oauth ?: throw Exception("Not authenticated with Shikimori")
                    }
                } else {
                    response.close()
                    latest
                }
            }
        }
        // Add the authorization header to the original request.
        val authRequest = originalRequest.newBuilder()
            .addHeader("Authorization", "Bearer ${currAuth.accessToken}")
            .header("User-Agent", ShikimoriApi.USER_AGENT)
            .build()

        return chain.proceed(authRequest)
    }

    @Synchronized
    fun newAuth(oauth: SMOAuth?) {
        this.oauth = oauth
        shikimori.saveToken(oauth)
    }
}
