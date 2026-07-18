package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/** Moonshot AI（Kimi）OpenAI 兼容接口。 */
class KimiProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.Kimi

    override fun defaultApiUrl(): String = "https://api.moonshot.cn"

    override fun defaultModel(): String = "kimi-latest"

    override fun createKeyUri(): String = "https://platform.moonshot.cn/console/api-keys"

    override fun suggestedModels(): List<String> = listOf(
        "kimi-latest",
        "kimi-k2-0905-preview",
        "kimi-k1.5-preview",
        "moonshot-v1-8k",
        "moonshot-v1-32k",
        "moonshot-v1-128k",
    )
}
