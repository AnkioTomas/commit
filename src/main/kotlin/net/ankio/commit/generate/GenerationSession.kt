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

        // Must use ANY: Backgroundable progress modality would otherwise defer UI updates until finish.
        val uiModality = ModalityState.any()
        val streamUi = StreamCommitMessageUpdater(project, commitMessage, uiModality)

        ApplicationManager.getApplication().invokeLater({
            commitMessage.setCommitMessage("")
        }, uiModality)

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
                        finishWithError(uiModality, onError, "No selected changes to generate a commit message from.")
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
                            streamUi.publish(text)
                        },
                    )

                    streamUi.flush()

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
                    }, uiModality)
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
                    finishWithError(uiModality, onError, t.message ?: t.toString())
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
        ApplicationManager.getApplication().invokeLater({
            ActivityTracker.getInstance().inc()
        }, ModalityState.any())
    }

    companion object {
        fun getInstance(): GenerationSession = service()
    }
}

/**
 * Pushes streaming text onto the commit message field on the EDT without being blocked by
 * progress modality. Coalesces bursts so the EDT is not flooded.
 */
private class StreamCommitMessageUpdater(
    private val project: Project,
    private val commitMessage: CommitMessage,
    private val modality: ModalityState,
) {
    private val latest = AtomicReference<String?>(null)
    private val scheduled = AtomicBoolean(false)

    fun publish(text: String) {
        latest.set(text)
        scheduleFlush()
    }

    fun flush() {
        scheduleFlush(force = true)
    }

    private fun scheduleFlush(force: Boolean = false) {
        if (!force && !scheduled.compareAndSet(false, true)) {
            return
        }
        if (force) {
            scheduled.set(true)
        }
        ApplicationManager.getApplication().invokeLater({
            scheduled.set(false)
            val text = latest.get() ?: return@invokeLater
            if (!project.isDisposed) {
                commitMessage.setCommitMessage(text)
            }
            // A newer chunk may have arrived while we were applying this one.
            if (latest.get() != text) {
                scheduleFlush()
            }
        }, modality)
    }
}
