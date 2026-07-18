package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/** OpenAI 官方接口默认值。 */
class ChatGptProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.ChatGPT

    override fun defaultApiUrl(): String = "https://api.openai.com"

    override fun defaultModel(): String = "gpt-4o-mini"

    override fun createKeyUri(): String = "https://platform.openai.com/api-keys"
}
