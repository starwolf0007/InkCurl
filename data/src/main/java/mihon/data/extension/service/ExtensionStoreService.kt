package mihon.data.extension.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.data.extension.model.BaseNetworkExtensionStore
import mihon.data.extension.model.NetworkExtensionStore
import mihon.data.extension.model.NetworkLegacyExtension
import mihon.data.extension.model.NetworkLegacyExtensionRepo
import mihon.data.extension.model.toAvailableExtensions
import mihon.domain.extension.model.ExtensionStore
import okhttp3.HttpUrl
import okio.BufferedSource
import okio.buffer
import okio.gzip
import tachiyomi.core.common.util.system.logcat
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit.NANOSECONDS
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

@Inject
@SingleIn(AppScope::class)
class ExtensionStoreService(
    private val network: NetworkHelper,
    private val json: Json,
    private val protoBuf: ProtoBuf,
) {
    suspend fun fetch(indexUrl: String): Result<ExtensionStore> = withContext(Dispatchers.IO) {
        try {
            val deadline = TimeSource.Monotonic.markNow() + STORE_RESOLUTION_TIMEOUT
            val store = withTimeoutOrNull(STORE_RESOLUTION_TIMEOUT) { fetchStore(indexUrl, deadline) }
                ?: throw InterruptedIOException("Extension store resolution timed out")
            Result.success(store)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Failed to load extension store '$indexUrl'"
            }
            Result.failure(e)
        }
    }

    private suspend fun fetchStore(indexUrl: String, deadline: TimeSource.Monotonic.ValueTimeMark): ExtensionStore {
        val visited = mutableSetOf<HttpUrl>()

        suspend fun <T> readIndex(url: String, parse: (BufferedSource) -> T): T {
            val request = GET(url)
            require(visited.add(request.url.newBuilder().fragment(null).build())) {
                "Extension store migration cycle"
            }
            val call = network.client.newCall(request)
            val remainingNanos = (-deadline.elapsedNow()).inWholeNanoseconds
            if (remainingNanos <= 0) throw InterruptedIOException("Extension store resolution timed out")
            // The coroutine timeout covers waiting for headers. This also bounds blocking body reads.
            call.timeout().deadline(remainingNanos, NANOSECONDS)
            return call.awaitSuccess().body.source().decompressIfGzipped().useIndex(parse)
        }

        var currentUrl = indexUrl
        var migrationHops = 0
        while (true) {
            val index = readIndex<BaseNetworkExtensionStore?>(currentUrl) { source ->
                when (source.peek().use { it.readByte() }) {
                    // "[..." is a legacy list; the metadata lives in a separate response.
                    0x5B.toByte() -> null
                    // "{..."
                    0x7B.toByte() -> try {
                        source.peek().use { json.decodeFromBufferedSource<NetworkLegacyExtensionRepo>(it) }
                    } catch (_: IllegalArgumentException) {
                        json.decodeFromBufferedSource<NetworkExtensionStore>(source)
                    }
                    else -> protoBuf.decodeFromByteArray<NetworkExtensionStore>(source.readByteArray())
                }
            }

            val networkStore = index ?: run {
                require(currentUrl.endsWith("/index.min.json")) { "Provided legacy store url is not valid" }
                currentUrl = currentUrl.replace("/index.min.json", "/repo.json")
                readIndex(currentUrl) { json.decodeFromBufferedSource<NetworkLegacyExtensionRepo>(it) }
            }

            if (deadline.hasPassedNow()) throw InterruptedIOException("Extension store resolution timed out")
            val nextUrl = (networkStore as? NetworkLegacyExtensionRepo)?.indexV2
                ?: return networkStore.toExtensionStore(currentUrl)
            require(migrationHops < MAX_MIGRATION_HOPS) { "Extension store migration limit exceeded" }
            migrationHops++
            currentUrl = nextUrl
        }
    }

    suspend fun getExtensions(store: ExtensionStore): Result<List<Extension.Available>> = withContext(Dispatchers.IO) {
        try {
            val extensions = if (store.extensionListUrl != null) {
                val response = network.client.newCall(GET(store.extensionListUrl!!)).awaitSuccess()
                response.body.source().decompressIfGzipped().useIndex { source ->
                    when (source.peek().readByte()) {
                        // "{..."
                        0x7B.toByte() -> json.decodeFromBufferedSource<NetworkExtensionStore.ExtensionList>(source)
                        else -> protoBuf.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(
                            source.readByteArray(),
                        )
                    }
                        .toAvailableExtensions(store)
                }
            } else if (!store.isLegacy) {
                val response = network.client.newCall(GET(store.indexUrl)).awaitSuccess()
                response.body.source().decompressIfGzipped().useIndex { source ->
                    when (source.peek().readByte()) {
                        // "{..."
                        0x7B.toByte() -> json.decodeFromBufferedSource<NetworkExtensionStore>(source)
                        else -> protoBuf.decodeFromByteArray<NetworkExtensionStore>(source.readByteArray())
                    }
                        .extensionList!!
                        .toAvailableExtensions(store)
                }
            } else {
                val storeBaseUrl = store.indexUrl.removeSuffix("/repo.json")
                val response = network.client.newCall(GET("$storeBaseUrl/index.min.json")).awaitSuccess()
                response.body.source().decompressIfGzipped().useIndex { source ->
                    json.decodeFromBufferedSource<List<NetworkLegacyExtension>>(source)
                        .map { it.toAvailableExtension(store, storeBaseUrl) }
                }
            }
            Result.success(extensions)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun BufferedSource.decompressIfGzipped(): BufferedSource {
        val isGzip = peek().use { peeked ->
            try {
                peeked.readShort().toInt() == 0x1f8b
            } catch (_: Exception) {
                false
            }
        }

        return if (isGzip) gzip().buffer() else this
    }
}

private val STORE_RESOLUTION_TIMEOUT = 2.minutes
private const val MAX_MIGRATION_HOPS = 5

internal const val MAX_INDEX_BYTES = 16L * 1024 * 1024

// Bound the expanded payload before any parser (including JSON peek and fallback) sees it.
internal inline fun <T> BufferedSource.useIndex(parse: (BufferedSource) -> T): T = use {
    require(!it.request(MAX_INDEX_BYTES + 1)) { "Extension index exceeds 16 MiB" }
    parse(it)
}
