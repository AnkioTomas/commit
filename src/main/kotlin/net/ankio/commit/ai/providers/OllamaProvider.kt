package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/**
 * 本地 Ollama。走官方 OpenAI 兼容接口（`/v1/chat/completions`），不需要 API Key。
 */
class OllamaProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.Ollama

    override fun defaultApiUrl(): String = "http://localhost:11434"

    override fun defaultModel(): String = "qwen2.5:14b"

    override fun createKeyUri(): String = "https://ollama.com"

    override fun requiresApiKey(): Boolean = false

    override fun suggestedModels(): List<String> = listOf("qwen2.5:14b", "llama3.2:3b")
}
