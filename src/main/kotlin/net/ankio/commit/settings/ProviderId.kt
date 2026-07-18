package net.ankio.commit.settings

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
