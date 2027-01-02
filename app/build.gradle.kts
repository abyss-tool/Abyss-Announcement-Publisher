import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.abyss.sovereign"
    // backdrop / shapes / Compose 1.12.x 的 AAR 元数据均要求 minCompileSdk 37；
    // 字符串哈希形式 + gradle.properties 里的 suppressUnsupportedCompileSdk / overridePathCheck。
    compileSdkVersion("android-37.0")

    defaultConfig {
        applicationId = "com.abyss.sovereign"
        minSdk = 26
        targetSdk = 36

        // 版本地板值：CI 发版流水线用 -PappVersionCode/-PappVersionName 覆盖
        // （versionCode = max(远端 version.json, 地板) 自增 —— 防撞号；
        // versionName 由流水线追加构建序号）。仓库前身为作者公告发布器
        // （v1.0.3 = versionCode 4），Sovereign 从 2.0.0 / code 5 起。
        val ciVersionCode = providers.gradleProperty("appVersionCode").orElse("").get().toIntOrNull()
        val ciVersionName = providers.gradleProperty("appVersionName").orElse("").get().ifBlank { null }
        versionCode = ciVersionCode ?: 5
        versionName = ciVersionName ?: "2.0.0"
    }

    // ── 签名 ────────────────────────────────────────────────────────────
    // 密钥文件走 GitHub Secrets（ABYSS_PUB_KEYSTORE_B64 → CI 解码为仓库根
    // ci-keystore.jks，不入库）；密码 / 别名 / 密钥口令经 ABYSS_PUB_* 环境变量注入。
    // 不设任何字面量回退 —— 缺任一项即回退 debug 签名（PR 校验 / 本地开发不断链）。
    val ksFile: File? = listOfNotNull(
        System.getenv("KEYSTORE_FILE")?.let(::File),
        rootProject.file("ci-keystore.jks"),
        rootProject.file("keystore.jks")
    ).firstOrNull { it.exists() }
    val ksPassword = System.getenv("ABYSS_PUB_KEYSTORE_PASSWORD")
    val keyAlias = System.getenv("ABYSS_PUB_KEY_ALIAS")
    val keyPassword = System.getenv("ABYSS_PUB_KEY_PASSWORD") ?: ksPassword
    val releaseSigningReady = ksFile != null && !ksPassword.isNullOrBlank() && !keyAlias.isNullOrBlank()

    signingConfigs {
        if (releaseSigningReady) {
            create("sovereign") {
                // v1/v2/v3 三方案全开：minSdk ≥ 24 时 AGP 默认只签 v2/v3，
                // 无 JAR 签名块 —— CI 的 keytool -printcert -jarfile（签名指纹提取）
                // 将读不到任何签名者。v1 仅增 ~50KB，换来全工具链可验。
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                storeFile = ksFile
                storePassword = ksPassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (releaseSigningReady) {
                signingConfigs.getByName("sovereign")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        // 全限定引用，避免脚本顶部 import 位置歧义
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)

    // Compose
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // material3 1.12 不再传递 animation-core —— animateFloatAsState/spring 所在构件，显式声明
    implementation("androidx.compose.animation:animation-core")

    // 液态玻璃（Kyant0 Backdrop）。
    // backdrop 对 shapes 是 implementation 级依赖（不传递到编译类路径），
    // 代码直接 import com.kyant.shapes.* —— 必须显式声明。
    implementation("io.github.kyant0:backdrop:2.0.1")
    implementation("io.github.kyant0:shapes:1.2.1")

    // AndroidX
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")

    // 网络 / 序列化
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // 本 App 补丁自更新：VCDIFF（xdelta3）补丁的 LZMA(.xz) 二级压缩段解码
    implementation("org.tukaani:xz:1.12")
}
