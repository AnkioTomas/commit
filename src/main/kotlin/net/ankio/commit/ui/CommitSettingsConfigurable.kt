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
import net.ankio.commit.ai.providers.AiProviders
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.settings.ProviderCredentials
import net.ankio.commit.settings.ProviderId
import java.awt.Dimension
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JComponent

class CommitSettingsConfigurable : Configurable {
    private val settings = CommitSettings.getInstance()
    private val providerDrafts = mutableMapOf<ProviderId, ProviderCredentials>()

    private val providerCombo = ComboBox(ProviderId.entries.map { it.displayName }.toTypedArray())
    private val apiKeyField = JBPasswordField()
    private val apiUrlField = JBTextField()
    private val proxyField = JBTextField()
    private val modelCombo = ComboBox<String>().apply { isEditable = true }
    private val languageField = JBTextField()
    private val globalPromptArea = JBTextArea(12, 60).apply {
        lineWrap = true
        wrapStyleWord = true
    }

    private var loadedProvider: ProviderId = settings.currentProvider
    private var panel: JComponent? = null

    override fun getDisplayName(): String = "AI Commit"

    override fun createComponent(): JComponent {
        if (panel == null) {
            resetFromSettings()
            providerCombo.addActionListener {
                val selected = ProviderId.fromDisplayName(providerCombo.selectedItem as String)
                if (selected != loadedProvider) {
                    saveCurrentProviderFields(loadedProvider)
                    loadedProvider = selected
                    loadProviderFields(selected)
                }
            }
            panel = panel {
                group("Provider") {
                    row("Provider:") {
                        cell(providerCombo).align(AlignX.FILL)
                    }
                    row("API Key:") {
                        cell(apiKeyField).align(AlignX.FILL)
                        cell(JButton("Get API Key").apply {
                            addActionListener {
                                val provider = ProviderId.fromDisplayName(providerCombo.selectedItem as String)
                                val uri = AiProviders.of(provider).createKeyUri()
                                if (uri.isNotEmpty()) BrowserUtil.browse(uri)
                                else {
                                    Messages.showInfoMessage(
                                        providerCombo,
                                        "No default key URL for Custom provider.",
                                        "AI Commit",
                                    )
                                }
                            }
                        })
                    }
                    row("API URL:") {
                        cell(apiUrlField).align(AlignX.FILL)
                            .comment("Leave empty to use provider default")
                    }
                    row("Proxy:") {
                        cell(proxyField).align(AlignX.FILL)
                            .comment("Optional. Example: http://127.0.0.1:7890")
                    }
                    row("Model:") {
                        cell(modelCombo).align(AlignX.FILL)
                        cell(JButton("Refresh Models").apply {
                            addActionListener { refreshModels() }
                        })
                    }
                    row("Language:") {
                        cell(languageField).align(AlignX.FILL)
                            .comment("Fills {language} in the prompt template")
                    }
                }
                group("Global Prompt") {
                    row {
                        cell(JBScrollPane(globalPromptArea).apply {
                            preferredSize = Dimension(500, 220)
                            border = JBUI.Borders.empty()
                        }).align(AlignX.FILL)
                            .comment("Project root commit-prompt.txt takes priority when present")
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
        settings.globalPrompt = globalPromptArea.text
        for (provider in ProviderId.entries) {
            providerDrafts[provider]?.let { settings.setCredentials(provider, it) }
        }
    }

    override fun reset() {
        resetFromSettings()
    }

    private fun resetFromSettings() {
        providerDrafts.clear()
        ProviderId.entries.forEach { providerDrafts[it] = settings.credentials(it).copy() }
        loadedProvider = settings.currentProvider
        providerCombo.selectedItem = loadedProvider.displayName
        languageField.text = settings.language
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

    private fun refreshModels() {
        val parent = panel ?: return
        saveCurrentProviderFields(loadedProvider)
        val provider = loadedProvider
        val draft = providerDrafts[provider] ?: return
        val previous = settings.credentials(provider).copy()
        val previousProvider = settings.currentProvider
        settings.setCredentials(provider, draft)
        settings.currentProvider = provider

        // Settings is modal: default invokeLater waits until it closes. Bind to the panel's modality.
        val modality = ModalityState.stateForComponent(parent)

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val models = AiProviders.of(provider).listModels()
                ApplicationManager.getApplication().invokeLater({
                    val current = (modelCombo.selectedItem as? String).orEmpty()
                    modelCombo.model = DefaultComboBoxModel(models.toTypedArray())
                    when {
                        current.isNotEmpty() -> modelCombo.selectedItem = current
                        models.isNotEmpty() -> modelCombo.selectedItem = models.first()
                    }
                    Messages.showInfoMessage(parent, "Loaded ${models.size} models.", "AI Commit")
                }, modality)
            } catch (t: Throwable) {
                ApplicationManager.getApplication().invokeLater({
                    Messages.showErrorDialog(parent, t.message ?: t.toString(), "AI Commit")
                }, modality)
            } finally {
                settings.setCredentials(provider, previous)
                settings.currentProvider = previousProvider
            }
        }
    }
}
