package com.abyss.sovereign.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Abyss Sovereign 主题 —— Material 3 色案，与「深渊」壁纸（靛蓝 × 幽蓝 × 紫晶）同源：
 * 主色取海渊蓝，次色取紫晶，第三色取幽蓝绿；液态玻璃的表面色 / 流光随背景联动（见 GlassTuning）。
 */
object SovereignTheme {

    private val Abyss = Color(0xFF2E7DD1)
    private val AbyssContainer = Color(0xFFD6E6FF)
    private val Violet = Color(0xFF6A58D6)
    private val VioletContainer = Color(0xFFE7E0FF)
    private val Teal = Color(0xFF0E8A7B)
    private val TealContainer = Color(0xFFBDF2EA)

    val light = lightColorScheme(
        primary = Abyss,
        onPrimary = Color.White,
        primaryContainer = AbyssContainer,
        onPrimaryContainer = Color(0xFF0B2A4C),
        secondary = Violet,
        onSecondary = Color.White,
        secondaryContainer = VioletContainer,
        onSecondaryContainer = Color(0xFF271B5C),
        tertiary = Teal,
        onTertiary = Color.White,
        tertiaryContainer = TealContainer,
        onTertiaryContainer = Color(0xFF04201C),
        background = Color(0xFFF3F6FC),
        onBackground = Color(0xFF151A26),
        surface = Color(0xFFEDF1FA),
        onSurface = Color(0xFF151A26),
        surfaceVariant = Color(0xFFE0E6F2),
        onSurfaceVariant = Color(0xFF424A5A),
        outline = Color(0xFF6B7486),
        outlineVariant = Color(0xFFC2C9D8),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )

    val dark = darkColorScheme(
        primary = Color(0xFFA6CCFF),
        onPrimary = Color(0xFF06305C),
        primaryContainer = Color(0xFF1A4A86),
        onPrimaryContainer = AbyssContainer,
        secondary = Color(0xFFCBC2FF),
        onSecondary = Color(0xFF322672),
        secondaryContainer = Color(0xFF4A3D9E),
        onSecondaryContainer = VioletContainer,
        tertiary = Color(0xFF7FE0D0),
        onTertiary = Color(0xFF04382F),
        tertiaryContainer = Color(0xFF0C5A4F),
        onTertiaryContainer = TealContainer,
        background = Color(0xFF070B16),
        onBackground = Color(0xFFE4E8F2),
        surface = Color(0xFF0D1220),
        onSurface = Color(0xFFE4E8F2),
        surfaceVariant = Color(0xFF1E2434),
        onSurfaceVariant = Color(0xFFB6BECE),
        outline = Color(0xFF8A93A6),
        outlineVariant = Color(0xFF3A4254),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6)
    )
}
