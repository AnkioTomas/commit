package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

class DeepSeekProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.DeepSeek

    override fun defaultApiUrl(): String = "https://api.deepseek.com"

    override fun defaultModel(): String = "deepseek-chat"

    override fun createKeyUri(): String = "https://platform.deepseek.com/api_keys"

    override fun suggestedModels(): List<String> = listOf("deepseek-chat", "deepseek-reasoner")
}
