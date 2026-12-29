// 所有插件在根项目里加载一次（不应用），让 AGP 自带的 Kotlin 支持和 compose 插件用同一个 Kotlin 版本
plugins {
    id("com.android.application") apply false
    id("org.jetbrains.kotlin.jvm") apply false
    id("org.jetbrains.kotlin.plugin.compose") apply false
    id("org.jetbrains.kotlin.plugin.serialization") apply false
    id("com.google.devtools.ksp") apply false
}
