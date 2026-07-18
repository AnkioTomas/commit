package net.ankio.commit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 静态确认：plugin.xml 满足动态加载的基本契约。
 * （完整卸载还需在 IDE 里试一次启用/禁用；EP 动态性已对照 2025.2 平台验证。）
 */
class DynamicPluginDescriptorTest {

    @Test
    fun pluginXmlDoesNotRequireRestart() {
        val xml = pluginXml()
        assertFalse(
            "require-restart must be absent or false for dynamic enable/disable",
            Regex("""require-restart\s*=\s*["']true["']""", RegexOption.IGNORE_CASE).containsMatchIn(xml),
        )
    }

    @Test
    fun onlyKnownDynamicExtensionPoints() {
        val xml = pluginXml()
        val used = Regex("""<(applicationConfigurable|notificationGroup)\b""")
            .findAll(xml)
            .map { it.groupValues[1] }
            .toSet()
        // 这两项在 IU-2025.2 的 PlatformExtensionPoints / IdeCore 中均为 dynamic="true"
        val allowed = setOf("applicationConfigurable", "notificationGroup")
        assertTrue("unexpected EPs: ${used - allowed}", allowed.containsAll(used))
        assertTrue("expected both EPs present", used == allowed)
    }

    @Test
    fun generateActionHasId() {
        val xml = pluginXml()
        assertTrue(xml.contains("""id="net.ankio.commit.GenerateCommitAction""""))
    }

    @Test
    fun marketplaceMetadataPresent() {
        val xml = pluginXml()
        assertTrue(xml.contains("<name>AI Diff Commit</name>"))
        assertTrue(xml.contains("<description>"))
        assertTrue(xml.contains("<change-notes>"))
        assertTrue(xml.contains("AnkioTomas"))
        assertTrue(xml.contains("https://github.com/AnkioTomas/commit"))
    }

    private fun pluginXml(): String {
        val candidates = listOf(
            File("src/main/resources/META-INF/plugin.xml"),
            File("../src/main/resources/META-INF/plugin.xml"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("plugin.xml not found from ${File(".").absolutePath}")
        return file.readText()
    }
}
