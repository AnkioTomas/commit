package net.ankio.commit.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service

@Service(Service.Level.APP)
@State(name = "AiCommitSettings", storages = [Storage("aiCommitSettings.xml")])
class CommitSettings : PersistentStateComponent<CommitSettings.State> {

    data class State(
        var currentProvider: String = ProviderId.ChatGPT.displayName,
        var chatgpt: ProviderCredentials = ProviderCredentials(),
        var openrouter: ProviderCredentials = ProviderCredentials(),
        var custom: ProviderCredentials = ProviderCredentials(),
        var globalPrompt: String = "",
        var language: String = "zh-CN",
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    var currentProvider: ProviderId
        get() = ProviderId.fromDisplayName(state.currentProvider)
        set(value) {
            state.currentProvider = value.displayName
        }

    var globalPrompt: String
        get() = state.globalPrompt
        set(value) {
            state.globalPrompt = value
        }

    var language: String
        get() = state.language
        set(value) {
            state.language = value
        }

    fun credentials(provider: ProviderId = currentProvider): ProviderCredentials {
        return when (provider) {
            ProviderId.ChatGPT -> state.chatgpt
            ProviderId.OpenRouter -> state.openrouter
            ProviderId.Custom -> state.custom
        }
    }

    fun setCredentials(provider: ProviderId, credentials: ProviderCredentials) {
        when (provider) {
            ProviderId.ChatGPT -> state.chatgpt = credentials
            ProviderId.OpenRouter -> state.openrouter = credentials
            ProviderId.Custom -> state.custom = credentials
        }
    }

    companion object {
        fun getInstance(): CommitSettings = service()
    }
}
