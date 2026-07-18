package net.ankio.commit.ai.providers

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.Logger
import net.ankio.commit.CommitBundle
import net.ankio.commit.ai.AiCancelledException
import net.ankio.commit.ai.AiRequestLogger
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
import java.net.http.HttpTimeoutException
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
 *
 * 日志：`idea.log` 搜 `AI HTTP`；不会打印 API Key。
 */
abstract class OpenAiCompatibleProvider : AiProvider() {
    private val gson = Gson()
    private val log = Logger.getInstance(javaClass)

    protected open fun modelsPath(): String = "/v1/models"
    protected open fun chatPath(): String = "/v1/chat/completions"

    /** 厂商额外请求头，例如 OpenRouter 的 Referer */
    protected open fun extraHeaders(): Map<String, String> = emptyMap()

    protected open fun buildChatPayload(messages: List<ChatMessage>): Any {
        return ChatRequest(
            model = model(),
            stream = true,
            temperature = 0.7,
            messages = messages
        )
    }

    protected data class ChatRequest(
        val model: String,
        val stream: Boolean,
        val temperature: Double,
        val messages: List<ChatMessage>
    )

    /** 解析后的 Base URL；若仍含 `{placeholder}` 则快速失败 */
    protected fun resolvedApiUrl(): String {
        val url = apiUrl()
        val placeholder = Regex("\\{[^}]+\\}").find(url)?.value
        if (placeholder != null) {
            throw IllegalStateException(
                CommitBundle.message("error.urlPlaceholder", id.displayName, placeholder),
            )
        }
        if (url.isEmpty()) {
            throw IllegalStateException(CommitBundle.message("error.urlRequired", id.displayName))
        }
        return url
    }

    private fun HttpRequest.Builder.applyAuthAndExtras(): HttpRequest.Builder {
        val key = apiKey()
        if (key.isNotEmpty()) {
            header("Authorization", "Bearer $key")
        }
        extraHeaders().forEach { (k, v) -> header(k, v) }
        return this
    }

    override fun listModels(): List<String> {
        val timeout = timeoutSeconds()
        val request = HttpRequest.newBuilder()
            .uri(URI.create(resolvedApiUrl() + modelsPath()))
            .timeout(Duration.ofSeconds(timeout.toLong()))
            .header("Accept", "application/json")
            .applyAuthAndExtras()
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

        val data = JsonParser.parseString(response.body()).asJsonObject.getAsJsonArray("data")
            ?: return suggestedModels()
        val models = data.mapNotNull { el ->
            el.asJsonObject.get("id")?.asString
        }.sorted()
        return models.ifEmpty { suggestedModels() }
    }

    override fun chatStream(
        messages: List<ChatMessage>,
        cancelled: AtomicBoolean,
        onChunk: (String) -> Unit,
    ): String {
        val url = resolvedApiUrl() + chatPath()
        val timeout = timeoutSeconds()
        val bodyJson = gson.toJson(buildChatPayload(messages))
        val contentChars = messages.sumOf { it.content.length }
        // 完整 body 写入 ai-commit-*.log；idea.log 只留 WARN 一行（含路径）
        AiRequestLogger.logHttp(
            provider = id.displayName,
            model = model(),
            url = url,
            proxy = proxy(),
            messageCount = messages.size,
            contentChars = contentChars,
            bodyJson = bodyJson,
        )

        val request = HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(timeout.toLong()))
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .applyAuthAndExtras()
            .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
            .build()
        if (cancelled.get()) {
            throw AiCancelledException()
        }

        // HttpRequest.timeout 对流式 ofInputStream 往往只管到响应头；读 body 另用墙钟截止
        val deadlineNanos = System.nanoTime() + Duration.ofSeconds(timeout.toLong()).toNanos()
        val response = try {
            httpClient().send(request, HttpResponse.BodyHandlers.ofInputStream())
        } catch (e: HttpTimeoutException) {
            throw IllegalStateException(CommitBundle.message("error.timeout", timeout), e)
        }
        if (response.statusCode() !in 200..299) {
            val err = response.body().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            log.warn("AI Diff Commit: HTTP chatStream failed: HTTP ${response.statusCode()} ${err.take(500)}")
            throw IllegalStateException("Chat failed: HTTP ${response.statusCode()} ${err.take(500)}")
        }
        log.warn("AI Diff Commit: HTTP chatStream connected: HTTP ${response.statusCode()} timeout=${timeout}s")

        val parser = SseParser()
        val content = StringBuilder()
        // 小缓冲 + 按行读：尽快把 SSE 帧交给解析器，避免等满 8KB 才吐出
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
        val timeout = timeoutSeconds().toLong()
        // 连接超时不超过总超时，且默认别拖太久
        val connectSeconds = minOf(30L, timeout).coerceAtLeast(5L)
        // HTTP/1.1：部分代理对 HTTP/2 流式支持很差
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
