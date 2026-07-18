package net.ankio.commit.settings

/**
 * AI 提供商标识（对齐 AIGitCommit 的供应商列表）。
 *
 * @property displayName 设置页下拉显示名
 * @property storageKey  持久化键
 */
enum class ProviderId(val displayName: String, val storageKey: String) {
    Gemini("Gemini", "gemini"),
    DeepSeek("DeepSeek", "deepseek"),
    ChatGPT("OpenAI API", "chatgpt"),
    Custom("OpenAI Compatible", "custom"),
    OpenRouter("OpenRouter", "openrouter"),
    Ollama("Ollama", "ollama"),
    AliyunBailian("阿里云百炼", "aliyunBailian"),
    SiliconFlow("SiliconFlow", "siliconFlow"),
    VolcEngine("火山引擎", "volcEngine"),
    CloudflareWorkersAI("Cloudflare Workers AI", "cloudflare"),
    Kimi("Kimi", "kimi");

    companion object {
        fun fromDisplayName(name: String): ProviderId =
            entries.find { it.displayName == name }
                ?: when (name) {
                    // 旧版显示名兼容
                    "ChatGPT" -> ChatGPT
                    "Custom" -> Custom
                    "OpenRouter" -> OpenRouter
                    "阿里云百炼(Model Hub)" -> AliyunBailian
                    "SiliconFlow(Model Hub)" -> SiliconFlow
                    "火山引擎(VolcEngine)" -> VolcEngine
                    "Kimi(Moonshot AI)" -> Kimi
                    else -> ChatGPT
                }

        fun fromStorageKey(key: String): ProviderId =
            entries.find { it.storageKey == key } ?: ChatGPT
    }
}
