package net.ankio.commit.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service

/**
 * 应用级设置（跟 IDE 走，不跟某个项目走）。
 *
 * 持久化文件：`aiCommitSettings.xml`（IDE config 目录下）。
 * 各 Provider 凭据分开字段存放，避免 Map 序列化丢数据。
 */
@Service(Service.Level.APP)
@State(name = "AiCommitSettings", storages = [Storage("aiCommitSettings.xml")])
class CommitSettings : PersistentStateComponent<CommitSettings.State> {

    /** 真正写入磁盘的结构；字段名变更要考虑兼容旧配置。 */
    data class State(
        var currentProvider: String = ProviderId.ChatGPT.displayName,
        var chatgpt: ProviderCredentials = ProviderCredentials(),
        var openrouter: ProviderCredentials = ProviderCredentials(),
        var custom: ProviderCredentials = ProviderCredentials(),
        /** 全局提示词；项目有 commit-prompt.txt 时不会用到它 */
        var globalPrompt: String = "",
        /** 填进提示词模板的 {language} */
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
