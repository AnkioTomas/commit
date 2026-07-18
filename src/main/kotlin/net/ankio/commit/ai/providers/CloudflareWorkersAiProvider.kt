package net.ankio.commit.ai.providers

import net.ankio.commit.settings.ProviderId

/**
 * Cloudflare Workers AI（OpenAI 兼容）。
 * 请把默认 URL 里的 `{account_id}` 换成真实 Account ID。
 */
class CloudflareWorkersAiProvider : OpenAiCompatibleProvider() {
    override val id: ProviderId = ProviderId.CloudflareWorkersAI

    override fun defaultApiUrl(): String =
        "https://api.cloudflare.com/client/v4/accounts/{account_id}/ai"

    override fun defaultModel(): String = "@cf/meta/llama-3.1-70b-instruct"

    override fun createKeyUri(): String =
        "https://developers.cloudflare.com/workers-ai/get-started/rest-api"

    override fun suggestedModels(): List<String> = listOf(
        "@cf/meta/llama-3.1-70b-instruct",
        "@cf/meta/llama-3.1-8b-instruct",
    )
}
