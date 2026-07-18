package net.ankio.commit.generate

import com.intellij.ide.ActivityTracker
import com.intellij.openapi.Disposable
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
import net.ankio.commit.CommitBundle
import net.ankio.commit.ai.AiCancelledException
import net.ankio.commit.ai.AiRequestLogger
import net.ankio.commit.ai.ChatMessage
import net.ankio.commit.ai.providers.AiProviders
import net.ankio.commit.diff.DiffCollector
import net.ankio.commit.prompt.PromptResolver
import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.util.PromptTemplate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 生成会话状态：Idle 可点 Generate；Generating 时按钮显示 Stop */
enum class GenerationState {
    Idle,
    Generating,
}

/**
 * 一次「AI 生成 Commit Message」的生命周期管理（应用级单例）。
 *
 * 流程：
 * 1. [start] → 状态改为 Generating，右下角起 [Task.Backgroundable] 进度条
 * 2. 后台拼 diff → 解析提示词 → [AiProviders.current].chatStream 流式拉文本
 * 3. 每个 chunk 经 [StreamCommitMessageUpdater] 写回 Commit 输入框（EDT）
 * 4. [stop] / 进度条取消 → [cancelled]=true，中断 HTTP 读循环
 *
 * 注意：流式 UI 更新必须用 [ModalityState.any]，否则会被进度条模态堵住，
 * 看起来像「全部生成完才一次性填入」。
 *
 * 实现 [Disposable]：插件动态卸载时取消进行中的 HTTP，避免拖住 ClassLoader。
 */
@Service(Service.Level.APP)
class GenerationSession : Disposable {
    private val log = Logger.getInstance(GenerationSession::class.java)
    private val cancelled = AtomicBoolean(false)
    private val indicatorRef = AtomicReference<ProgressIndicator?>(null)

    @Volatile
    var state: GenerationState = GenerationState.Idle
        private set

    fun isGenerating(): Boolean = state == GenerationState.Generating

    /** 工具栏 Stop / 外部取消 / 插件卸载 */
    fun stop() {
        cancelled.set(true)
        indicatorRef.get()?.cancel()
        setIdle()
    }

    override fun dispose() {
        stop()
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

        val uiModality = ModalityState.any()
        val streamUi = StreamCommitMessageUpdater(project, commitMessage, uiModality)

        ApplicationManager.getApplication().invokeLater({
            commitMessage.setCommitMessage("")
        }, uiModality)

        ProgressManager.getInstance().run(object : Task.Backgroundable(
            project,
            CommitBundle.message("progress.title"),
            /* canBeCancelled = */ true,
        ) {
            override fun run(indicator: ProgressIndicator) {
                indicatorRef.set(indicator)
                indicator.isIndeterminate = true
                indicator.text = CommitBundle.message("progress.preparingDiff")

                try {
                    if (cancelled.get() || indicator.isCanceled) {
                        throw ProcessCanceledException()
                    }

                    val payload = DiffCollector.collect(project, changes, unversioned)
                    if (payload.diff.isBlank()) {
                        finishWithError(uiModality, onError, CommitBundle.message("error.noChanges"))
                        return
                    }

                    indicator.text = CommitBundle.message("progress.callingAi")
                    val template = PromptResolver.resolve(project)
                    val language = CommitSettings.getInstance().language
                    // system = 提示词模板；user = diff（及少量上下文）
                    val chatPrompt = PromptTemplate.render(
                        template = template,
                        branch = payload.branch,
                        diff = payload.diff,
                        language = language,
                        truncated = payload.truncated,
                    )

                    AiRequestLogger.logGeneration(
                        branch = payload.branch,
                        language = language,
                        changeCount = changes.size,
                        unversionedCount = unversioned.size,
                        diffChars = payload.diff.length,
                        truncated = payload.truncated,
                        system = chatPrompt.system,
                        user = chatPrompt.user,
                    )

                    val accumulated = StringBuilder()
                    AiProviders.current().chatStream(
                        messages = listOf(
                            ChatMessage("system", chatPrompt.system),
                            ChatMessage("user", chatPrompt.user),
                        ),
                        cancelled = cancelled,
                        onChunk = { delta ->
                            if (cancelled.get() || indicator.isCanceled) {
                                throw AiCancelledException()
                            }
                            accumulated.append(delta)
                            val text = accumulated.toString()
                            indicator.text2 = CommitBundle.message("progress.receivedChars", text.length)
                            streamUi.publish(text)
                        },
                    )

                    streamUi.flush()
                    AiRequestLogger.logResponse(accumulated.length)

                    if (cancelled.get() || indicator.isCanceled) {
                        throw ProcessCanceledException()
                    }

                    ApplicationManager.getApplication().invokeLater({
                        if (cancelled.get()) return@invokeLater
                        onDone()
                    }, uiModality)
                } catch (t: Throwable) {
                    if (cancelled.get() || t is AiCancelledException || t is ProcessCanceledException || t is InterruptedException) {
                        cancelled.set(true)
                        if (t is InterruptedException) Thread.interrupted()
                        return
                    }
                    log.warn("AI commit generation failed", t)
                    finishWithError(uiModality, onError, t.message ?: t.toString())
                } finally {
                    setIdle()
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
            onError(message)
        }, modality)
    }

    private fun setIdle() {
        state = GenerationState.Idle
        refreshActions()
    }

    /** 强迫工具栏重跑 Action.update，立刻切换 Generate ↔ Stop 图标 */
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
 * 把流式文本刷进 Commit 消息框。
 *
 * - 始终在 EDT 写 UI
 * - 用 [latest] + [scheduled] 合并突发 chunk，避免每个字都排队一次 invokeLater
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

    /** 流结束后再刷一次，保证最后一帧落盘 */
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
            // 刷的过程中又来了新 chunk → 再排一次
            if (latest.get() != text) {
                scheduleFlush()
            }
        }, modality)
    }
}
