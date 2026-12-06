package eu.kanade.tachiyomi.data.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import tachiyomi.domain.diagnostics.DiagnosticRedactor
import tachiyomi.domain.diagnostics.SourceHealthCategory
import tachiyomi.domain.diagnostics.SourceHealthClassifier
import tachiyomi.domain.diagnostics.SourceProbeOutcome
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/**
 * Bounded, read-only source health prober adapted clean-room for InkCurl:
 * - Strips [CloudflareInterceptor] on a copied OkHttpClient so probes never hijack UI WebView focus.
 * - Enforces a strict 15-second timeout per source.
 * - Enforces a strict 16 MiB cap on any inspected response body (6 GB RAM safe).
 * - Treats device OFFLINE as non-failure (`countAsFailure = false`).
 * - Limits parallel probes to [MAX_CONCURRENT_PROBES] for low-end tablet safety.
 */
@Inject
@SingleIn(AppScope::class)
class SourceHealthProber(
    private val context: Context,
    private val networkHelper: NetworkHelper,
) {

    suspend fun probeSources(
        sources: List<HttpSource>,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onProgress: (completed: Int, total: Int, latest: SourceProbeOutcome) -> Unit = { _, _, _ -> },
    ): List<SourceProbeOutcome> = coroutineScope {
        if (sources.isEmpty()) return@coroutineScope emptyList()
        val semaphore = Semaphore(MAX_CONCURRENT_PROBES)
        var completed = 0
        val progressLock = Any()

        sources.map { source ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val outcome = probeSourceBaseUrl(
                        client = networkHelper.client,
                        sourceId = source.id,
                        sourceName = source.name,
                        targetUrl = source.baseUrl,
                        headers = source.headers,
                        isNetworkAvailable = ::isDeviceOnline,
                        timeoutMs = timeoutMs,
                    )
                    val count = synchronized(progressLock) {
                        completed += 1
                        completed
                    }
                    onProgress(count, sources.size, outcome)
                    outcome
                }
            }
        }.awaitAll()
    }

    private fun isDeviceOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 15_000L
        const val MAX_PROBE_BYTES: Long = 16L * 1024L * 1024L
        const val MAX_CONCURRENT_PROBES: Int = 3

        internal fun probeClientFrom(baseClient: OkHttpClient, timeoutMs: Long): OkHttpClient =
            baseClient.newBuilder()
                .cookieJar(CookieJar.NO_COOKIES)
                .cache(null)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .apply {
                    interceptors().removeAll { it is CloudflareInterceptor }
                    networkInterceptors().removeAll { it is CloudflareInterceptor }
                }
                .build()

        internal fun readBoundedBytes(body: ResponseBody, maxBytes: Long = MAX_PROBE_BYTES): ByteArray {
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) {
                throw IllegalStateException("Probe response exceeds ${maxBytes / (1024 * 1024)} MiB cap")
            }
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalStateException("Probe response exceeds ${maxBytes / (1024 * 1024)} MiB cap")
                    }
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray()
        }

        suspend fun probeSourceBaseUrl(
            client: OkHttpClient,
            sourceId: Long,
            sourceName: String,
            targetUrl: String,
            headers: Headers = Headers.headersOf(),
            isNetworkAvailable: () -> Boolean,
            timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ): SourceProbeOutcome = withContext(Dispatchers.IO) {
            val sanitizedTarget = DiagnosticRedactor.sanitizeUrlTarget(targetUrl)
            if (targetUrl.isBlank()) {
                return@withContext SourceProbeOutcome(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    isSuccess = false,
                    category = SourceHealthCategory.UNCONFIGURED,
                    sanitizedTarget = sanitizedTarget,
                    sanitizedSummary = "Source has no configured base URL",
                    countAsFailure = false,
                )
            }
            if (!isNetworkAvailable()) {
                return@withContext SourceProbeOutcome(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    isSuccess = false,
                    category = SourceHealthCategory.OFFLINE,
                    sanitizedTarget = sanitizedTarget,
                    sanitizedSummary = "Device offline (not counted as source failure)",
                    countAsFailure = false,
                )
            }

            val safeClient = probeClientFrom(client, timeoutMs)
            var outcome: SourceProbeOutcome? = null
            val elapsed = measureTimeMillis {
                try {
                    withTimeout(timeoutMs) {
                        safeClient.newCall(GET(targetUrl, headers)).await().use { response ->
                            val headerMap = buildMap {
                                for (i in 0 until response.headers.size) {
                                    put(response.headers.name(i), response.headers.value(i))
                                }
                            }
                            if (response.body.contentLength() > MAX_PROBE_BYTES) {
                                throw IllegalStateException("Probe response exceeds 16 MiB cap")
                            }
                            outcome = SourceHealthClassifier.classifyHttpResponse(
                                sourceId = sourceId,
                                sourceName = sourceName,
                                statusCode = response.code,
                                headers = headerMap,
                                latencyMs = 0L,
                                targetUrl = targetUrl,
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    if (e is TimeoutCancellationException) {
                        outcome = SourceHealthClassifier.classifyThrowable(
                            sourceId = sourceId,
                            sourceName = sourceName,
                            throwable = e,
                            isNetworkAvailable = isNetworkAvailable(),
                            latencyMs = 0L,
                            targetUrl = targetUrl,
                        )
                    } else {
                        throw e
                    }
                } catch (t: Throwable) {
                    outcome = SourceHealthClassifier.classifyThrowable(
                        sourceId = sourceId,
                        sourceName = sourceName,
                        throwable = t,
                        isNetworkAvailable = isNetworkAvailable(),
                        latencyMs = 0L,
                        targetUrl = targetUrl,
                    )
                }
            }

            val resolved = checkNotNull(outcome)
            val finalOutcome = resolved.copy(latencyMs = elapsed)
            if (finalOutcome.isSuccess && elapsed >= SourceHealthClassifier.SLOW_LATENCY_MS) {
                finalOutcome.copy(
                    category = SourceHealthCategory.SLOW,
                    sanitizedSummary = "HTTP ${finalOutcome.httpStatusCode} (slow: ${elapsed}ms)",
                )
            } else if (finalOutcome.isSuccess) {
                finalOutcome.copy(
                    sanitizedSummary = "HTTP ${finalOutcome.httpStatusCode} (${elapsed}ms)",
                )
            } else {
                finalOutcome
            }
        }
    }
}
