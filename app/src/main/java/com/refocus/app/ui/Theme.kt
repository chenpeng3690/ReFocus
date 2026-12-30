package com.refocus.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.refocus.app.data.ThemeMode

@Immutable
data class RcColors(
    val isDark: Boolean,
    val bg: Color,
    val card: Color,
    val raised: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val textStrong: Color,
    val line: Color,
    val cardBorder: Color,
    val blue: Color,
    val blueDeep: Color,
    val blueSoft: Color,
    val blueBorder: Color,
    val blueLock: Color,
    val green: Color,
    val greenSoft: Color,
    val greenText: Color,
    val purple: Color,
    val purpleSoft: Color,
    val purpleText: Color,
    val amber: Color,
    val amberSoft: Color,
    val amberText: Color,
    val amberText2: Color,
    val amberBorder: Color,
    val amberBadge: Color,
    val red: Color,
    val redSoft: Color,
    val fill: Color,
    val fill2: Color,
    val fill3: Color,
    val track: Color,
    val track2: Color,
    val tabbar: Color,
    val muted: Color,
    val muted2: Color,
    val faint: Color,
    val disabledText: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    val heroBorder: Color,
    val heroNum: Color,
    val planRunStart: Color,
    val planRunEnd: Color,
    val planRunBorder: Color,
    val handle: Color,
    val scrim: Color
)

val LightColors = RcColors(
    isDark = false,
    bg = Color(0xFFF5F6F8),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFFFFFFF),
    text = Color(0xFF0F1115),
    text2 = Color(0xFF5C6675),
    text3 = Color(0xFF8A93A1),
    textStrong = Color(0xFF2A3140),
    line = Color(0x0E0F172A),
    cardBorder = Color(0x0B0F172A),
    blue = Color(0xFF3482FF),
    blueDeep = Color(0xFF2563EB),
    blueSoft = Color(0xFFE9F1FF),
    blueBorder = Color(0x383482FF),
    blueLock = Color(0xFFA9C6FF),
    green = Color(0xFF12B76A),
    greenSoft = Color(0xFFE8F8F0),
    greenText = Color(0xFF0B7A4B),
    purple = Color(0xFF7C5CFF),
    purpleSoft = Color(0xFFF0EBFF),
    purpleText = Color(0xFF6244E0),
    amber = Color(0xFFD97706),
    amberSoft = Color(0xFFFFF7EA),
    amberText = Color(0xFF7A4D0B),
    amberText2 = Color(0xFFA17A3C),
    amberBorder = Color(0x2ED97706),
    amberBadge = Color(0xFFFFEBCB),
    red = Color(0xFFE5484D),
    redSoft = Color(0xFFFFF0EF),
    fill = Color(0xFFEFF1F4),
    fill2 = Color(0xFFF4F5F8),
    fill3 = Color(0xFFF1F3F6),
    track = Color(0xFFE7EAEF),
    track2 = Color(0xFFE2E5EA),
    tabbar = Color(0xEBFFFFFF),
    muted = Color(0xFF7A8494),
    muted2 = Color(0xFF98A0AC),
    faint = Color(0xFFC3CAD4),
    disabledText = Color(0xFFB0B7C2),
    heroStart = Color(0xFFFFFFFF),
    heroMid = Color(0xFFF2F7FF),
    heroEnd = Color(0xFFE9F1FF),
    heroBorder = Color(0x293482FF),
    heroNum = Color(0xFF0B1220),
    planRunStart = Color(0xFFFFFFFF),
    planRunEnd = Color(0xFFF5F9FF),
    planRunBorder = Color(0x473482FF),
    handle = Color(0xFFDADEE4),
    scrim = Color(0x73000000)
)

val DarkColors = RcColors(
    isDark = true,
    bg = Color(0xFF0C0E13),
    card = Color(0xFF1A1E26),
    raised = Color(0xFF1A1E26),
    text = Color(0xFFF2F4F9),
    text2 = Color(0xFFA7B0BF),
    text3 = Color(0xFF7D8899),
    textStrong = Color(0xFFE7ECF5),
    line = Color(0x11FFFFFF),
    cardBorder = Color(0x12FFFFFF),
    blue = Color(0xFF4C8DFF),
    blueDeep = Color(0xFF82B0FF),
    blueSoft = Color(0x2B4C8DFF),
    blueBorder = Color(0x4D4C8DFF),
    blueLock = Color(0xFF3D66B4),
    green = Color(0xFF2ED47A),
    greenSoft = Color(0x242ED47A),
    greenText = Color(0xFF5FE0A0),
    purple = Color(0xFF9B8CFF),
    purpleSoft = Color(0x2B9B8CFF),
    purpleText = Color(0xFFB4A6FF),
    amber = Color(0xFFF5A93B),
    amberSoft = Color(0x21F5A93B),
    amberText = Color(0xFFF3D09B),
    amberText2 = Color(0xFFC9A268),
    amberBorder = Color(0x42F5A93B),
    amberBadge = Color(0x2EF5A93B),
    red = Color(0xFFFF7070),
    redSoft = Color(0x24FF7070),
    fill = Color(0x17FFFFFF),
    fill2 = Color(0x0FFFFFFF),
    fill3 = Color(0x12FFFFFF),
    track = Color(0xFF14171D),
    track2 = Color(0xFF2E333F),
    tabbar = Color(0xE6161921),
    muted = Color(0xFF8E99AA),
    muted2 = Color(0xFF6E798B),
    faint = Color(0xFF4A5362),
    disabledText = Color(0xFF5A6473),
    heroStart = Color(0xFF1D2638),
    heroMid = Color(0xFF192233),
    heroEnd = Color(0xFF141C2C),
    heroBorder = Color(0x4D4C8DFF),
    heroNum = Color(0xFFF5F8FF),
    planRunStart = Color(0xFF1C2332),
    planRunEnd = Color(0xFF171D2A),
    planRunBorder = Color(0x6B4C8DFF),
    handle = Color(0x38FFFFFF),
    scrim = Color(0x99000000)
)

val LocalRcColors = staticCompositionLocalOf { LightColors }

object RcTheme {
    val colors: RcColors
        @Composable get() = LocalRcColors.current
}

@Composable
fun RefocusTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkColors else LightColors
    CompositionLocalProvider(LocalRcColors provides colors, content = content)
}
