package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

class SiliconFlowProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.SiliconFlow

    override fun defaultApiUrl(): String = "https://api.siliconflow.cn"

    override fun defaultModel(): String = "deepseek-ai/DeepSeek-V3"

    override fun createKeyUri(): String = "https://cloud.siliconflow.cn/account/ak"

    override fun suggestedModels(): List<String> = listOf(
        "deepseek-ai/DeepSeek-V3",
        "deepseek-ai/DeepSeek-V2.5",
        "Qwen/Qwen2.5-Coder-32B-Instruct",
    )
}
