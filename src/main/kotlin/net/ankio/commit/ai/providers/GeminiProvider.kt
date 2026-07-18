package net.ankio.commit.ai.providers

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.Logger
import net.ankio.commit.CommitBundle
import net.ankio.commit.ai.AiCancelledException
import net.ankio.commit.ai.AiRequestLogger
import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.settings.ProviderId
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Google Gemini：`generateContent` / `streamGenerateContent`（SSE），Key 走 query，不是 Bearer。
 *
 * 默认 Base：`https://generativelanguage.googleapis.com/v1beta/models`
 * 请求：`{base}/{model}:streamGenerateContent?alt=sse&key=...`
 */
class GeminiProvider : AiProvider() {
    private val gson = Gson()
    private val log = Logger.getInstance(javaClass)

    override val id: ProviderId = ProviderId.Gemini

    override fun defaultApiUrl(): String =
        "https://generativelanguage.googleapis.com/v1beta/models"

    override fun defaultModel(): String = "gemini-2.5-flash"

    override fun createKeyUri(): String = "https://aistudio.google.com/app/apikey"

    override fun suggestedModels(): List<String> = listOf(
        "gemini-2.5-pro",
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-1.5-pro",
        "gemini-1.5-flash",
        "gemini-flash-latest",
    )

    override fun listModels(): List<String> {
        val key = requireApiKey()
        val timeout = timeoutSeconds()
        // models 列表在 v1beta/models，Base 默认已带 /models
        val listUrl = apiUrl().removeSuffix("/models").trimEnd('/') + "/models?key=" +
            URLEncoder.encode(key, StandardCharsets.UTF_8)
        val request = HttpRequest.newBuilder()
            .uri(URI.create(listUrl))
            .timeout(Duration.ofSeconds(timeout.toLong()))
            .header("Accept", "application/json")
            .GET()
            .build()

        val response = try {
            httpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: HttpTimeoutException) {
            throw IllegalStateException(CommitBundle.message("error.timeout", timeout), e)
        }
        if (response.statusCode() !in 200..299) {
            throw IllegalStateException("List models failed: HTTP ${response.statusCode()} ${response.body().take(300)}")
        }

        val models = JsonParser.parseString(response.body()).asJsonObject
            .getAsJsonArray("models")
            ?.mapNotNull { el ->
                val name = el.asJsonObject.get("name")?.asString ?: return@mapNotNull null
                name.removePrefix("models/")
            }
            ?.filter { it.startsWith("gemini") }
            ?.sorted()
            .orEmpty()
        return models.ifEmpty { suggestedModels() }
    }

    override fun chatStream(
        messages: List<ChatMessage>,
        cancelled: AtomicBoolean,
        onChunk: (String) -> Unit,
    ): String {
        val key = requireApiKey()
        val modelName = model().removePrefix("models/")
        val timeout = timeoutSeconds()
        val url = apiUrl().trimEnd('/') + "/" + modelName +
            ":streamGenerateContent?alt=sse&key=" + URLEncoder.encode(key, StandardCharsets.UTF_8)
        val bodyJson = gson.toJson(buildPayload(messages))

        AiRequestLogger.logHttp(
            provider = id.displayName,
            model = modelName,
            url = url.replace(Regex("key=[^&]+"), "key=***"),
            proxy = proxy(),
            messageCount = messages.size,
            contentChars = messages.sumOf { it.content.length },
            bodyJson = bodyJson,
        )

        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(timeout.toLong()))
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
            .build()

        if (cancelled.get()) {
            throw AiCancelledException()
        }

        val deadlineNanos = System.nanoTime() + Duration.ofSeconds(timeout.toLong()).toNanos()
        val response = try {
            httpClient().send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: HttpTimeoutException) {
            throw IllegalStateException(CommitBundle.message("error.timeout", timeout), e)
        }
        if (response.statusCode() !in 200..299) {
            val err = response.body().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            log.warn("AI Diff Commit: Gemini failed: HTTP ${response.statusCode()} ${err.take(500)}")
            throw IllegalStateException("Chat failed: HTTP ${response.statusCode()} ${err.take(500)}")
        }

        val content = StringBuilder()
        response.body().use { stream ->
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8), 256).use { reader ->
                while (true) {
                    if (cancelled.get()) {
                        throw AiCancelledException()
                    }
                    if (System.nanoTime() > deadlineNanos) {
                        throw IllegalStateException(CommitBundle.message("error.timeout", timeout))
                    }
                    val line = reader.readLine() ?: break
                    extractGeminiDelta(line)?.let { delta ->
                        content.append(delta)
                        onChunk(delta)
                    }
                }
            }
        }
        return content.toString()
    }

    private fun requireApiKey(): String {
        val key = apiKey()
        if (key.isEmpty()) {
            throw IllegalStateException(CommitBundle.message("error.noApiKey"))
        }
        return key
    }

    private fun buildPayload(messages: List<ChatMessage>): JsonObject {
        val systemParts = messages.filter { it.role == "system" }.map { it.content }
        val contents = JsonArray()
        for (msg in messages) {
            if (msg.role == "system") continue
            val role = when (msg.role) {
                "assistant" -> "model"
                else -> "user"
            }
            val part = JsonObject().apply { addProperty("text", msg.content) }
            val parts = JsonArray().apply { add(part) }
            contents.add(JsonObject().apply {
                addProperty("role", role)
                add("parts", parts)
            })
        }
        if (contents.size() == 0) {
            // 兜底：全是 system 时拼成一条 user
            val part = JsonObject().apply { addProperty("text", systemParts.joinToString("\n")) }
            contents.add(JsonObject().apply {
                addProperty("role", "user")
                add("parts", JsonArray().apply { add(part) })
            })
        }

        return JsonObject().apply {
            add("contents", contents)
            if (systemParts.isNotEmpty()) {
                val part = JsonObject().apply { addProperty("text", systemParts.joinToString("\n\n")) }
                add(
                    "system_instruction",
                    JsonObject().apply { add("parts", JsonArray().apply { add(part) }) },
                )
            }
            // 与 AIGitCommit 一致：关掉 thinking，避免拖慢 Commit 场景
            add(
                "generationConfig",
                JsonObject().apply {
                    add(
                        "thinkingConfig",
                        JsonObject().apply { addProperty("thinkingBudget", 0) },
                    )
                },
            )
        }
    }

    private fun extractGeminiDelta(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        return try {
            val root = JsonParser.parseString(payload).asJsonObject
            val candidates = root.getAsJsonArray("candidates") ?: return null
            if (candidates.size() == 0) return null
            val parts = candidates[0].asJsonObject
                .getAsJsonObject("content")
                ?.getAsJsonArray("parts")
                ?: return null
            if (parts.size() == 0) return null
            val text = parts[0].asJsonObject.get("text") ?: return null
            if (text.isJsonNull) null else text.asString.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private fun httpClient(): HttpClient {
        val timeout = timeoutSeconds().toLong()
        val connectSeconds = minOf(30L, timeout).coerceAtLeast(5L)
        val builder = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(connectSeconds))
            .followRedirects(HttpClient.Redirect.NORMAL)
        val proxySpec = proxy()
        if (proxySpec.isNotEmpty()) {
            parseProxy(proxySpec)?.let { builder.proxy(it) }
        }
        return builder.build()
    }

    private fun parseProxy(spec: String): ProxySelector? {
        return try {
            val uri = if ("://" in spec) URI(spec) else URI("http://$spec")
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else 80
            ProxySelector.of(InetSocketAddress(host, port))
        } catch (_: Exception) {
            null
        }
    }
}
