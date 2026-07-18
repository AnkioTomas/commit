package net.ankio.commit

import com.intellij.DynamicBundle
import org.jetbrains.annotations.NonNls
import org.jetbrains.annotations.PropertyKey

@NonNls
private const val BUNDLE = "messages.CommitBundle"

/**
 * 国际化文案入口，对应 `messages/CommitBundle.properties`。
 * 目前文案大多写死在 UI 里；需要多语言时走这个 Bundle。
 */
object CommitBundle : DynamicBundle(BUNDLE) {

    @JvmStatic
    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): String =
        getMessage(key, *params)
}
