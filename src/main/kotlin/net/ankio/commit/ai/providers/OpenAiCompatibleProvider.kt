package net.ankio.commit.ai.providers

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.ankio.commit.ai.AiCancelledException
import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.ai.SseParser
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OpenAI 兼容协议的公共实现（ChatGPT / OpenRouter / Custom 都走这套）。
 *
 * 子类一般只需覆盖默认 URL、模型名；若路径或请求头不同，覆盖：
 * - [modelsPath] / [chatPath]
 * - [extraHeaders]
 * - [buildChatPayload]
 *
 * 流式：`POST /v1/chat/completions` + `stream:true`，响应按 SSE 解析。
 */
abstract class OpenAiCompatibleProvider : AiProvider() {
    private val gson = Gson()

    protected open fun modelsPath(): String = "/v1/models"
    protected open fun chatPath(): String = "/v1/chat/completions"

    /** 厂商额外请求头，例如 OpenRouter 的 Referer */
    protected open fun extraHeaders(): Map<String, String> = emptyMap()

    protected open fun buildChatPayload(messages: List<ChatMessage>): JsonObject {
        return JsonObject().apply {
            addProperty("model", model())
            addProperty("stream", true)
            addProperty("temperature", 0.7)
            val arr = JsonArray()
            messages.forEach { msg ->
                arr.add(JsonObject().apply {
                    addProperty("role", msg.role)
                    addProperty("content", msg.content)
                })
            }
            add("messages", arr)
        }
    }

    override fun listModels(): List<String> {
        val apiKey = apiKey()
        if (apiKey.isEmpty()) {
            throw IllegalStateException("API Key is empty")
        }
        val base = apiUrl()
        if (base.isEmpty()) {
            throw IllegalStateException("API URL is empty")
        }

        val request = HttpRequest.newBuilder()
            .uri(URI.create(base + modelsPath()))
            .timeout(Duration.ofSeconds(60))
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .apply { extraHeaders().forEach { (k, v) -> header(k, v) } }
            .GET()
            .build()

        val response = httpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (response.statusCode() !in 200..299) {
            throw IllegalStateException("List models failed: HTTP ${response.statusCode()} ${response.body().take(300)}")
        }

        val data = JsonParser.parseString(response.body()).asJsonObject.getAsJsonArray("data")
            ?: return emptyList()
        return data.mapNotNull { el ->
            el.asJsonObject.get("id")?.asString
        }.sorted()
    }

    override fun chatStream(
        messages: List<ChatMessage>,
        cancelled: AtomicBoolean,
        onChunk: (String) -> Unit,
    ): String {
        val apiKey = apiKey()
        if (apiKey.isEmpty()) {
            throw IllegalStateException("API Key is empty. Configure it in Settings → Tools → AI Commit.")
        }
        val base = apiUrl()
        if (base.isEmpty()) {
            throw IllegalStateException("API URL is empty. Configure it in Settings → Tools → AI Commit.")
        }
        if (model().isEmpty()) {
            throw IllegalStateException("Model is empty. Configure it in Settings → Tools → AI Commit.")
        }

        val request = HttpRequest.newBuilder()
            .uri(URI.create(base + chatPath()))
            .timeout(Duration.ofMinutes(5))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .apply { extraHeaders().forEach { (k, v) -> header(k, v) } }
            .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(buildChatPayload(messages)), StandardCharsets.UTF_8))
            .build()

        if (cancelled.get()) {
            throw AiCancelledException()
        }

        val response = httpClient().send(request, HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() !in 200..299) {
            val err = response.body().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            throw IllegalStateException("Chat failed: HTTP ${response.statusCode()} ${err.take(500)}")
        }

        val parser = SseParser()
        val content = StringBuilder()
        // 小缓冲 + 按行读：尽快把 SSE 帧交给解析器，避免等满 8KB 才吐出
        response.body().use { stream ->
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8), 256).use { reader ->
                while (true) {
                    if (cancelled.get()) {
                        throw AiCancelledException()
                    }
                    val line = reader.readLine() ?: break
                    parser.process(line + "\n") { delta ->
                        content.append(delta)
                        onChunk(delta)
                    }
                }
                // 流结束时可能缺少最后的空行分隔符，补一个 \n 冲刷
                parser.process("\n") { delta ->
                    content.append(delta)
                    onChunk(delta)
                }
            }
        }
        return content.toString()
    }

    protected fun httpClient(): HttpClient {
        // HTTP/1.1：部分代理对 HTTP/2 流式支持很差
        val builder = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(30))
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
