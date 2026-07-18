package net.ankio.commit.ai

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.Logger
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 把发给 AI 的请求落到磁盘，避免只靠 idea.log 的 INFO/DEBUG（经常看不到）。
 *
 * 文件位置（与 idea.log 同目录）：
 * - `ai-commit-last-request.log`  最近一次完整请求（每次覆盖）
 * - `ai-commit-requests.log`      追加历史；超过 [MAX_HISTORY_BYTES] 时轮换为
 *   `ai-commit-requests.log.1`（只保留一份备份）
 *
 * idea.log 里会打一行 WARN，带上绝对路径，方便搜索 `AI Diff Commit:`。
 */
object AiRequestLogger {
    private val log = Logger.getInstance("#AI Diff Commit")
    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    /** 历史日志单文件上限；超过则滚到 `.1` 并重新开写 */
    private const val MAX_HISTORY_BYTES = 2L * 1024 * 1024

    fun logGeneration(
        branch: String,
        language: String,
        changeCount: Int,
        unversionedCount: Int,
        diffChars: Int,
        truncated: Boolean,
        system: String,
        user: String,
    ) {
        val summary =
            "generation branch='$branch' language='$language' " +
                "changes=$changeCount unversioned=$unversionedCount " +
                "diffChars=$diffChars truncated=$truncated " +
                "systemChars=${system.length} userChars=${user.length}"
        val body = buildString {
            appendLine("----- system -----")
            appendLine(system)
            appendLine("----- user -----")
            appendLine(user)
        }
        write("GENERATION", summary, body)
    }

    fun logHttp(
        provider: String,
        model: String,
        url: String,
        proxy: String,
        messageCount: Int,
        contentChars: Int,
        bodyJson: String,
    ) {
        val summary =
            "http provider=$provider model=$model url=$url " +
                "proxy=${proxy.ifEmpty { "(none)" }} messages=$messageCount " +
                "contentChars=$contentChars bodyChars=${bodyJson.length}"
        write("HTTP", summary, bodyJson)
    }

    fun logResponse(chars: Int) {
        val line = "[${now()}] RESPONSE chars=$chars\n"
        appendHistory(line)
        log.warn("AI Diff Commit: response chars=$chars")
    }

    private fun write(kind: String, summary: String, body: String) {
        val stamp = now()
        val text = buildString {
            appendLine("===== AI Diff Commit $kind @ $stamp =====")
            appendLine(summary)
            appendLine("----- body -----")
            appendLine(body)
            appendLine("===== end =====")
            appendLine()
        }

        val last = lastRequestPath()
        val history = historyPath()
        try {
            Files.createDirectories(last.parent)
            // 最近一次：始终覆盖
            Files.writeString(last, text, StandardCharsets.UTF_8)
            appendHistory(text)
            log.warn("AI Diff Commit: $summary → $last (also appended to $history)")
        } catch (t: Throwable) {
            log.warn("AI Diff Commit: failed to write request log ($summary)", t)
            log.warn("AI Diff Commit body fallback (truncated):\n${body.take(4000)}")
        }
    }

    private fun appendHistory(text: String) {
        val history = historyPath()
        rotateHistoryIfNeeded(history)
        Files.writeString(
            history,
            text,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND,
        )
    }

    /** 当前文件过大 → 挪成 `.1`（覆盖旧备份），再空文件继续写 */
    private fun rotateHistoryIfNeeded(history: Path) {
        if (!Files.isRegularFile(history)) {
            return
        }
        if (Files.size(history) < MAX_HISTORY_BYTES) {
            return
        }
        val backup = history.resolveSibling(history.fileName.toString() + ".1")
        Files.move(history, backup, StandardCopyOption.REPLACE_EXISTING)
        log.warn("AI Diff Commit: rotated history log → $backup (max ${MAX_HISTORY_BYTES / 1024} KiB)")
    }

    private fun now(): String = LocalDateTime.now().format(timeFmt)

    fun lastRequestPath(): Path = Path.of(PathManager.getLogPath(), "ai-commit-last-request.log")

    fun historyPath(): Path = Path.of(PathManager.getLogPath(), "ai-commit-requests.log")
}
