import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

kotlin {
    jvmToolchain(21)
}

dependencies {
    intellijPlatform {
        intellijIdea(providers.gradleProperty("platformVersion"))
        bundledPlugin("Git4Idea")
        testFramework(TestFrameworkType.Platform)
    }

    testImplementation("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        id = providers.gradleProperty("pluginId")
        name = providers.gradleProperty("pluginName")
        version = providers.gradleProperty("pluginVersion")

        // description / change-notes 以 plugin.xml 为准（Marketplace 直接抽取）
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
        }

        vendor {
            name = providers.gradleProperty("pluginVendor")
            url = providers.gradleProperty("pluginVendorUrl")
        }
    }

    /**
     * Marketplace 签名。
     *
     * 优先读本地 `certs/`（勿提交）：
     * - certs/private.pem
     * - certs/chain.crt
     * 密码：环境变量 `PRIVATE_KEY_PASSWORD`
     *
     * 也可不用文件，直接用环境变量：
     * - PRIVATE_KEY / CERTIFICATE_CHAIN / PRIVATE_KEY_PASSWORD
     */
    signing {
        val privateKeyPem = layout.projectDirectory.file("certs/private.pem").asFile
        val chainCrt = layout.projectDirectory.file("certs/chain.crt").asFile
        if (privateKeyPem.isFile) {
            privateKeyFile = privateKeyPem
        } else {
            privateKey = providers.environmentVariable("PRIVATE_KEY")
        }
        if (chainCrt.isFile) {
            certificateChainFile = chainCrt
        } else {
            certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        }
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }
}
