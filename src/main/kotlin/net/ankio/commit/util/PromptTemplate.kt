package net.ankio.commit.util

/**
 * 提示词占位符替换。
 *
 * 支持：`{branch}` `{diff}` `{language}`。
 * 简单字符串替换即可，不做模板引擎。
 */
object PromptTemplate {
    fun render(
        template: String,
        branch: String,
        diff: String,
        language: String,
    ): String {
        return template
            .replace("{branch}", branch)
            .replace("{diff}", diff)
            .replace("{language}", language)
    }
}
