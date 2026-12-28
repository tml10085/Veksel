plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// GitHub Actions 每次构建自动递增版本号（versionCode），可以直接覆盖安装。
// 正式版由打包流程传入 VEKSEL_VERSION（例如 1.0.0）；平时推送的测试版叫 dev.编号
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
val releaseVersion = System.getenv("VEKSEL_VERSION")?.takeIf { it.isNotBlank() }

android {
    namespace = "app.veksel"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.veksel"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = releaseVersion ?: "dev.$buildNumber"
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
            isMinifyEnabled = false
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

    kotlinOptions {
        jvmTarget = "17"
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
val robolectricSdk34: Configuration by configurations.creating { isTransitive = false }
val robolectricSdk35: Configuration by configurations.creating { isTransitive = false }
val robolectricJars = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars by tasks.registering(Sync::class) {
    from(robolectricSdk34, robolectricSdk35)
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

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    val room = "2.6.1"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    testImplementation("junit:junit:4.13.2")
    // 用 Robolectric 在电脑上跑数据库和 Repository 的测试（不需要手机）
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    robolectricSdk34("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    // Robolectric 启动时还会读它支持的最高版本（SDK 35）
    robolectricSdk35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
