package net.ankio.commit.ui

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBPasswordField
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.JBUI
import net.ankio.commit.CommitBundle
import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.ai.providers.AiProviders
import net.ankio.commit.prompt.PromptResolver
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.settings.ProviderCredentials
import net.ankio.commit.settings.ProviderId
import java.awt.Dimension
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel

/**
 * Settings → Tools → AI Diff Commit。
 *
 * 页面能力：
 * - 配置 Provider / Key / URL / Model / Proxy / Language
 * - 刷新模型列表、测试连通性（用表单里尚未 Apply 的值临时试连）
 * - 编辑全局提示词；只读展示内置默认提示词，可一键拷贝
 *
 * [providerDrafts]：切换 Provider 下拉时，各家凭据先缓存在内存，点 Apply 才写盘。
 */
class CommitSettingsConfigurable : Configurable {
    private val settings = CommitSettings.getInstance()
    /** 编辑中的草稿凭据（按 Provider 分开），避免切换下拉丢失未保存输入 */
    private val providerDrafts = mutableMapOf<ProviderId, ProviderCredentials>()

    private val providerCombo = ComboBox(ProviderId.entries.map { it.displayName }.toTypedArray())
    private val apiKeyField = JBPasswordField()
    private val apiUrlField = JBTextField()
    private val proxyField = JBTextField()
    private val modelCombo = ComboBox<String>().apply { isEditable = true }
    private val languageField = JBTextField()
    private val timeoutSpinner = JSpinner(
        SpinnerNumberModel(
            CommitSettings.DEFAULT_TIMEOUT_SECONDS,
            CommitSettings.MIN_TIMEOUT_SECONDS,
            CommitSettings.MAX_TIMEOUT_SECONDS,
            5,
        ),
    )
    private val globalPromptArea = JBTextArea(10, 60).apply {
        lineWrap = true
        wrapStyleWord = true
        emptyText.text = CommitBundle.message("settings.prompt.empty")
    }
    /** 内置 commit-prompt.txt，只读展示 */
    private val defaultPromptArea = JBTextArea(10, 60).apply {
        lineWrap = true
        wrapStyleWord = true
        isEditable = false
    }

    private var loadedProvider: ProviderId = settings.currentProvider
    private var panel: JComponent? = null
    /** 防止连续狂点 Test Connection */
    private var testing = false

    override fun getDisplayName(): String = CommitBundle.message("settings.displayName")

    override fun createComponent(): JComponent {
        if (panel == null) {
            resetFromSettings()
            defaultPromptArea.text = PromptResolver.bundledPrompt()
            providerCombo.addActionListener {
                val selected = ProviderId.fromDisplayName(providerCombo.selectedItem as String)
                if (selected != loadedProvider) {
                    saveCurrentProviderFields(loadedProvider)
                    loadedProvider = selected
                    loadProviderFields(selected)
                }
            }
            panel = panel {
                group(CommitBundle.message("settings.group.provider")) {
                    row(CommitBundle.message("settings.provider")) {
                        cell(providerCombo).align(AlignX.FILL)
                    }
                    row(CommitBundle.message("settings.apiKey")) {
                        cell(apiKeyField).align(AlignX.FILL)
                        cell(JButton(CommitBundle.message("settings.getApiKey")).apply {
                            addActionListener {
                                val provider = ProviderId.fromDisplayName(providerCombo.selectedItem as String)
                                val uri = AiProviders.of(provider).createKeyUri()
                                if (uri.isNotEmpty()) BrowserUtil.browse(uri)
                                else {
                                    Messages.showInfoMessage(
                                        providerCombo,
                                        CommitBundle.message("settings.noCustomKeyUrl"),
                                        CommitBundle.message("settings.displayName"),
                                    )
                                }
                            }
                        })
                    }
                    row(CommitBundle.message("settings.apiUrl")) {
                        cell(apiUrlField).align(AlignX.FILL)
                            .comment(CommitBundle.message("settings.apiUrl.comment"))
                    }
                    row(CommitBundle.message("settings.proxy")) {
                        cell(proxyField).align(AlignX.FILL)
                            .comment(CommitBundle.message("settings.proxy.comment"))
                    }
                    row(CommitBundle.message("settings.model")) {
                        cell(modelCombo).align(AlignX.FILL)
                        cell(JButton(CommitBundle.message("settings.refreshModels")).apply {
                            addActionListener { refreshModels() }
                        })
                    }
                    row(CommitBundle.message("settings.language")) {
                        cell(languageField).align(AlignX.FILL)
                            .comment(CommitBundle.message("settings.language.comment"))
                    }
                    row(CommitBundle.message("settings.timeout")) {
                        cell(timeoutSpinner)
                            .comment(
                                CommitBundle.message(
                                    "settings.timeout.comment",
                                    CommitSettings.MIN_TIMEOUT_SECONDS,
                                    CommitSettings.MAX_TIMEOUT_SECONDS,
                                    CommitSettings.DEFAULT_TIMEOUT_SECONDS,
                                ),
                            )
                    }
                    row {
                        cell(JButton(CommitBundle.message("settings.testConnection")).apply {
                            addActionListener { testConnection() }
                        })
                            .comment(CommitBundle.message("settings.testConnection.comment"))
                    }
                }
                group(CommitBundle.message("settings.group.globalPrompt")) {
                    row {
                        comment(CommitBundle.message("settings.globalPrompt.comment"))
                    }
                    row {
                        cell(JBScrollPane(globalPromptArea).apply {
                            preferredSize = Dimension(500, 180)
                            border = JBUI.Borders.empty()
                        }).align(AlignX.FILL)
                    }
                    row {
                        cell(JButton(CommitBundle.message("settings.copyBuiltinPrompt")).apply {
                            addActionListener {
                                globalPromptArea.text = PromptResolver.bundledPrompt()
                            }
                        })
                    }
                }
                group(CommitBundle.message("settings.group.defaultPrompt")) {
                    row {
                        cell(JBScrollPane(defaultPromptArea).apply {
                            preferredSize = Dimension(500, 200)
                            border = JBUI.Borders.empty()
                        }).align(AlignX.FILL)
                            .comment(CommitBundle.message("settings.defaultPrompt.comment"))
                    }
                }
            }
        }
        return panel!!
    }

