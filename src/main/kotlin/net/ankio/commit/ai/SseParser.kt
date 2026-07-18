package net.ankio.commit.ai

import com.google.gson.JsonParser

/**
 * 解析 OpenAI / OpenRouter 等兼容接口的 Chat Completions **SSE** 流。
 *
 * 服务端大致长这样：
 * ```
 * data: {"choices":[{"delta":{"content":"Hel"}}]}
 *
 * data: {"choices":[{"delta":{"content":"lo"}}]}
 *
 * data: [DONE]
 * ```
 *
 * 要点：
 * - 按空行（`\\n\\n`）切事件；TCP 分片可能把一行拆开，所以要内部缓冲
 * - 只取 `delta.content`（思考字段 reasoning 忽略，Commit 场景不展示）
 * - 单次流复用一个实例；跨请求先 [reset]
 */
class SseParser {
    /** 尚未凑成完整事件的残留字节 */
    private val buffer = StringBuilder()

    /**
     * 喂入一段原始文本（可以是一行，也可以是一块 buffer）。
     * 每解析出一段可见 content，就回调 [onContent]。
     */
    fun process(chunk: String, onContent: (String) -> Unit) {
        buffer.append(chunk)
        val text = buffer.toString()
        // 只处理到最后一个完整事件分隔符为止，尾巴留待下次
        val lastSep = maxOf(text.lastIndexOf("\n\n"), text.lastIndexOf("\r\n\r\n"))
        if (lastSep < 0) {
            return
        }

        val complete = text.substring(0, lastSep + 2)
        buffer.delete(0, lastSep + 2)

        for (event in complete.split(Regex("\r?\n\r?\n"))) {
            val trimmed = event.trim()
            if (!trimmed.startsWith("data:")) {
                continue
            }
            val payload = trimmed.removePrefix("data:").trim()
            if (payload.isEmpty() || payload == "[DONE]") {
                continue
            }
            extractContent(payload)?.let(onContent)
        }
    }

    fun reset() {
        buffer.clear()
    }

    private fun extractContent(payload: String): String? {
        return try {
            val root = JsonParser.parseString(payload).asJsonObject
            val choices = root.getAsJsonArray("choices") ?: return null
            if (choices.size() == 0) return null
            val delta = choices[0].asJsonObject.getAsJsonObject("delta") ?: return null
            val content = delta.get("content") ?: return null
            if (content.isJsonNull) null else content.asString.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            // 半截 JSON / 非标准字段：忽略这一帧，继续收后续
            null
        }
    }
}
