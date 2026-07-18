package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/**
 * OpenRouter：协议仍是 OpenAI 兼容，但 Base URL 不同，且建议带 Referer / Title 头。
 */
class OpenRouterProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.OpenRouter

    override fun defaultApiUrl(): String = "https://openrouter.ai/api"

    override fun defaultModel(): String = "openrouter/auto"

    override fun createKeyUri(): String = "https://openrouter.ai/keys"

    override fun extraHeaders(): Map<String, String> = mapOf(
        "HTTP-Referer" to "https://github.com/ankio/commit",
        "X-Title" to "AI Diff Commit",
    )
}
