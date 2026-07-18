package net.ankio.commit.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.ActivityTracker
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.vcs.FilePath
import com.intellij.openapi.vcs.VcsDataKeys
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.ui.CommitMessage
import com.intellij.vcs.commit.CommitWorkflowUi
import net.ankio.commit.CommitBundle
import net.ankio.commit.ai.providers.AiProviders
import net.ankio.commit.generate.GenerationSession
import net.ankio.commit.settings.CommitSettings
import javax.swing.Icon

/**
 * Commit 消息工具栏上的「AI Generate / Stop」按钮。
 *
 * 挂载点：`Vcs.MessageActionGroup`（见 plugin.xml）。
 *
 * - 未生成：显示插件 Logo + AI Generate
 * - 生成中：红色 Suspend 图标 + Stop；再点一次调用 [GenerationSession.stop]
 * - 未配置 API Key：跳转 Settings
 *
 * Diff 来源优先 [CommitWorkflowUi.getIncludedChanges] /
 * [CommitWorkflowUi.getIncludedUnversionedFiles]（用户勾选了什么就生成什么）。
 */
class GenerateCommitAction : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val commitMessage = e.getData(VcsDataKeys.COMMIT_MESSAGE_CONTROL) as? CommitMessage
        e.presentation.isEnabledAndVisible = commitMessage != null
        applyPresentation(e.presentation, GenerationSession.getInstance().isGenerating())
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val commitMessage = e.getData(VcsDataKeys.COMMIT_MESSAGE_CONTROL) as? CommitMessage ?: return
        val session = GenerationSession.getInstance()

        if (session.isGenerating()) {
            session.stop()
            applyPresentation(e.presentation, generating = false)
            ActivityTracker.getInstance().inc()
            return
        }

        val settings = CommitSettings.getInstance()
        val provider = AiProviders.of(settings.currentProvider)
        if (provider.requiresApiKey() && settings.credentials().apiKey.trim().isEmpty()) {
            notify(project, CommitBundle.message("error.noApiKey"), NotificationType.WARNING)
            ShowSettingsUtil.getInstance().showSettingsDialog(project, CommitSettingsConfigurable::class.java)
            return
        }

        // 先改图标，再开后台任务，避免用户感觉「点了没反应」
        applyPresentation(e.presentation, generating = true)
        ActivityTracker.getInstance().inc()

        val (changes, unversioned) = resolveSelection(e)
        session.start(
            project = project,
            commitMessage = commitMessage,
            changes = changes,
            unversioned = unversioned,
            onError = { message ->
                notify(project, message, NotificationType.ERROR)
            },
            onDone = {
                notify(project, CommitBundle.message("notify.done"), NotificationType.INFORMATION)
            },
        )
    }

    private fun applyPresentation(presentation: Presentation, generating: Boolean) {
        if (generating) {
            presentation.text = CommitBundle.message("action.stop")
            presentation.description = CommitBundle.message("action.stop.description")
            presentation.icon = STOP_ICON
        } else {
            presentation.text = CommitBundle.message("action.generate")
            presentation.description = CommitBundle.message("action.generate.description")
            presentation.icon = GENERATE_ICON
        }
    }

    private fun resolveSelection(e: AnActionEvent): Pair<Collection<Change>, Collection<FilePath>> {
        val workflowUi = e.getData(VcsDataKeys.COMMIT_WORKFLOW_UI) as? CommitWorkflowUi
        if (workflowUi != null) {
            return workflowUi.getIncludedChanges() to workflowUi.getIncludedUnversionedFiles()
        }
        // 兜底：拿不到 CommitWorkflowUi 时至少带上 changes（通常没有 unversioned）
        val changes = e.getData(VcsDataKeys.SELECTED_CHANGES)?.toList()
            ?: e.getData(VcsDataKeys.CHANGES)?.toList()
            ?: emptyList()
        return changes to emptyList()
    }

    private fun notify(project: com.intellij.openapi.project.Project, content: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("AI Diff Commit")
            .createNotification(content, type)
            .notify(project)
    }

    companion object {
        private val GENERATE_ICON: Icon =
            IconLoader.getIcon("/icons/aiCommit.svg", GenerateCommitAction::class.java)
        private val STOP_ICON: Icon = AllIcons.Actions.Suspend
    }
}
