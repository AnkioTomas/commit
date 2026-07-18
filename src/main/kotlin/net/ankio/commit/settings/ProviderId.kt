package net.ankio.commit.settings

/**
 * AI 提供商标识。
 *
 * @property displayName 设置页下拉显示名
 * @property storageKey  持久化时用的内部键（目前凭据按字段拆开存，此键便于扩展）
 */
enum class ProviderId(val displayName: String, val storageKey: String) {
    ChatGPT("ChatGPT", "chatgpt"),
    OpenRouter("OpenRouter", "openrouter"),
    Custom("Custom", "custom");

    companion object {
        fun fromDisplayName(name: String): ProviderId =
            entries.find { it.displayName == name } ?: ChatGPT

        fun fromStorageKey(key: String): ProviderId =
            entries.find { it.storageKey == key } ?: ChatGPT
    }
}
