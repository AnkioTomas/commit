package net.ankio.commit.ai.providers

import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.settings.ProviderId

object AiProviders {
    fun of(id: ProviderId): AiProvider = when (id) {
        ProviderId.ChatGPT -> ChatGptProvider()
        ProviderId.OpenRouter -> OpenRouterProvider()
        ProviderId.Custom -> CustomProvider()
    }

    fun current(): AiProvider = of(CommitSettings.getInstance().currentProvider)
}
