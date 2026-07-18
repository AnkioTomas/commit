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
 * 凭据按 [ProviderCredentialsEntry] 列表存放；旧版 chatgpt/openrouter/custom 字段在 [loadState] 迁移。
 */
@Service(Service.Level.APP)
@State(name = "AiCommitSettings", storages = [Storage("aiCommitSettings.xml")])
class CommitSettings : PersistentStateComponent<CommitSettings.State> {

    /** 真正写入磁盘的结构；字段名变更要考虑兼容旧配置。 */
    data class State(
        var currentProvider: String = ProviderId.ChatGPT.displayName,
        /** 新版：所有 Provider 凭据 */
        var providerEntries: MutableList<ProviderCredentialsEntry> = mutableListOf(),
        // —— 旧字段：仅用于迁移，新写入不再依赖 ——
        var chatgpt: ProviderCredentials = ProviderCredentials(),
        var openrouter: ProviderCredentials = ProviderCredentials(),
        var custom: ProviderCredentials = ProviderCredentials(),
        /** 全局提示词；项目有 commit-prompt.txt 时不会用到它 */
        var globalPrompt: String = "",
        /** 填进提示词模板的 {language} */
        var language: String = "zh-CN",
        /**
         * AI 请求最大等待秒数（连接 + 流式读完）。
         * 旧配置缺字段时用默认 300，不破坏已有用户。
         */
        var timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
        migrateLegacyCredentials()
        // 旧显示名 → 新显示名
        state.currentProvider = ProviderId.fromDisplayName(state.currentProvider).displayName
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

    /** 已夹紧到 [MIN_TIMEOUT_SECONDS]..[MAX_TIMEOUT_SECONDS] */
    var timeoutSeconds: Int
        get() = state.timeoutSeconds.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)
        set(value) {
            state.timeoutSeconds = value.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)
        }

    fun credentials(provider: ProviderId = currentProvider): ProviderCredentials {
        val entry = state.providerEntries.find { it.id == provider.storageKey }
        return if (entry != null) {
            entry.toCredentials()
        } else {
            val blank = ProviderCredentials()
            state.providerEntries.add(ProviderCredentialsEntry.from(provider.storageKey, blank))
            blank
        }
    }

    fun setCredentials(provider: ProviderId, credentials: ProviderCredentials) {
        val existing = state.providerEntries.find { it.id == provider.storageKey }
        if (existing != null) {
            existing.apiKey = credentials.apiKey
            existing.apiUrl = credentials.apiUrl
            existing.apiModel = credentials.apiModel
            existing.proxy = credentials.proxy
        } else {
            state.providerEntries.add(ProviderCredentialsEntry.from(provider.storageKey, credentials))
        }
    }

    private fun migrateLegacyCredentials() {
        fun migrate(key: String, legacy: ProviderCredentials) {
            if (legacy.apiKey.isEmpty() && legacy.apiUrl.isEmpty() &&
                legacy.apiModel.isEmpty() && legacy.proxy.isEmpty()
            ) {
                return
            }
            if (state.providerEntries.any { it.id == key }) {
                return
            }
            state.providerEntries.add(ProviderCredentialsEntry.from(key, legacy))
        }
        migrate(ProviderId.ChatGPT.storageKey, state.chatgpt)
        migrate(ProviderId.OpenRouter.storageKey, state.openrouter)
        migrate(ProviderId.Custom.storageKey, state.custom)
    }

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 300
        const val MIN_TIMEOUT_SECONDS = 5
        const val MAX_TIMEOUT_SECONDS = 3600

        fun getInstance(): CommitSettings = service()
    }
}

/** 可被 XML 序列化的凭据条目（避免 Map 丢字段）。 */
data class ProviderCredentialsEntry(
    var id: String = "",
    var apiKey: String = "",
    var apiUrl: String = "",
    var apiModel: String = "",
    var proxy: String = "",
) {
    fun toCredentials(): ProviderCredentials =
        ProviderCredentials(apiKey = apiKey, apiUrl = apiUrl, apiModel = apiModel, proxy = proxy)

    companion object {
        fun from(id: String, credentials: ProviderCredentials): ProviderCredentialsEntry =
            ProviderCredentialsEntry(
                id = id,
                apiKey = credentials.apiKey,
                apiUrl = credentials.apiUrl,
                apiModel = credentials.apiModel,
                proxy = credentials.proxy,
            )
    }
}
