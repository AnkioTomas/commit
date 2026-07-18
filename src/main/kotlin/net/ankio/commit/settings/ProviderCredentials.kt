package net.ankio.commit.settings

data class ProviderCredentials(
    var apiKey: String = "",
    var apiUrl: String = "",
    var apiModel: String = "",
    var proxy: String = "",
)
