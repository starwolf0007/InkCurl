package eu.kanade.tachiyomi.network

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress

class HttpLoggingRedactionTest {

    @Test
    fun `derived clients send credentials without including them in logs`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/authenticate") { exchange ->
            val authenticated = exchange.requestHeaders.getFirst("Authorization") == "Bearer fake-bearer" &&
                exchange.requestHeaders.getFirst("auth") == "fake-hikka-token" &&
                exchange.requestURI.rawQuery == "APIKEY=fake-kavita-key&pluginName=InkCurl"
            exchange.responseHeaders.add("Set-Cookie", "session=fake-session")
            exchange.sendResponseHeaders(if (authenticated) 204 else 400, -1)
            exchange.close()
        }
        server.start()

        try {
            val logs = mutableListOf<String>()
            val sharedClient = OkHttpClient.Builder()
                .addNetworkInterceptor(createHttpLoggingInterceptor { logs.add(it) })
                .build()
            val derivedClient = sharedClient.newBuilder()
                .addInterceptor { chain ->
                    val authenticated = chain.request().newBuilder()
                        .header("Authorization", "Bearer fake-bearer")
                        .header("auth", "fake-hikka-token")
                        .build()
                    chain.proceed(authenticated)
                }
                .build()
            val request = Request.Builder()
                .url("http://127.0.0.1:${server.address.port}/authenticate?APIKEY=fake-kavita-key&pluginName=InkCurl")
                .build()
            derivedClient.newCall(request).execute().use { it.code shouldBe 204 }

            val log = logs.joinToString("\n")
            log shouldContain "pluginName=InkCurl"
            log shouldContain "204"
            log shouldNotContain "fake-bearer"
            log shouldNotContain "fake-hikka-token"
            log shouldNotContain "fake-kavita-key"
            log shouldNotContain "fake-session"
        } finally {
            server.stop(0)
        }
    }
}
