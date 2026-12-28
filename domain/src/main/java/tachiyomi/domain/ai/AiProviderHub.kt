package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class AiExecutionMode {
    CLOUD_GEMINI,
    CLOUD_OPENAI_COMPATIBLE,
    ON_DEVICE_LOCAL,
    OFFLINE_DETERMINISTIC,
    ;

    val isCloud: Boolean
        get() = this == CLOUD_GEMINI || this == CLOUD_OPENAI_COMPATIBLE
}

data class AiExecutionAuditEntry(
    val timestampEpochMs: Long,
    val feature: String,
    val providerId: String,
    val modelId: String,
    val executionMode: AiExecutionMode,
    val durationMs: Long,
    val cacheHit: Boolean,
    val succeeded: Boolean,
    val fallbackReason: String? = null,
)

/**
 * Bounded 64-entry in-memory ring buffer recording honest local execution mode.
 * Zero outbound telemetry, zero reading history, zero disk persistence.
 */
class AiExecutionLedger(private val maxEntries: Int = 64) {
    private val lock = Any()
    private val entries = ArrayDeque<AiExecutionAuditEntry>(maxEntries)

    fun record(entry: AiExecutionAuditEntry) = synchronized(lock) {
        if (entries.size >= maxEntries) {
            entries.removeFirst()
        }
        entries.addLast(entry)
    }

    fun snapshot(): List<AiExecutionAuditEntry> = synchronized(lock) {
        entries.toList()
    }

    fun latestEntry(): AiExecutionAuditEntry? = synchronized(lock) {
        entries.lastOrNull()
    }

    fun clear() = synchronized(lock) {
        entries.clear()
    }
}

data class AiHubRequest(
    val feature: String,
    val capability: AiCapability,
    val prompt: String,
    val base64Jpeg: String? = null,
    val preferredProvider: AiProviderId? = null,
    val bypassCache: Boolean = false,
)

data class AiHubResponse(
    val text: String,
    val providerId: AiProviderId,
    val modelId: String,
    val executionMode: AiExecutionMode,
    val cacheHit: Boolean,
)

/**
 * Central Metro-injected AI orchestrator providing:
 * - Multi-provider routing (`auto` priority or explicit provider pin)
 * - Fail-closed [AiPrivacyGuard] checks (including on cache hits!)
 * - Sliding RPM + monthly spend cap enforcement via [AiBudgetTracker]
 * - 48-entry synchronized LRU response cache
 * - Concurrent in-flight request deduplication
 * - Honest execution-mode recording in [AiExecutionLedger]
 *
 * NOTE: Callers sending user content MUST pass through `sendApprovedAiContext`
 * or `sendApprovedAiCall` in `AiConsent.kt` before invoking this hub.
 */
