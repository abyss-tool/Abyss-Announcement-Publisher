import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// version.json = 版本单一事实源（release.yml 自增后回写）
val versionJson: Map<String, String> = File(rootDir, "version.json").readText()
    .let { raw ->
        Regex("\"(versionName|versionCode)\"\\s*:\\s*\"?([^\",\n]+)\"?").findAll(raw).associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

android {
    namespace = "com.abyss.tools.publisher"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.abyss.tools.publisher"
        minSdk = 26
        targetSdk = 35
        versionCode = versionJson["versionCode"]?.toIntOrNull() ?: 1
        versionName = versionJson["versionName"] ?: "0.0.0"
    }

    // 签名：CI 注入 ABYSS_PUB_KEYSTORE_B64 等密钥时用发布签名，否则 debug 签名（本地 / 无密钥 CI 仍可出包）
    val ciStorePassword = System.getenv("ABYSS_PUB_KEYSTORE_PASSWORD")
    signingConfigs {
        if (ciStorePassword != null && File(rootDir, "ci-keystore.jks").exists()) {
            create("ci") {
                storeFile = File(rootDir, "ci-keystore.jks")
                storePassword = ciStorePassword
                keyAlias = System.getenv("ABYSS_PUB_KEY_ALIAS") ?: "abyss"
                keyPassword = System.getenv("ABYSS_PUB_KEY_PASSWORD") ?: ciStorePassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("ci") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

buildFeatures {
    compose = true
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
}
