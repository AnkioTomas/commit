package net.ankio.commit

import com.intellij.DynamicBundle
import org.jetbrains.annotations.Nls
import org.jetbrains.annotations.NonNls
import org.jetbrains.annotations.PropertyKey

@NonNls
private const val BUNDLE = "messages.CommitBundle"

/**
 * UI 文案入口：`messages/CommitBundle*.properties`。
 * IDE 语言为中文时加载 `CommitBundle_zh_CN`，否则用默认英文包。
 */
object CommitBundle : DynamicBundle(BUNDLE) {

    @Nls
    @JvmStatic
    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): String =
        getMessage(key, *params)
}
