package net.ankio.commit.diff

import com.intellij.diff.comparison.ComparisonManager
import com.intellij.diff.comparison.ComparisonPolicy
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.vcs.changes.Change
import com.intellij.openapi.vcs.changes.ChangesUtil
import com.intellij.openapi.vcs.changes.ContentRevision
import git4idea.repo.GitRepositoryManager

data class DiffPayload(
    val branch: String,
    val diff: String,
    val truncated: Boolean,
)

object DiffCollector {
    private const val MAX_CHARS = 100_000

    fun collect(project: Project, changes: Collection<Change>): DiffPayload {
        val branch = currentBranch(project)
        if (changes.isEmpty()) {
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
            if (sb.length + hunk.length > MAX_CHARS) {
                sb.append(hunk.take(MAX_CHARS - sb.length))
                truncated = true
                break
            }
            sb.append(hunk)
        }
        if (truncated) {
            sb.append("\n...(truncated)\n")
        }
        return DiffPayload(branch, sb.toString(), truncated)
    }

    private fun currentBranch(project: Project): String {
        val repos = GitRepositoryManager.getInstance(project).repositories
        if (repos.isEmpty()) {
            return ""
        }
        return repos.first().currentBranchName ?: ""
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
