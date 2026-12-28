/*
 * Clean-room OpenAI-compatible chat completions client for InkCurl.
 * Uses stripped `forAiContext()` OkHttp client and suspending `awaitResponse()`
 * so coroutine cancellation tears down HTTP calls immediately.
 */
package tachiyomi.domain.ai

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OpenAiCompletion(
    val model: String,
    val text: String,
)

class OpenAiApiException(val statusCode: Int, message: String) : IOException(message)

class OpenAiCompatibleApi(
    client: OkHttpClient,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
) {
    private val client: OkHttpClient = client.newBuilder()
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String,
    ): OpenAiCompletion = generateText(
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        prompt = GEMINI_TEST_PROMPT,
    )

    suspend fun generateText(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String,
    ): OpenAiCompletion = generate(
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        content = JsonPrimitive(prompt),
    )

    suspend fun generateImageText(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String,
        base64Jpeg: String,
    ): OpenAiCompletion = generate(
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        content = JsonArray(
            listOf(
                buildJsonObject {
                    put("type", "text")
                    put("text", prompt)
                },
                buildJsonObject {
                    put("type", "image_url")
                    put(
                        "image_url",
                        buildJsonObject {
                            put("url", "data:image/jpeg;base64,$base64Jpeg")
                        },
                    )
                },
            ),
        ),
    )

    private suspend fun generate(
        baseUrl: String,
        apiKey: String,
        model: String,
        content: kotlinx.serialization.json.JsonElement,
    ): OpenAiCompletion {
        val validBase = AiSetupHelper.validateBaseUrl(baseUrl).getOrThrow()
        val key = normalizeAiApiKey(apiKey)
        require(key.isNotBlank()) { "API key is not configured." }
        val resolvedModel = model.trim()
        require(resolvedModel.isNotBlank() && !resolvedModel.equals("auto", ignoreCase = true)) {
            "Enter a model ID for this provider."
        }

        val url = validBase.toHttpUrl().newBuilder()
            .addPathSegment("chat")
            .addPathSegment("completions")
            .build()

        val body = buildJsonObject {
            put("model", resolvedModel)
            put(
                "messages",
                JsonArray(
                    listOf(
                        buildJsonObject {
                            put("role", "user")
                            put("content", content)
                        },
                    ),
                ),
            )
        }.toString().toRequestBody(JSON_MEDIA_TYPE)

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .post(body)
            .build()

        client.newCall(request).awaitResponse().use { response ->
            val rawBody = response.body.string()
            if (!response.isSuccessful) {
                throw apiError(response.code, rawBody, key)
            }
            val parsed = try {
                json.parseToJsonElement(rawBody).jsonObject
            } catch (e: Exception) {
                throw IOException("Provider returned unreadable JSON.")
            }
            val returnedModel = (parsed["model"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                ?: resolvedModel
            val messageContent = parsed["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("message")?.jsonObject?.get("content")
            val text = when (messageContent) {
                is JsonPrimitive -> messageContent.content
                is JsonArray -> messageContent.mapNotNull { part ->
                    ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.content
                }.joinToString("")
                else -> ""
            }.trim()
            if (text.isBlank()) {
                throw IOException("Provider returned no text.")
            }
            return OpenAiCompletion(model = returnedModel, text = text)
        }
    }

    private fun apiError(code: Int, rawBody: String, secret: String): OpenAiApiException {
        val providerMsg = runCatching {
            val errObj = json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject
            (errObj?.get("message") as? JsonPrimitive)?.content
        }.getOrNull()
        val base = when (code) {
            401 -> "Authentication failed. Check your API key."
            403 -> "Access denied for this API key or model."
            404 -> "Endpoint or model not found."
            429 -> "Rate limit or quota reached."
            500, 502, 503 -> "Provider is temporarily unavailable."
            else -> "Provider request failed."
        }
        val combined = if (!providerMsg.isNullOrBlank()) {
            "HTTP $code: $providerMsg"
        } else {
            "HTTP $code: $base"
        }
        val safe = AiSetupHelper.redactSecret(combined, listOf(secret))
        return OpenAiApiException(code, safe)
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isCancelled) return
                    cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    cont.resume(response)
                }
            },
        )
    }

    companion object {
        private const val CALL_TIMEOUT_SECONDS = 35L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
