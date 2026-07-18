package net.ankio.commit.prompt

import com.intellij.openapi.project.Project
import net.ankio.commit.settings.CommitSettings
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * 解析本次生成要用的提示词模板。
 *
 * 优先级（高 → 低）：
 * 1. 项目根目录 `commit-prompt.txt`（非空）
 * 2. Settings 里的全局提示词（非空）
 * 3. 插件内置 `resources/commit-prompt.txt`
 *
 * 模板里可用占位符：`{branch}` `{diff}` `{language}`，由 [net.ankio.commit.util.PromptTemplate] 替换。
 */
object PromptResolver {
    private const val PROJECT_PROMPT_FILE = "commit-prompt.txt"
    private const val BUNDLED_PROMPT = "/commit-prompt.txt"

    fun resolve(project: Project): String {
        projectPrompt(project)?.let { return it }
        val global = CommitSettings.getInstance().globalPrompt.trim()
        if (global.isNotEmpty()) {
            return global
        }
        return bundledPrompt()
    }

    private fun projectPrompt(project: Project): String? {
        val base = project.basePath ?: return null
        val path = Path.of(base, PROJECT_PROMPT_FILE)
        if (!Files.isRegularFile(path)) {
            return null
        }
        val text = Files.readString(path, StandardCharsets.UTF_8).trim()
        return text.ifEmpty { null }
    }

    /** 插件自带的默认提示词，Settings 页只读展示也会读这里。 */
    fun bundledPrompt(): String {
        val stream = PromptResolver::class.java.getResourceAsStream(BUNDLED_PROMPT)
            ?: error("Bundled commit-prompt.txt missing")
        return stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }
}
