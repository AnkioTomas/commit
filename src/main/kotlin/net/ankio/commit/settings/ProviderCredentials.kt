package net.ankio.commit.settings

/**
 * 单个 Provider 的连接凭据。
 *
 * - [apiUrl] / [apiModel] 为空时，运行时回退到对应 Provider 类里的默认值
 * - [proxy] 为空表示直连
 */
data class ProviderCredentials(
    var apiKey: String = "",
    var apiUrl: String = "",
    var apiModel: String = "",
    var proxy: String = "",
)
