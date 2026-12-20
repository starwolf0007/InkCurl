package tachiyomi.data

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.service.ExtensionStoreService
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.jupiter.api.Test

class ExtensionStoreMigrationTest {
    @Test
    fun `legacy list and metadata close before following migration to a modern store`(): Unit = runBlocking {
        val fixture = Fixture(
            "/index.min.json" to "[]",
            "/repo.json" to legacyMetadata("$BASE_URL/modern.json"),
            "/modern.json" to """
                {
                    "name":"Modern","badgeLabel":"Modern","signingKey":"key",
                    "contact":{"website":"$BASE_URL","discord":null},
                    "extensionList":null,"extensionListUrl":null
                }
            """.trimIndent(),
        )

        val store = fixture.service.fetch("$BASE_URL/index.min.json").getOrThrow()

        store.indexUrl shouldBe "$BASE_URL/modern.json"
        store.isLegacy shouldBe false
        fixture.closedPaths shouldBe listOf("/index.min.json", "/repo.json", "/modern.json")
    }

    @Test
    fun `repeated destination is rejected before another request`(): Unit = runBlocking {
        val fixture = Fixture("/repo.json" to legacyMetadata("https://STORE.EXAMPLE:443/repo.json#metadata"))

        val result = fixture.service.fetch("$BASE_URL/repo.json")

        result.exceptionOrNull()?.message shouldBe "Extension store migration cycle"
        fixture.requests shouldBe listOf("/repo.json")
        fixture.closedPaths shouldBe fixture.requests
    }

    @Test
    fun `five migrations can resolve but a sixth destination is not requested`(): Unit = runBlocking {
        val prefix = (0 until 5).map { "/$it" to legacyMetadata("$BASE_URL/${it + 1}") }
        val allowed = Fixture(*(prefix + ("/5" to legacyMetadata(null))).toTypedArray())
        val limited = Fixture(*(prefix + ("/5" to legacyMetadata("$BASE_URL/6"))).toTypedArray())
        val expected = (0..5).map { "/$it" }

        allowed.service.fetch("$BASE_URL/0").getOrThrow().indexUrl shouldBe "$BASE_URL/5"
        val rejected = limited.service.fetch("$BASE_URL/0")
        rejected.exceptionOrNull()?.message shouldBe "Extension store migration limit exceeded"
        allowed.requests shouldBe expected
        limited.requests shouldBe expected
        allowed.closedPaths shouldBe expected
        limited.closedPaths shouldBe expected
    }

    private class Fixture(vararg responses: Pair<String, String>) {
        val requests = mutableListOf<String>()
        val closedPaths = mutableListOf<String>()

        private val payloads = responses.toMap()
        private val testClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            // Readiness for the next response depends on closing the previous one.
            val payload = payloads[path].takeIf { closedPaths == requests }
            requests += path
            val body = object : ForwardingSource(Buffer().writeUtf8(payload.orEmpty())) {
                override fun close() {
                    super.close()
                    closedPaths += path
                }
            }.buffer().asResponseBody(null)

            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(if (payload == null) 404 else 200)
                .message(if (payload == null) "Not found" else "OK")
                .body(body)
                .build()
        }.build()

        val service = ExtensionStoreService(
            mockk<NetworkHelper> { every { client } returns testClient },
            Json,
            ProtoBuf,
        )
    }

    private companion object {
        const val BASE_URL = "https://store.example"

        fun legacyMetadata(next: String?): String {
            val index = next?.let { "\"$it\"" } ?: "null"
            return """
                {
                    "index_v2":$index,
                    "meta":{"name":"Legacy","shortName":null,"website":"$BASE_URL","signingKeyFingerprint":"key"}
                }
            """.trimIndent()
        }
    }
}
