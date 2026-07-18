package net.ankio.commit.ui

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.vcs.VcsDataKeys
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.ui.CommitMessage
import com.intellij.vcs.commit.CommitWorkflowUi
import net.ankio.commit.generate.GenerationSession
import net.ankio.commit.settings.CommitSettings

class GenerateCommitAction : AnAction(), DumbAware {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val commitMessage = e.getData(VcsDataKeys.COMMIT_MESSAGE_CONTROL) as? CommitMessage
        val generating = GenerationSession.getInstance().isGenerating()
        e.presentation.isEnabledAndVisible = commitMessage != null
        e.presentation.text = if (generating) {
            "Stop AI Generate"
        } else {
            "AI Generate"
        }
        e.presentation.description = if (generating) {
            "Stop generating commit message"
        } else {
            "Generate commit message with AI"
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val commitMessage = e.getData(VcsDataKeys.COMMIT_MESSAGE_CONTROL) as? CommitMessage ?: return
        val session = GenerationSession.getInstance()

        if (session.isGenerating()) {
            session.stop()
            return
        }

        val settings = CommitSettings.getInstance()
        val key = settings.credentials().apiKey.trim()
        if (key.isEmpty()) {
            notify(project, "Configure API Key in Settings → Tools → AI Commit.", NotificationType.WARNING)
            ShowSettingsUtil.getInstance().showSettingsDialog(project, CommitSettingsConfigurable::class.java)
            return
        }

        val changes = resolveChanges(e)
        session.start(
            project = project,
            commitMessage = commitMessage,
            changes = changes,
            onStateChanged = { },
            onError = { message ->
                notify(project, message, NotificationType.ERROR)
            },
            onDone = {
                notify(project, "Commit message generated.", NotificationType.INFORMATION)
            },
        )
    }

    private fun resolveChanges(e: AnActionEvent): Collection<Change> {
        val workflowUi = e.getData(VcsDataKeys.COMMIT_WORKFLOW_UI) as? CommitWorkflowUi
        if (workflowUi != null) {
            return workflowUi.getIncludedChanges()
        }
        e.getData(VcsDataKeys.SELECTED_CHANGES)?.let { return it.toList() }
        e.getData(VcsDataKeys.CHANGES)?.let { return it.toList() }
        return emptyList()
    }

    private fun notify(project: com.intellij.openapi.project.Project, content: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("AI Commit")
            .createNotification(content, type)
            .notify(project)
    }
}
