package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/**
 * 任意 OpenAI 兼容端点（自建 / 第三方网关）。
 * 没有内置默认 URL/模型，必须在 Settings 里填全。
 */
class CustomProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.Custom

    override fun defaultApiUrl(): String = ""

    override fun defaultModel(): String = ""

    override fun createKeyUri(): String = ""
}
