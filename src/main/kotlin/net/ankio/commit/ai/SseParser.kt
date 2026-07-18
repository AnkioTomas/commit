package net.ankio.commit.ai

import com.google.gson.JsonParser

/**
 * Parses OpenAI-compatible Chat Completions SSE streams.
 * Accumulates incomplete frames across chunks; emits content deltas only.
 */
class SseParser {
    private val buffer = StringBuilder()

    fun process(chunk: String, onContent: (String) -> Unit) {
        buffer.append(chunk)
        val text = buffer.toString()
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
            null
        }
    }
}
