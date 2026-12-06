package tachiyomi.domain.diagnostics

import androidx.compose.runtime.Immutable
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class SourceHealthCategory {
    HEALTHY,
    SLOW,
    CLOUDFLARE_BLOCKED,
    OFFLINE,
    HTTP_ERROR,
    TIMEOUT,
    NETWORK_ERROR,
    UNCONFIGURED,
}

@Immutable
data class SourceProbeOutcome(
    val sourceId: Long,
    val sourceName: String,
    val isSuccess: Boolean,
    val category: SourceHealthCategory,
    val httpStatusCode: Int? = null,
    val latencyMs: Long = 0L,
    val sanitizedTarget: String? = null,
    val sanitizedSummary: String,
    val countAsFailure: Boolean,
) {
    val isDeadOrFailing: Boolean
        get() = !isSuccess && countAsFailure
}

/**
 * Pure deterministic classifier for read-only source health probes.
 * Guarantees OFFLINE is never counted as a dead/failing source (`countAsFailure = false`).
 */
object SourceHealthClassifier {

    const val SLOW_LATENCY_MS = 4_000L

    fun classifyHttpResponse(
        sourceId: Long,
        sourceName: String,
        statusCode: Int,
        headers: Map<String, String>,
        latencyMs: Long,
        targetUrl: String?,
    ): SourceProbeOutcome {
        val sanitizedTarget = DiagnosticRedactor.sanitizeUrlTarget(targetUrl)
        val normalizedHeaders = headers.entries.associate { (k, v) -> k.lowercase() to v.lowercase() }
        val isCloudflareChallenge =
            normalizedHeaders["cf-mitigated"]?.contains("challenge") == true ||
                (
                    (statusCode == 403 || statusCode == 503) &&
                        (
                            normalizedHeaders["server"]?.contains("cloudflare") == true ||
                                "cf-ray" in normalizedHeaders
                            )
                    )

        return when {
            statusCode in 200..399 -> {
                val slow = latencyMs >= SLOW_LATENCY_MS
                SourceProbeOutcome(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    isSuccess = true,
                    category = if (slow) SourceHealthCategory.SLOW else SourceHealthCategory.HEALTHY,
                    httpStatusCode = statusCode,
                    latencyMs = latencyMs,
                    sanitizedTarget = sanitizedTarget,
                    sanitizedSummary = if (slow) "HTTP $statusCode (slow: ${latencyMs}ms)" else "HTTP $statusCode (${latencyMs}ms)",
                    countAsFailure = false,
                )
            }

            isCloudflareChallenge -> SourceProbeOutcome(
                sourceId = sourceId,
                sourceName = sourceName,
                isSuccess = false,
                category = SourceHealthCategory.CLOUDFLARE_BLOCKED,
                httpStatusCode = statusCode,
                latencyMs = latencyMs,
                sanitizedTarget = sanitizedTarget,
                sanitizedSummary = "Cloudflare challenge (HTTP $statusCode)",
                countAsFailure = false,
            )

            else -> SourceProbeOutcome(
                sourceId = sourceId,
                sourceName = sourceName,
                isSuccess = false,
                category = SourceHealthCategory.HTTP_ERROR,
                httpStatusCode = statusCode,
                latencyMs = latencyMs,
                sanitizedTarget = sanitizedTarget,
                sanitizedSummary = "HTTP $statusCode",
                countAsFailure = true,
            )
        }
    }

    fun classifyThrowable(
        sourceId: Long,
        sourceName: String,
        throwable: Throwable,
        isNetworkAvailable: Boolean,
        latencyMs: Long,
        targetUrl: String?,
    ): SourceProbeOutcome {
        val sanitizedTarget = DiagnosticRedactor.sanitizeUrlTarget(targetUrl)
        if (!isNetworkAvailable) {
            return SourceProbeOutcome(
                sourceId = sourceId,
                sourceName = sourceName,
                isSuccess = false,
                category = SourceHealthCategory.OFFLINE,
                latencyMs = latencyMs,
                sanitizedTarget = sanitizedTarget,
                sanitizedSummary = "Device offline (not counted as source failure)",
                countAsFailure = false,
            )
        }

        val category = when {
            throwable is SocketTimeoutException ||
                throwable.javaClass.simpleName.contains("Timeout", ignoreCase = true) -> SourceHealthCategory.TIMEOUT
            throwable is SSLException ||
                throwable is UnknownHostException ||
                throwable is ConnectException ||
                throwable is IOException -> SourceHealthCategory.NETWORK_ERROR
            else -> SourceHealthCategory.NETWORK_ERROR
        }

        val detail = DiagnosticRedactor.redact(
            throwable.message?.take(120)?.ifBlank { null } ?: throwable.javaClass.simpleName,
        )
        return SourceProbeOutcome(
            sourceId = sourceId,
            sourceName = sourceName,
            isSuccess = false,
            category = category,
            latencyMs = latencyMs,
            sanitizedTarget = sanitizedTarget,
            sanitizedSummary = detail,
            countAsFailure = true,
        )
    }
}
