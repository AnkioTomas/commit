package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/** 火山引擎方舟（路径是 /api/v3，不是 /v1）。 */
class VolcEngineProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.VolcEngine

    override fun defaultApiUrl(): String = "https://ark.cn-beijing.volces.com/api/v3"

    override fun defaultModel(): String = "deepseek-v3-241226"

    override fun createKeyUri(): String =
        "https://console.volcengine.com/ark/region:ark+cn-beijing/apiKey"

    override fun modelsPath(): String = "/models"

    override fun chatPath(): String = "/chat/completions"

    override fun suggestedModels(): List<String> = listOf("deepseek-v3-241226")
}