@Inject
@SingleIn(AppScope::class)
class AiProviderHub(
    private val networkHelper: NetworkHelper,
    private val aiPreferences: AiPreferences,
    private val credentialVault: AiCredentialVault,
    private val privacyGuard: AiPrivacyGuard,
    private val budgetTracker: AiBudgetTracker,
    private val geminiEngine: CloudGeminiEngine,
) {
    /** Test seam: substitutes the OpenAI-compatible client in JVM tests. */
    internal var openAiApiFactory: (okhttp3.OkHttpClient) -> OpenAiCompatibleApi = { OpenAiCompatibleApi(it) }

    val ledger = AiExecutionLedger()

    private val cacheLock = Any()
    private val responseCache = object : LinkedHashMap<String, AiHubResponse>(CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AiHubResponse>?): Boolean {
            return size > CACHE_MAX_ENTRIES
        }
    }
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Result<AiHubResponse>>>()

    fun resolveActiveProvider(explicit: AiProviderId? = null): Pair<AiProviderId, String>? {
        val customBase = aiPreferences.customAiBaseUrl.get()
        if (explicit != null) {
            return if (AiSetupHelper.credentialStateFor(explicit, credentialVault.getApiKey(explicit), customBase) ==
                AiCredentialState.CONFIGURED
            ) {
                explicit to aiPreferences.effectiveModelFor(explicit)
            } else {
                null
            }
        }
        val configured = AiProviderId.fromId(aiPreferences.activeProvider.get())
        if (configured != null) {
            return if (AiSetupHelper.credentialStateFor(
                    configured,
                    credentialVault.getApiKey(configured),
                    customBase,
                ) ==
                AiCredentialState.CONFIGURED
            ) {
                configured to aiPreferences.effectiveModelFor(configured)
            } else {
                null
            }
        }
        return AiProviderId.AUTO_PRIORITY_ORDER.firstOrNull { provider ->
            AiSetupHelper.credentialStateFor(provider, credentialVault.getApiKey(provider), customBase) ==
                AiCredentialState.CONFIGURED
        }?.let { it to aiPreferences.effectiveModelFor(it) }
    }

    fun destinationFor(provider: AiProviderId): String = when (provider) {
        AiProviderId.GEMINI -> GEMINI_DESTINATION
        AiProviderId.CUSTOM -> aiPreferences.customAiBaseUrl.get().trim().ifBlank { provider.displayName }
        else -> "${provider.displayName} (${provider.defaultBaseUrl.orEmpty().trimEnd('/')})"
    }

    fun isAnyCloudProviderAvailable(capability: AiCapability = AiCapability.TEXT_GENERATION): Boolean {
        if (privacyGuard.evaluate(capability) is AiPolicyDecision.Blocked) return false
        return resolveActiveProvider() != null
    }

    suspend fun testProvider(provider: AiProviderId): Result<AiHubResponse> {
        val request = AiHubRequest(
            feature = "connection_test",
            capability = AiCapability.TEXT_GENERATION,
            prompt = GEMINI_TEST_PROMPT,
            preferredProvider = provider,
            bypassCache = true,
        )
        return execute(request)
    }

    suspend fun execute(request: AiHubRequest): Result<AiHubResponse> {
        val decision = privacyGuard.evaluate(request.capability)
        if (decision is AiPolicyDecision.Blocked) {
            if (decision.reason == AiBlockReason.MASTER_AI_OFF || decision.reason == AiBlockReason.FAMILY_MODE_ACTIVE) {
                clearCache()
            }
            return Result.failure(IllegalStateException(decision.message))
        }

        val resolved = resolveActiveProvider(request.preferredProvider)
            ?: return Result.failure(IllegalStateException("No AI provider is configured in Settings → AI."))
        val (provider, model) = resolved
        val cacheKey = buildCacheKey(request, provider, model)

        if (!request.bypassCache) {
            synchronized(cacheLock) { responseCache[cacheKey] }?.let { cached ->
                ledger.record(
                    AiExecutionAuditEntry(
                        timestampEpochMs = System.currentTimeMillis(),
                        feature = request.feature,
                        providerId = cached.providerId.id,
                        modelId = cached.modelId,
                        executionMode = cached.executionMode,
                        durationMs = 0L,
                        cacheHit = true,
                        succeeded = true,
                    ),
                )
                return Result.success(cached.copy(cacheHit = true))
            }
            inFlight[cacheKey]?.let { existing ->
                return existing.await()
            }
        }

        val deferred = CompletableDeferred<Result<AiHubResponse>>()
        if (!request.bypassCache) {
            val raced = inFlight.putIfAbsent(cacheKey, deferred)
            if (raced != null) return raced.await()
        }

        val startedAt = System.currentTimeMillis()
        val estimate = budgetTracker.estimateCostMicroCents(
            provider = provider,
            inputChars = request.prompt.length + (request.base64Jpeg?.length?.div(100) ?: 0),
        )
        val budgetCheck = budgetTracker.checkAndReserve(estimate)
        if (budgetCheck.isFailure) {
            val err = budgetCheck.exceptionOrNull()!!
            val failResult = Result.failure<AiHubResponse>(err)
            if (!request.bypassCache) {
                inFlight.remove(cacheKey, deferred)
                deferred.complete(failResult)
            }
            return failResult
        }

        val result = try {
            val response = withContext(Dispatchers.IO) {
                invokeProvider(provider, model, request)
            }
            if (!request.bypassCache) {
                synchronized(cacheLock) { responseCache[cacheKey] = response }
            }
            ledger.record(
                AiExecutionAuditEntry(
                    timestampEpochMs = System.currentTimeMillis(),
                    feature = request.feature,
                    providerId = response.providerId.id,
                    modelId = response.modelId,
                    executionMode = response.executionMode,
                    durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
                    cacheHit = false,
                    succeeded = true,
                ),
            )
            Result.success(response)
        } catch (ce: CancellationException) {
            budgetTracker.refundReservation(estimate)
            deferred.cancel(ce)
            throw ce
        } catch (e: Exception) {
            budgetTracker.refundReservation(estimate)
            val safeError = AiSetupHelper.redactSecret(
                message = e.message ?: "AI request failed",
                secrets = credentialVault.allConfiguredSecrets(),
            )
            ledger.record(
                AiExecutionAuditEntry(
                    timestampEpochMs = System.currentTimeMillis(),
                    feature = request.feature,
                    providerId = provider.id,
                    modelId = model,
                    executionMode = if (provider == AiProviderId.GEMINI) {
                        AiExecutionMode.CLOUD_GEMINI
                    } else {
                        AiExecutionMode.CLOUD_OPENAI_COMPATIBLE
                    },
                    durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
                    cacheHit = false,
                    succeeded = false,
                    fallbackReason = safeError,
                ),
            )
            Result.failure(IllegalStateException(safeError, e))
        } finally {
            if (!request.bypassCache) {
                inFlight.remove(cacheKey, deferred)
            }
        }

        if (!request.bypassCache) {
            deferred.complete(result)
        }
        return result
    }

    fun recordOfflineExecution(feature: String, fallbackReason: String? = null) {
        ledger.record(
            AiExecutionAuditEntry(
                timestampEpochMs = System.currentTimeMillis(),
                feature = feature,
                providerId = "offline-deterministic",
                modelId = "offline-deterministic-v1",
                executionMode = AiExecutionMode.OFFLINE_DETERMINISTIC,
                durationMs = 0L,
                cacheHit = false,
                succeeded = true,
                fallbackReason = fallbackReason?.let {
                    AiSetupHelper.redactSecret(it, credentialVault.allConfiguredSecrets())
                },
            ),
        )
    }

    fun clearCache() = synchronized(cacheLock) {
        responseCache.clear()
    }

    fun cacheSize(): Int = synchronized(cacheLock) {
        responseCache.size
    }

    private suspend fun invokeProvider(
        provider: AiProviderId,
        model: String,
        request: AiHubRequest,
    ): AiHubResponse {
        val key = credentialVault.getApiKey(provider)
        return if (provider == AiProviderId.GEMINI) {
            val geminiResult = when {
                request.base64Jpeg != null ->
                    geminiEngine.generateImageTextWithModel(request.prompt, request.base64Jpeg).getOrThrow()
                request.feature == "connection_test" ->
                    geminiEngine.testConnection().getOrThrow()
                else ->
                    geminiEngine.generateTextWithModel(request.prompt).getOrThrow()
            }
            AiHubResponse(
                text = geminiResult.text,
                providerId = AiProviderId.GEMINI,
                modelId = geminiResult.model,
                executionMode = AiExecutionMode.CLOUD_GEMINI,
                cacheHit = false,
            )
        } else {
            val baseUrl = if (provider == AiProviderId.CUSTOM) {
                aiPreferences.customAiBaseUrl.get()
            } else {
                provider.defaultBaseUrl.orEmpty()
            }
            val api = openAiApiFactory(networkHelper.client.forAiContext())
            val completion = when {
                request.feature == "connection_test" -> api.testConnection(baseUrl, key, model)
                request.base64Jpeg != null -> api.generateImageText(
                    baseUrl,
                    key,
                    model,
                    request.prompt,
                    request.base64Jpeg,
                )
                else -> api.generateText(baseUrl, key, model, request.prompt)
            }
            AiHubResponse(
                text = completion.text,
                providerId = provider,
                modelId = completion.model,
                executionMode = AiExecutionMode.CLOUD_OPENAI_COMPATIBLE,
                cacheHit = false,
            )
        }
    }

    private fun buildCacheKey(request: AiHubRequest, provider: AiProviderId, model: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(request.feature.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(provider.id.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(model.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(request.prompt.toByteArray(Charsets.UTF_8))
        digest.update(0)
        request.base64Jpeg?.let { digest.update(it.toByteArray(Charsets.UTF_8)) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val CACHE_MAX_ENTRIES = 48
    }
}
