package tachiyomi.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.model.NetworkLegacyExtensionRepo
import mihon.data.extension.repository.ExtensionStoreRepositoryImpl
import mihon.data.extension.service.ExtensionStoreService
import mihon.data.extension.service.MAX_INDEX_BYTES
import mihon.data.extension.service.useIndex
import mihon.domain.extension.model.ExtensionStore
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.buffer
import okio.gzip
import org.junit.jupiter.api.Test

class ExtensionReliabilityTest {
    @Test
    fun `cleartext metadata is rejected directly and in legacy transitions`(): Unit = runBlocking {
        val metadata = MetadataFixture()
        val service = metadata.service
        service.fetch("http://store.example/repo.json").exceptionOrNull()?.message shouldBe
            "Extension store metadata requires HTTPS"

        val legacy = store("https://store.example/repo.json")
        metadata.serve(legacy, nextUrl = "http://store.example/v2.json")
        service.fetch(legacy.indexUrl).exceptionOrNull()?.message shouldBe "Extension store metadata requires HTTPS"
    }

    @Test
    fun `refresh and re-add preserve the established key`() = withStoreRepository { repository, metadata ->
        val original = store("https://store.example/repo.json")
        metadata.serve(original)
        repository.insert(original.indexUrl).getOrThrow()
        metadata.serve(original.copy(signingKey = "different"))

        repository.refreshAll()
        repository.getAll() shouldBe listOf(original)
        repository.insert(original.indexUrl).isFailure shouldBe true

        val updated = original.copy(name = "Updated")
        metadata.serve(updated)
        repository.refreshAll()
        repository.getAll() shouldBe listOf(updated)
    }

    @Test
    fun `legacy URL move cannot replace the source or destination key`() = withStoreRepository { repository, metadata ->
        val original = store("https://store.example/repo.json")
        val moved = original.copy(indexUrl = "https://store.example/v2.json")
        val destination = moved.copy(signingKey = "other")
        repository.restore(original)
        repository.restore(destination)
        metadata.serve(destination)
        metadata.serve(original, nextUrl = destination.indexUrl)

        repository.refreshAll()
        repository.getAll().toSet() shouldBe setOf(original, destination)

        metadata.serve(moved)
        repository.refreshAll()
        repository.getAll().toSet() shouldBe setOf(original, destination)

        repository.remove(destination.indexUrl)
        repository.refreshAll()
        repository.getAll() shouldBe listOf(moved)
    }

    @Test
    fun `migrated preference can enroll only once`() = withStoreRepository { repository, metadata ->
        val enrolled = store("https://store.example/repo.json")
        repository.insertFromPreference(enrolled.indexUrl, "Migrated")
        metadata.serve(enrolled)
        repository.refreshAll()
        repository.insertFromPreference(enrolled.indexUrl, "Migrated again")

        metadata.serve(enrolled.copy(signingKey = "different"))
        repository.refreshAll()
        repository.getAll() shouldBe listOf(enrolled)
    }

    @Test
    fun `index accepts exactly the limit and rejects overflow before parsing`() {
        val bytes = ByteArray(MAX_INDEX_BYTES.toInt())
        Buffer().write(bytes).useIndex { it.readByteArray().size.toLong() } shouldBe MAX_INDEX_BYTES
        val compressed = Buffer()
        java.util.zip.GZIPOutputStream(compressed.outputStream()).use {
            it.write(bytes)
            it.write(1)
        }
        shouldThrow<IllegalArgumentException> {
            (compressed as Source).gzip().buffer().useIndex { error("Parser should never run") }
        }
    }

    @Test
    fun `restore accepts new and matching stores and preserves existing key on conflict`(): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val repository = ExtensionStoreRepositoryImpl(mockk(), DatabaseBindings.providesDatabase(driver))
            val original = ExtensionStore("url", "old", "badge", "key", ExtensionStore.Contact("site", null), true, null)
            repository.restore(original)
            val updated = original.copy(name = "updated")
            repository.restore(updated)
            shouldThrow<IllegalArgumentException> {
                repository.restore(original.copy(signingKey = "different"))
            }
            repository.getAll() shouldBe listOf(updated)
        } finally {
            driver.close()
        }
    }

    private fun withStoreRepository(
        block: suspend (ExtensionStoreRepositoryImpl, MetadataFixture) -> Unit,
    ): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val metadata = MetadataFixture()
            block(ExtensionStoreRepositoryImpl(metadata.service, DatabaseBindings.providesDatabase(driver)), metadata)
        } finally {
            driver.close()
        }
    }

    private class MetadataFixture {
        private val responses = mutableMapOf<String, String>()
        private val network = mockk<NetworkHelper> {
            every { client } returns OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val body = responses[request.url.toString()]
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (body == null) 404 else 200)
                    .message(if (body == null) "Not Found" else "OK")
                    .body(body.orEmpty().toResponseBody())
                    .build()
            }.build()
        }
        val service = ExtensionStoreService(network, Json, ProtoBuf)

        fun serve(store: ExtensionStore, nextUrl: String? = null) {
            val meta = NetworkLegacyExtensionRepo.Meta(
                name = store.name,
                shortName = store.badgeLabel,
                website = store.contact.website,
                signingKeyFingerprint = store.signingKey,
            )
            responses[store.indexUrl] = Json.encodeToString(NetworkLegacyExtensionRepo(nextUrl, meta))
        }
    }

    private fun store(url: String) =
        ExtensionStore(url, "Store", "badge", "key", ExtensionStore.Contact(url, null), true, null)
}
