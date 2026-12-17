package com.github.gbandszxc.yuuka.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class YuukaColors(
    val isDark: Boolean,
    val canvas: Color,
    val backdropGlowPrimary: Color,
    val backdropGlowSecondary: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSunken: Color,
    val glassTint: Color,
    val glassStrong: Color,
    val glassSelected: Color,
    val volumetricTop: Color,
    val volumetricBottom: Color,
    val rimTopLeft: Color,
    val rimMid: Color,
    val rimBottomRight: Color,
    val shadow: Color,
    val scrim: Color,
    val divider: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSecondary: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val dangerSoft: Color,
    val incognitoTint: Color,
)

val LightYuukaColors = YuukaColors(
    isDark = false,
    canvas = Color(0xFFF3F5F9),
    backdropGlowPrimary = Color(0x1E38BDF8),
    backdropGlowSecondary = Color(0x162563EB),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF8FAFD),
    surfaceSunken = Color(0xFFE7ECF4),
    glassTint = Color(0xDEFFFFFF),
    glassStrong = Color(0xF2FFFFFF),
    glassSelected = Color(0xFFFFFFFF),
    volumetricTop = Color(0x4DFFFFFF),
    volumetricBottom = Color(0x0D0F172A),
    rimTopLeft = Color(0xE6FFFFFF),
    rimMid = Color(0x52CBD5E1),
    rimBottomRight = Color(0x3394A3B8),
    shadow = Color(0x260F172A),
    scrim = Color(0x590F172A),
    divider = Color(0x1A0F172A),
    outline = Color(0x2964748B),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5565),
    textMuted = Color(0xFF8390A3),
    accent = Color(0xFF2563EB),
    accentSecondary = Color(0xFF0EA5E9),
    accentSoft = Color(0x1A2563EB),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF16A34A),
    warning = Color(0xFFD97706),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0x18DC2626),
    incognitoTint = Color(0xFFE9E7F4),
)

val DarkYuukaColors = YuukaColors(
    isDark = true,
    canvas = Color(0xFF181A1F),
    backdropGlowPrimary = Color(0x203B82F6),
    backdropGlowSecondary = Color(0x141D4ED8),
    surface = Color(0xFF22252C),
    surfaceElevated = Color(0xFF2A2E37),
    surfaceSunken = Color(0xFF1D2026),
    glassTint = Color(0xCC252932),
    glassStrong = Color(0xEB232730),
    glassSelected = Color(0xFF323743),
    volumetricTop = Color(0x26FFFFFF),
    volumetricBottom = Color(0x1E000000),
    rimTopLeft = Color(0x5CE2E8F0),
    rimMid = Color(0x1FCBD5E1),
    rimBottomRight = Color(0x2E0F172A),
    shadow = Color(0x66000000),
    scrim = Color(0x7A090B10),
    divider = Color(0x1FFFFFFF),
    outline = Color(0x29E2E8F0),
    textPrimary = Color(0xFFECEFF4),
    textSecondary = Color(0xFFA5B0C0),
    textMuted = Color(0xFF748091),
    accent = Color(0xFF639BFF),
    accentSecondary = Color(0xFF38BDF8),
    accentSoft = Color(0x24639BFF),
    onAccent = Color(0xFF0C1220),
    success = Color(0xFF4ADE80),
    warning = Color(0xFFFBBF24),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0x24F87171),
    incognitoTint = Color(0xCC292538),
)

object YuukaSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

object YuukaShapes {
    val pill = RoundedCornerShape(percent = 50)
    val card = RoundedCornerShape(20.dp)
    val sheet = RoundedCornerShape(26.dp)
    val dialog = RoundedCornerShape(24.dp)
    val control = RoundedCornerShape(14.dp)
    val chip = RoundedCornerShape(10.dp)
    val thumb = RoundedCornerShape(16.dp)
}

object YuukaType {
    val display = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.02).sp,
    )
    val headline = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.015).sp,
    )
    val title = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val body = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
    )
    val bodyMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium,
    )
    val label = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
    )
    val caption = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    )
}
