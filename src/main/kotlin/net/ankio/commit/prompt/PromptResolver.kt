package net.ankio.commit.prompt

import com.intellij.openapi.project.Project
import net.ankio.commit.settings.CommitSettings
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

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

    /** Built-in fallback prompt shipped with the plugin. */
    fun bundledPrompt(): String {
        val stream = PromptResolver::class.java.getResourceAsStream(BUNDLED_PROMPT)
            ?: error("Bundled commit-prompt.txt missing")
        return stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }
}
