plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    testImplementation("junit:junit:4.13.2")
}

// 单元测试要读仓库根目录下的 rules/ 和 samples/
tasks.test {
    systemProperty("veksel.repoRoot", rootProject.projectDir.absolutePath)
    // 声明成输入：只改了样本或规则时，测试也要重跑，不能当成“已是最新”跳过
    inputs.dir(rootProject.file("samples")).withPropertyName("samples").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.file("app/src/main/assets/rules")).withPropertyName("rules").withPathSensitivity(PathSensitivity.RELATIVE)
}
