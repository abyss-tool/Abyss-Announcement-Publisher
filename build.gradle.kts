// Abyss Sovereign —— 深渊工具组织控制台（abyss-tool）
//
// 工具链矩阵沿用液态玻璃依赖链已验证的组合（Kyant0 Backdrop 2.0.1 的消费要求）：
//   • Kotlin 2.4.21 —— backdrop 2.0.1 以 Kotlin 2.4.10 元数据发布，消费端需 ≥ 2.3；
//   • AGP 9.1.0 —— Compose 1.12.x（BOM 2026.09.00）与 backdrop / shapes 的
//     AAR 元数据要求 minCompileSdk 37 + minAndroidGradlePluginVersion 9.1.0；
//   • R8 9.4.24 显式固定 —— Kotlin 2.4 元数据需要 R8 ≥ 9.1.29（classpath
//     覆盖 AGP 内嵌版本）。
buildscript {
    repositories {
        google()
    }
    dependencies {
        classpath("com.android.tools:r8:9.4.24")
    }
}

plugins {
    id("com.android.application") version "9.1.0" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
}