    override fun isModified(): Boolean {
        saveCurrentProviderFields(loadedProvider)
        if (ProviderId.fromDisplayName(providerCombo.selectedItem as String) != settings.currentProvider) {
            return true
        }
        if (languageField.text != settings.language) return true
        if ((timeoutSpinner.value as Int) != settings.timeoutSeconds) return true
        if (globalPromptArea.text != settings.globalPrompt) return true
        for (provider in ProviderId.entries) {
            val ui = providerDrafts[provider] ?: continue
            val stored = settings.credentials(provider)
            if (ui.apiKey != stored.apiKey ||
                ui.apiUrl != stored.apiUrl ||
                ui.apiModel != stored.apiModel ||
                ui.proxy != stored.proxy
            ) {
                return true
            }
        }
        return false
    }

    override fun apply() {
        saveCurrentProviderFields(loadedProvider)
        settings.currentProvider = ProviderId.fromDisplayName(providerCombo.selectedItem as String)
        settings.language = languageField.text.trim().ifEmpty { "zh-CN" }
        settings.timeoutSeconds = timeoutSpinner.value as Int
        settings.globalPrompt = globalPromptArea.text
        for (provider in ProviderId.entries) {
            providerDrafts[provider]?.let { settings.setCredentials(provider, it) }
        }
    }

    override fun reset() {
        resetFromSettings()
        defaultPromptArea.text = PromptResolver.bundledPrompt()
    }

    private fun resetFromSettings() {
        providerDrafts.clear()
        ProviderId.entries.forEach { providerDrafts[it] = settings.credentials(it).copy() }
        loadedProvider = settings.currentProvider
        providerCombo.selectedItem = loadedProvider.displayName
        languageField.text = settings.language
        timeoutSpinner.value = settings.timeoutSeconds
        globalPromptArea.text = settings.globalPrompt
        loadProviderFields(loadedProvider)
    }

    private fun loadProviderFields(provider: ProviderId) {
        val instance = AiProviders.of(provider)
        val creds = providerDrafts.getOrPut(provider) { settings.credentials(provider).copy() }
        apiKeyField.text = creds.apiKey
        apiUrlField.text = creds.apiUrl.ifEmpty { instance.defaultApiUrl() }
        proxyField.text = creds.proxy
        val model = creds.apiModel.ifEmpty { instance.defaultModel() }
        modelCombo.model = DefaultComboBoxModel(arrayOf(model))
        modelCombo.selectedItem = model
    }

