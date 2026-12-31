package tachiyomi.domain.ai

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OpenAiCompatibleApiTest {

    private fun bodyString(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun `generateText sends Bearer header and parses OpenAI chat completion`() = runBlocking<Unit> {
        var captured: Request? = null
        var capturedBody = ""
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                captured = chain.request()
                capturedBody = bodyString(chain.request())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"model":"gpt-test-1","choices":[{"message":{"content":"Hello reader"}}]}"""
                            .toResponseBody(),
                    )
                    .build()
            }
            .build()

        val api = OpenAiCompatibleApi(client)
        val completion = api.generateText(
            baseUrl = "https://api.example.com/v1",
            apiKey = " sk-abc\n1234 ",
            model = "gpt-test-1",
            prompt = "Summarize chapter 1",
        )
        completion.model shouldBe "gpt-test-1"
        completion.text shouldBe "Hello reader"
        captured?.url.toString() shouldBe "https://api.example.com/v1/chat/completions"
        captured?.header("Authorization") shouldBe "Bearer sk-abc1234"
        capturedBody shouldContain "Summarize chapter 1"
    }

    @Test
    fun `generateImageText builds multimodal image_url payload`() = runBlocking<Unit> {
        var capturedBody = ""
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                capturedBody = bodyString(chain.request())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"model":"vision-1","choices":[{"message":{"content":[{"type":"text","text":"Translated"}]}}]}"""
                            .toResponseBody(),
                    )
                    .build()
            }
            .build()

        val api = OpenAiCompatibleApi(client)
        val completion = api.generateImageText(
            baseUrl = "https://api.example.com/v1/",
            apiKey = "sk-vision-key-1234",
            model = "vision-1",
            prompt = "Translate page",
            base64Jpeg = "QUJDREVGRw==",
        )
        completion.text shouldBe "Translated"
        capturedBody shouldContain "data:image/jpeg;base64,QUJDREVGRw=="
        capturedBody shouldContain "image_url"
    }

    @Test
    fun `http errors redact API key secret from exception message`() = runBlocking<Unit> {
        val secret = "sk-live-do-not-leak-9999"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body("""{"error":{"message":"Invalid key $secret"}}""".toResponseBody())
                    .build()
            }
            .build()

        val api = OpenAiCompatibleApi(client)
        val thrown = assertThrows(OpenAiApiException::class.java) {
            runBlocking {
                api.generateText("https://api.example.com/v1", secret, "gpt-test", "hi")
            }
        }
        thrown.statusCode shouldBe 401
        thrown.message.orEmpty() shouldNotContain secret
        thrown.message.orEmpty() shouldContain "[redacted]"
    }

    @Test
    fun `rejects non-HTTPS base URL and auto model without network call`() = runTest {
        var called = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                called = true
                throw IOException("should never execute")
            }
            .build()
        val api = OpenAiCompatibleApi(client)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { api.generateText("http://insecure.example/v1", "sk-1234", "model-x", "hi") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { api.generateText("https://secure.example/v1", "sk-1234", "auto", "hi") }
        }
        called shouldBe false
    }

    @Test
    fun `coroutine cancellation tears down in-flight call cleanly`() {
        val started = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .addInterceptor {
                started.countDown()
                CountDownLatch(1).await(10, TimeUnit.SECONDS)
                throw IOException("blocked fixture released")
            }
            .build()
        val api = OpenAiCompatibleApi(client)
        runBlocking {
            val job = async(Dispatchers.IO) {
                api.generateText("https://api.example.com/v1", "sk-1234", "model-x", "hi")
            }
            assertTrue(started.await(10, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            assertTrue(job.getCompletionExceptionOrNull() is CancellationException)
        }
    }
}
