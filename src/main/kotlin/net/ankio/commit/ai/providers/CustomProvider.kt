package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/** Any OpenAI-compatible endpoint; no baked-in defaults. */
class CustomProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.Custom

    override fun defaultApiUrl(): String = ""

    override fun defaultModel(): String = ""

    override fun createKeyUri(): String = ""
}
