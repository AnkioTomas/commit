package net.ankio.commit.generate

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.ui.CommitMessage
import net.ankio.commit.ai.AiCancelledException
import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.ai.providers.AiProviders
import net.ankio.commit.diff.DiffCollector
import net.ankio.commit.prompt.PromptResolver
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.util.PromptTemplate
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

enum class GenerationState {
    Idle,
    Generating,
}

@Service(Service.Level.APP)
class GenerationSession {
    private val log = Logger.getInstance(GenerationSession::class.java)
    private val cancelled = AtomicBoolean(false)
    @Volatile
    private var job: Future<*>? = null

    @Volatile
    var state: GenerationState = GenerationState.Idle
        private set

    fun isGenerating(): Boolean = state == GenerationState.Generating

    fun stop() {
        cancelled.set(true)
        job?.cancel(true)
    }

    fun start(
        project: Project,
        commitMessage: CommitMessage,
        changes: Collection<Change>,
        onStateChanged: () -> Unit,
        onError: (String) -> Unit,
        onDone: () -> Unit,
    ) {
        if (isGenerating()) {
            return
        }

        val payload = DiffCollector.collect(project, changes)
        if (payload.diff.isBlank()) {
            onError("No selected changes to generate a commit message from.")
            return
        }

        val template = PromptResolver.resolve(project)
        val language = CommitSettings.getInstance().language
        val prompt = PromptTemplate.render(template, payload.branch, payload.diff, language)

        cancelled.set(false)
        state = GenerationState.Generating
        notifyState(onStateChanged)

        ApplicationManager.getApplication().invokeLater {
            commitMessage.setCommitMessage("")
        }

        val accumulated = StringBuilder()
        job = ApplicationManager.getApplication().executeOnPooledThread {
            try {
                AiProviders.current().chatStream(
                    messages = listOf(ChatMessage("user", prompt)),
                    cancelled = cancelled,
                    onChunk = { delta ->
                        accumulated.append(delta)
                        val text = accumulated.toString()
                        ApplicationManager.getApplication().invokeLater {
                            if (!project.isDisposed) {
                                commitMessage.setCommitMessage(text)
                            }
                        }
                    },
                )
                ApplicationManager.getApplication().invokeLater {
                    state = GenerationState.Idle
                    notifyState(onStateChanged)
                    onDone()
                }
            } catch (_: AiCancelledException) {
                ApplicationManager.getApplication().invokeLater {
                    state = GenerationState.Idle
                    notifyState(onStateChanged)
                }
            } catch (t: Throwable) {
                if (cancelled.get() || t is InterruptedException) {
                    Thread.interrupted()
                    ApplicationManager.getApplication().invokeLater {
                        state = GenerationState.Idle
                        notifyState(onStateChanged)
                    }
                    return@executeOnPooledThread
                }
                log.warn("AI commit generation failed", t)
                ApplicationManager.getApplication().invokeLater {
                    state = GenerationState.Idle
                    notifyState(onStateChanged)
                    onError(t.message ?: t.toString())
                }
            }
        }
    }

    private fun notifyState(onStateChanged: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) {
            onStateChanged()
        } else {
            ApplicationManager.getApplication().invokeLater(onStateChanged)
        }
    }

    companion object {
        fun getInstance(): GenerationSession = service()
    }
}
