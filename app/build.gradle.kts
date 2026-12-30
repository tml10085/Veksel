plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// GitHub Actions 每次构建自动递增版本号（versionCode），可以直接覆盖安装。
// 正式版由打包流程传入 VEKSEL_VERSION（例如 1.0.0）；平时推送的测试版叫 dev.编号
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val releaseVersion = System.getenv("VEKSEL_VERSION")?.takeIf { it.isNotBlank() }

android {
    namespace = "app.veksel"
    // Haze 等新版库要求用 Android 17（API 37.1）的 SDK 编译；targetSdk 先不动，免得系统行为变化
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "app.veksel"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = releaseVersion ?: "dev.$buildNumber"
        // ML Kit OCR 的原生库每种 CPU 架构都有一份（四种加起来 40 多 MB）。
        // 只打 64 位 ARM：2019 年以后的手机都是它；32 位老手机和 x86 模拟器上截图识别用不了。
        ndk { abiFilters += "arm64-v8a" }
    }

    // 正式签名：密钥不放在仓库里。GitHub Actions 从加密的 Secrets 解出 keystore，
    // 通过环境变量传进来；本地没有这些变量时，release 版不签名（只用于检查能否编译）。
    val releaseStore = System.getenv("VEKSEL_KEYSTORE")
    val releasePassword = System.getenv("VEKSEL_KEYSTORE_PASSWORD")
    val releaseAlias = System.getenv("VEKSEL_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "veksel"
    val hasReleaseKey = !releaseStore.isNullOrBlank() && !releasePassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(releaseStore!!)
                storePassword = releasePassword
                keyAlias = releaseAlias
                keyPassword = releasePassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            // R8：删掉没用到的代码和资源（Compose、ML Kit 带进来很多用不上的类）。
            // 不混淆类名（见 proguard-rules.pro），开源项目没必要，崩溃日志也看得懂。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

// Robolectric 运行时要一个安卓系统 jar。默认是测试时自己去 Maven Central 下载（没有重试，CI 上会失败），
// 改成由 Gradle 下载（有缓存），测试用离线模式读这个目录。版本要和测试里 @Config(sdk = [34]) 对应。
// 每个版本单独一个 configuration：放在同一个里，Gradle 会把同名模块的低版本当成冲突去掉
val robolectricSdk34 = configurations.create("robolectricSdk34") { isTransitive = false }
val robolectricSdkMax = configurations.create("robolectricSdkMax") { isTransitive = false }
val robolectricJars = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars = tasks.register<Sync>("copyRobolectricJars") {
    from(robolectricSdk34, robolectricSdkMax)
    into(robolectricJars)
}
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricJars.get().asFile.absolutePath)
    // CI 日志里看得到失败原因
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

ksp {
    // 数据库结构存进仓库，以后升级表结构时用来写迁移和测试
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    // 底栏毛玻璃（Apache-2.0，不带任何权限）
    implementation("dev.chrisbanes.haze:haze:2.3.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.3.0")

    // 截图识别：ML Kit 中文 OCR，模型打包进 APK（不用 Google Play 服务、不联网下载模型）。
    // 它会带进 Google 的匿名使用统计（datatransport），清单里把相关组件和 ACCESS_NETWORK_STATE 去掉了。
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")

    val room = "2.8.5"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    testImplementation("junit:junit:4.13.2")
    // 用 Robolectric 在电脑上跑数据库和 Repository 的测试（不需要手机）
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    robolectricSdk34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    // Robolectric 启动时还会读它支持的最高版本（4.18 是 SDK 37）
    robolectricSdkMax("org.robolectric:android-all-instrumented:17-robolectric-16653203-i7")
}
