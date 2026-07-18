package net.ankio.commit.ai.providers

import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.settings.ProviderId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * AI 提供商契约。
 *
 * 每个厂商一个实现类：自己管默认 Base URL / 模型 / 申请 Key 的页面；
 * 请求协议不同就在子类里覆盖，不要再往中央 when 表里堆分支。
 *
 * 凭据从 [CommitSettings] 读；配置为空时回退 [defaultApiUrl] / [defaultModel]。
 */
abstract class AiProvider {
    abstract val id: ProviderId

    /** 未配置时使用的 API Base URL（不要带 `/v1/...`） */
    abstract fun defaultApiUrl(): String

    abstract fun defaultModel(): String

    /** 「获取 API Key」按钮打开的网页；无申请页可返回空 */
    abstract fun createKeyUri(): String

    /** 本地 / 无需 Key 的供应商返回 false（如 Ollama） */
    open fun requiresApiKey(): Boolean = true

    /** 刷新模型失败或不支持列表接口时，设置页可回退到这些推荐值 */
    open fun suggestedModels(): List<String> =
        listOf(defaultModel()).filter { it.isNotEmpty() }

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

    /** AI 请求最大等待秒数（连接 + 完整流式响应） */
    fun timeoutSeconds(): Int = settings.timeoutSeconds

    /** `GET {base}/v1/models` 一类接口，供设置页刷新模型列表 */
    abstract fun listModels(): List<String>

    /**
     * 流式对话。
     *
     * @param cancelled 为 true 时尽快中断并抛 [net.ankio.commit.ai.AiCancelledException]
     * @param onChunk   每收到一段 content delta 回调一次（后台线程）
     * @return 完整拼接后的文本
     */
    abstract fun chatStream(
        messages: List<ChatMessage>,
        cancelled: AtomicBoolean,
        onChunk: (String) -> Unit,
    ): String
}
