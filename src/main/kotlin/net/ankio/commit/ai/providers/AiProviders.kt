package net.ankio.commit.ai.providers

import net.ankio.commit.settings.CommitSettings
import net.ankio.commit.settings.ProviderId

/**
 * Provider 工厂：按 [ProviderId] 创建对应实现。
 *
 * 注意：每次 [of] 都 new 一个实例（无状态，凭据现场从 Settings 读），别缓存可变配置。
 */
object AiProviders {
    fun of(id: ProviderId): AiProvider = when (id) {
        ProviderId.ChatGPT -> ChatGptProvider()
        ProviderId.OpenRouter -> OpenRouterProvider()
        ProviderId.Custom -> CustomProvider()
    }

    /** 当前 Settings 里选中的 Provider */
    fun current(): AiProvider = of(CommitSettings.getInstance().currentProvider)
}
