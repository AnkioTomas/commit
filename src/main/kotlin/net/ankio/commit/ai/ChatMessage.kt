package net.ankio.commit.ai

/**
 * OpenAI Chat Completions 风格的一条消息。
 *
 * @property role    通常是 `system` / `user` / `assistant`
 * @property content 文本内容
 */
data class ChatMessage(
    val role: String,
    val content: String,
)
