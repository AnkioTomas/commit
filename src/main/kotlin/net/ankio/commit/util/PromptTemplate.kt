package net.ankio.commit.util

/**
 * 把提示词模板渲染成 Chat messages：
 * - **system**：模板本身（填 `{branch}` / `{language}`；`{diff}` 不会塞进 system）
 * - **user**：实际 diff 文本（外加少量上下文）
 */
object PromptTemplate {

    data class ChatPrompt(
        val system: String,
        val user: String,
    )

    fun render(
        template: String,
        branch: String,
        diff: String,
        language: String,
        truncated: Boolean = false,
    ): ChatPrompt {
        // 兼容旧模板里残留的 {diff}：指向 user，避免把整段 diff 再嵌进 system
        val system = template
            .replace("{branch}", branch)
            .replace("{language}", language)
            .replace("{diff}", "(provided in the user message)")
            .trim()

        val user = buildString {
            appendLine("Branch: $branch")
            appendLine("Language: $language")
            if (truncated) {
                appendLine("Note: diff was truncated; treat ...(truncated) as incomplete context.")
            }
            appendLine("Diff:")
            appendLine("```")
            append(diff)
            if (!diff.endsWith("\n")) {
                appendLine()
            }
            append("```")
        }

        return ChatPrompt(system = system, user = user)
    }
}
