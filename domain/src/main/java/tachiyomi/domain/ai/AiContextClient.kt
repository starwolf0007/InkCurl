/*
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), Copyright (c) ShinKu contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package tachiyomi.domain.ai

import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.OkHttpClient

/**
 * Returns a stripped copy of this client for cloud AI calls: no interceptors
 * (so no logging interceptor can ever see the API key header), no cookies, no
 * cache, no authenticator, and no redirects. The ONLY traffic this client
 * carries is user-approved requests to the AI provider.
 */
fun OkHttpClient.forAiContext(): OkHttpClient = newBuilder()
    .apply {
        interceptors().clear()
        networkInterceptors().clear()
    }
    .cookieJar(CookieJar.NO_COOKIES)
    .cache(null)
    .authenticator(Authenticator.NONE)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()
