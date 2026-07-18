package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/** 阿里云百炼（DashScope）OpenAI 兼容模式。 */
class AliyunBailianProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.AliyunBailian

    override fun defaultApiUrl(): String = "https://dashscope.aliyuncs.com/compatible-mode"

    override fun defaultModel(): String = "qwen-plus"

    override fun createKeyUri(): String =
        "https://help.aliyun.com/zh/model-studio/developer-reference/get-api-key"

    override fun suggestedModels(): List<String> = listOf("qwen-plus", "qwen-turbo", "qwen-max")
}