    private fun saveCurrentProviderFields(provider: ProviderId) {
        val defaultUrl = AiProviders.of(provider).defaultApiUrl()
        val url = apiUrlField.text.trim()
        providerDrafts[provider] = ProviderCredentials(
            apiKey = String(apiKeyField.password),
            apiUrl = if (url == defaultUrl) "" else url,
            apiModel = (modelCombo.selectedItem as? String)?.trim().orEmpty(),
            proxy = proxyField.text.trim(),
        )
    }

    /**
     * 把表单草稿临时写进 [CommitSettings]，跑完 [action] 再还原。
     * 这样「Refresh / Test」能用当前输入，又不会在用户没点 Apply 时污染持久化配置。
     */
    private fun withTemporaryCredentials(action: (ProviderId) -> Unit) {
        saveCurrentProviderFields(loadedProvider)
        val provider = loadedProvider
        val draft = providerDrafts[provider] ?: return
        val previous = settings.credentials(provider).copy()
        val previousProvider = settings.currentProvider
        val previousTimeout = settings.timeoutSeconds
        settings.setCredentials(provider, draft)
        settings.currentProvider = provider
        settings.timeoutSeconds = timeoutSpinner.value as Int
        try {
            action(provider)
        } finally {
            settings.setCredentials(provider, previous)
            settings.currentProvider = previousProvider
            settings.timeoutSeconds = previousTimeout
        }
    }

    private fun refreshModels() {
        val parent = panel ?: return
        // Settings 是模态窗：必须绑到该窗的 ModalityState，否则弹窗会等关掉设置才出现
        val modality = ModalityState.stateForComponent(parent)
        val title = CommitBundle.message("settings.displayName")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                lateinit var models: List<String>
                var listError: String? = null
                withTemporaryCredentials { provider ->
                    val instance = AiProviders.of(provider)
                    try {
                        models = instance.listModels().ifEmpty { instance.suggestedModels() }
                    } catch (t: Throwable) {
                        models = instance.suggestedModels()
                        listError = t.message ?: t.toString()
                    }
                }
                ApplicationManager.getApplication().invokeLater({
                    val current = (modelCombo.selectedItem as? String).orEmpty()
                    modelCombo.model = DefaultComboBoxModel(models.toTypedArray())
                    when {
                        current.isNotEmpty() -> modelCombo.selectedItem = current
                        models.isNotEmpty() -> modelCombo.selectedItem = models.first()
                    }
                    if (listError != null) {
                        Messages.showErrorDialog(parent, listError, title)
                    } else {
                        Messages.showInfoMessage(
                            parent,
                            CommitBundle.message("settings.models.loaded", models.size),
                            title,
                        )
                    }
                }, modality)
            } catch (t: Throwable) {
                ApplicationManager.getApplication().invokeLater({
                    Messages.showErrorDialog(parent, t.message ?: t.toString(), title)
                }, modality)
            }
        }
    }

    /** 发一句极短 chat，验证 Key / URL / 模型 / 代理是否真能通 */
    private fun testConnection() {
        val parent = panel ?: return
        if (testing) {
            return
        }
        testing = true
        val modality = ModalityState.stateForComponent(parent)
        val title = CommitBundle.message("settings.displayName")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                lateinit var reply: String
                lateinit var modelName: String
                withTemporaryCredentials { provider ->
                    val instance = AiProviders.of(provider)
                    modelName = instance.model()
                    reply = instance.chatStream(
                        messages = listOf(
                            ChatMessage(
                                "user",
                                "Reply with exactly one word: pong",
                            ),
                        ),
                        cancelled = AtomicBoolean(false),
                        onChunk = {},
                    ).trim()
                }
                ApplicationManager.getApplication().invokeLater({
                    testing = false
                    val preview = reply.ifEmpty {
                        CommitBundle.message("settings.connection.emptyReply")
                    }.take(500)
                    Messages.showInfoMessage(
                        parent,
                        CommitBundle.message("settings.connection.ok", modelName, preview),
                        title,
                    )
                }, modality)
            } catch (t: Throwable) {
                ApplicationManager.getApplication().invokeLater({
                    testing = false
                    Messages.showErrorDialog(
                        parent,
                        CommitBundle.message("settings.connection.failed", t.message ?: t),
                        title,
                    )
                }, modality)
            }
        }
    }
}
