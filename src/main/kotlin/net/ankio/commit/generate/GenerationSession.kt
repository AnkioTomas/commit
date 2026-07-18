package net.ankio.commit.generate

import com.intellij.ide.ActivityTracker
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.FilePath
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.ui.CommitMessage
import net.ankio.commit.ai.AiCancelledException
import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.ai.providers.AiProviders
import net.ankio.commit.diff.DiffCollector
import net.ankio.commit.prompt.PromptResolver
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.util.PromptTemplate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class GenerationState {
    Idle,
    Generating,
}

@Service(Service.Level.APP)
class GenerationSession {
    private val log = Logger.getInstance(GenerationSession::class.java)
    private val cancelled = AtomicBoolean(false)
    private val indicatorRef = AtomicReference<ProgressIndicator?>(null)

    @Volatile
    var state: GenerationState = GenerationState.Idle
        private set

    fun isGenerating(): Boolean = state == GenerationState.Generating

    fun stop() {
        cancelled.set(true)
        indicatorRef.get()?.cancel()
        setIdle()
    }

    fun start(
        project: Project,
        commitMessage: CommitMessage,
        changes: Collection<Change>,
        unversioned: Collection<FilePath> = emptyList(),
        onError: (String) -> Unit,
        onDone: () -> Unit,
    ) {
        if (isGenerating()) {
            return
        }

        cancelled.set(false)
        state = GenerationState.Generating
        refreshActions()

        val modality = ModalityState.stateForComponent(commitMessage.editorField)
        ApplicationManager.getApplication().invokeLater({
            commitMessage.setCommitMessage("")
        }, modality)

        ProgressManager.getInstance().run(object : Task.Backgroundable(
            project,
            "AI Commit: generating message…",
            true,
        ) {
            override fun run(indicator: ProgressIndicator) {
                indicatorRef.set(indicator)
                indicator.isIndeterminate = true
                indicator.text = "Preparing diff…"

                try {
                    if (cancelled.get() || indicator.isCanceled) {
                        throw ProcessCanceledException()
                    }

                    val payload = DiffCollector.collect(project, changes, unversioned)
                    if (payload.diff.isBlank()) {
                        finishWithError(modality, onError, "No selected changes to generate a commit message from.")
                        return
                    }

                    indicator.text = "Calling AI…"
                    val template = PromptResolver.resolve(project)
                    val language = CommitSettings.getInstance().language
                    val prompt = PromptTemplate.render(template, payload.branch, payload.diff, language)

                    val accumulated = StringBuilder()
                    AiProviders.current().chatStream(
                        messages = listOf(ChatMessage("user", prompt)),
                        cancelled = cancelled,
                        onChunk = { delta ->
                            if (cancelled.get() || indicator.isCanceled) {
                                throw AiCancelledException()
                            }
                            accumulated.append(delta)
                            val text = accumulated.toString()
                            indicator.text2 = "Received ${text.length} characters"
                            ApplicationManager.getApplication().invokeLater({
                                if (!project.isDisposed) {
                                    commitMessage.setCommitMessage(text)
                                }
                            }, modality)
                        },
                    )

                    if (cancelled.get() || indicator.isCanceled) {
                        throw ProcessCanceledException()
                    }

                    ApplicationManager.getApplication().invokeLater({
                        if (cancelled.get()) {
                            setIdle()
                            return@invokeLater
                        }
                        setIdle()
                        onDone()
                    }, modality)
                } catch (_: AiCancelledException) {
                    setIdle()
                } catch (_: ProcessCanceledException) {
                    cancelled.set(true)
                    setIdle()
                } catch (t: Throwable) {
                    if (cancelled.get() || t is InterruptedException) {
                        Thread.interrupted()
                        setIdle()
                        return
                    }
                    log.warn("AI commit generation failed", t)
                    finishWithError(modality, onError, t.message ?: t.toString())
                } finally {
                    indicatorRef.compareAndSet(indicator, null)
                }
            }

            override fun onCancel() {
                cancelled.set(true)
                setIdle()
            }
        })
    }

    private fun finishWithError(
        modality: ModalityState,
        onError: (String) -> Unit,
        message: String,
    ) {
        ApplicationManager.getApplication().invokeLater({
            setIdle()
            onError(message)
        }, modality)
    }

    private fun setIdle() {
        state = GenerationState.Idle
        refreshActions()
    }

    private fun refreshActions() {
        // Force toolbar presentations (Generate <-> Stop) to refresh immediately.
        ApplicationManager.getApplication().invokeLater {
            ActivityTracker.getInstance().inc()
        }
    }

    companion object {
        fun getInstance(): GenerationSession = service()
    }
}
