package net.ankio.commit.diff

import com.intellij.diff.comparison.ComparisonManager
import com.intellij.diff.comparison.ComparisonPolicy
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.FilePath
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.changes.ChangesUtil
import com.intellij.openapi.vcs.changes.ContentRevision
import git4idea.repo.GitRepositoryManager
import java.nio.charset.Charset
import java.nio.file.Files

/**
 * 交给提示词模板的 diff 打包结果。
 *
 * @property branch    当前 Git 分支（无仓库则为空串）
 * @property diff      拼好的 unified-ish 文本
 * @property truncated 是否因超长被截断
 */
data class DiffPayload(
    val branch: String,
    val diff: String,
    val truncated: Boolean,
)

/**
 * 把 Commit 面板勾选的变更转成文本 diff，塞进提示词的 `{diff}`。
 *
 * 两类输入：
 * - [Change]：已跟踪文件的增删改
 * - Unversioned [FilePath]：未纳入版本控制、但用户勾选了要提交的新文件
 *
 * 硬上限 [MAX_CHARS]，防止把整个仓库 diff 灌进模型上下文。
 */
object DiffCollector {
    private const val MAX_CHARS = 100_000

    fun collect(
        project: Project,
        changes: Collection<Change>,
        unversioned: Collection<FilePath> = emptyList(),
    ): DiffPayload {
        val branch = currentBranch(project)
        if (changes.isEmpty() && unversioned.isEmpty()) {
            return DiffPayload(branch, "", truncated = false)
        }

        val sb = StringBuilder()
        var truncated = false

        for (change in changes) {
            if (sb.length >= MAX_CHARS) {
                truncated = true
                break
            }
            val path = ChangesUtil.getFilePath(change).path
            val hunk = buildFileDiff(path, change.beforeRevision, change.afterRevision)
            truncated = appendHunk(sb, hunk) || truncated
            if (truncated && sb.length >= MAX_CHARS) break
        }

        if (!truncated) {
            for (filePath in unversioned) {
                if (sb.length >= MAX_CHARS) {
                    truncated = true
                    break
                }
                val hunk = buildUnversionedDiff(filePath)
                truncated = appendHunk(sb, hunk) || truncated
                if (truncated && sb.length >= MAX_CHARS) break
            }
        }

        if (truncated) {
            sb.append("\n...(truncated)\n")
        }
        return DiffPayload(branch, sb.toString(), truncated)
    }

    /** @return true 表示本次写入导致整体超限（已截断） */
    private fun appendHunk(sb: StringBuilder, hunk: String): Boolean {
        if (hunk.isEmpty()) return false
        if (sb.length + hunk.length > MAX_CHARS) {
            sb.append(hunk.take(MAX_CHARS - sb.length))
            return true
        }
        sb.append(hunk)
        return false
    }

    private fun currentBranch(project: Project): String {
        val repos = GitRepositoryManager.getInstance(project).repositories
        if (repos.isEmpty()) {
            return ""
        }
        return repos.first().currentBranchName ?: ""
    }

    /** Unversioned：当作「从 /dev/null 新增」 */
    private fun buildUnversionedDiff(filePath: FilePath): String {
        val path = filePath.path
        if (filePath.isDirectory) {
            return ""
        }
        val content = readUnversionedContent(filePath)
        val sb = StringBuilder()
        sb.append("diff --git a/").append(path).append(" b/").append(path).append('\n')
        sb.append("--- /dev/null\n")
        sb.append("+++ b/").append(path).append('\n')
        sb.append("@@ new file (unversioned) @@\n")
        if (content == null) {
            sb.append("+[binary or unreadable file]\n")
        } else {
            content.lineSequence().forEach { sb.append('+').append(it).append('\n') }
        }
        sb.append('\n')
        return sb.toString()
    }

    private fun readUnversionedContent(filePath: FilePath): String? {
        val vf = filePath.virtualFile
        if (vf != null) {
            if (vf.fileType.isBinary) {
                return null
            }
            return try {
                String(vf.contentsToByteArray(), vf.charset)
            } catch (_: Exception) {
                null
            }
        }

        val file = filePath.ioFile
        if (!file.isFile) {
            return null
        }
        return try {
            val bytes = Files.readAllBytes(file.toPath())
            // 含 NUL 多半是二进制
            if (bytes.any { it == 0.toByte() }) {
                null
            } else {
                String(bytes, Charset.defaultCharset())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildFileDiff(
        path: String,
        before: ContentRevision?,
        after: ContentRevision?,
    ): String {
        val beforeText = safeContent(before)
        val afterText = safeContent(after)

        val sb = StringBuilder()
        sb.append("diff --git a/").append(path).append(" b/").append(path).append('\n')
        sb.append("--- ").append(if (beforeText == null) "/dev/null" else "a/$path").append('\n')
        sb.append("+++ ").append(if (afterText == null) "/dev/null" else "b/$path").append('\n')

        when {
            beforeText == null && afterText != null -> {
                sb.append("@@ new file @@\n")
                afterText.lineSequence().forEach { sb.append('+').append(it).append('\n') }
            }
            beforeText != null && afterText == null -> {
                sb.append("@@ deleted @@\n")
                beforeText.lineSequence().forEach { sb.append('-').append(it).append('\n') }
            }
            beforeText != null && afterText != null -> {
                sb.append("@@ modified @@\n")
                appendLineDiff(sb, beforeText, afterText)
            }
        }
        sb.append('\n')
        return sb.toString()
    }

    /** 用 IDE 内置行 diff，只输出有变化的行（带 +/-） */
    private fun appendLineDiff(sb: StringBuilder, before: String, after: String) {
        if (before == after) {
            return
        }
        val fragments = ComparisonManager.getInstance().compareLines(
            before,
            after,
            ComparisonPolicy.DEFAULT,
            EmptyProgressIndicator(),
        )
        val beforeLines = before.lines()
        val afterLines = after.lines()
        for (fragment in fragments) {
            for (i in fragment.startLine1..<fragment.endLine1) {
                if (i in beforeLines.indices) {
                    sb.append('-').append(beforeLines[i]).append('\n')
                }
            }
            for (i in fragment.startLine2..<fragment.endLine2) {
                if (i in afterLines.indices) {
                    sb.append('+').append(afterLines[i]).append('\n')
                }
            }
        }
    }

    private fun safeContent(revision: ContentRevision?): String? {
        if (revision == null) return null
        return try {
            revision.content
        } catch (_: Exception) {
            null
        }
    }
}
