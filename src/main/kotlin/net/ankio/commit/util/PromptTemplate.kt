package net.ankio.commit.util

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
