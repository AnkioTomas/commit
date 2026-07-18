package net.ankio.commit.ai.providers

import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.settings.ProviderId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * AI provider contract. Each vendor owns defaults and may override request behaviour.
 */
abstract class AiProvider {
    abstract val id: ProviderId

    abstract fun defaultApiUrl(): String
    abstract fun defaultModel(): String
    abstract fun createKeyUri(): String

    protected val settings: CommitSettings
        get() = CommitSettings.getInstance()

    fun apiKey(): String = settings.credentials(id).apiKey.trim()

    fun apiUrl(): String {
        val configured = settings.credentials(id).apiUrl.trim()
        return configured.ifEmpty { defaultApiUrl() }.trimEnd('/')
    }

    fun model(): String {
        val configured = settings.credentials(id).apiModel.trim()
        return configured.ifEmpty { defaultModel() }
    }

    fun proxy(): String = settings.credentials(id).proxy.trim()

    abstract fun listModels(): List<String>

    abstract fun chatStream(
        messages: List<ChatMessage>,
        cancelled: AtomicBoolean,
        onChunk: (String) -> Unit,
    ): String
}
