pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        // AGP 9 自带 Kotlin 支持，app 模块不再单独应用 org.jetbrains.kotlin.android
        id("com.android.application") version "9.5.3"
        id("org.jetbrains.kotlin.jvm") version "2.5.0"
        id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
        id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
        id("com.google.devtools.ksp") version "2.3.16"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Robolectric 的几个 jar 每个约 200 MB，Maven Central 经常对 CI 限流（429）。
        // 只这一组从 Google 官方的 Maven Central 镜像下载，内容和 Maven Central 一样。
        exclusiveContent {
            forRepository { maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "centralGoogleMirror" } }
            filter { includeGroup("org.robolectric") }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "Veksel"
include(":core")
// 没装 Android SDK 的机器上设 VEKSEL_CORE_ONLY=1，只编译、测试纯 Kotlin 的 core 模块
if (System.getenv("VEKSEL_CORE_ONLY") == null) include(":app")
