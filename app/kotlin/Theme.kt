package com.ferrous.music

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object FerrousColors {
    val DarkBg = Color(0xFF08080A)
    val AmoledBg = Color(0xFF000000)
    val SurfaceCard = Color(0xFF131318)
    val SurfaceElevated = Color(0xFF1B1B22)
    val AmoledCard = Color(0xFF0A0A0D)
    val Accent = Color(0xFFE06D22)
    val CopperGlow = Color(0x38E06D22)
    val TextPrimary = Color(0xFFF4F4F5)
    val TextMuted = Color(0xFFA1A1AA)
    val Border = Color(0x1FFFFFFF)
    val BorderSubtle = Color(0x12FFFFFF)
}

object FerrousFonts {
    var geist: FontFamily = FontFamily.SansSerif
    var fraunces: FontFamily = FontFamily.Serif
    var instrumentSerif: FontFamily = FontFamily.Serif

    fun loadFromAssets(context: Context) {
        try {
            val list = context.assets.list("fonts")?.toSet() ?: emptySet()
            val geistFonts = mutableListOf<Font>()
            if ("Geist-Regular.ttf" in list) geistFonts += Font("fonts/Geist-Regular.ttf", context.assets, FontWeight.Normal)
            if ("Geist-Medium.ttf" in list) geistFonts += Font("fonts/Geist-Medium.ttf", context.assets, FontWeight.Medium)
            if ("Geist-SemiBold.ttf" in list) geistFonts += Font("fonts/Geist-SemiBold.ttf", context.assets, FontWeight.SemiBold)
            if ("Geist-Bold.ttf" in list) geistFonts += Font("fonts/Geist-Bold.ttf", context.assets, FontWeight.Bold)
            if (geistFonts.isNotEmpty()) geist = FontFamily(geistFonts)

            if ("Fraunces.ttf" in list) {
                fraunces = FontFamily(Font("fonts/Fraunces.ttf", context.assets, FontWeight.SemiBold))
            }
            if ("InstrumentSerif-Regular.ttf" in list) {
                instrumentSerif = FontFamily(Font("fonts/InstrumentSerif-Regular.ttf", context.assets, FontWeight.Normal))
            }
        } catch (_: Exception) {}
    }
}

@Composable
fun FerrousTheme(
    amoledBlack: Boolean = false,
    accent: Color = FerrousColors.Accent,
    content: @Composable () -> Unit
) {
    val bg = if (amoledBlack) FerrousColors.AmoledBg else FerrousColors.DarkBg
    val surface = if (amoledBlack) FerrousColors.AmoledCard else FerrousColors.SurfaceCard

    val scheme = darkColorScheme(
        primary = accent,
        background = bg,
        surface = surface,
        onBackground = FerrousColors.TextPrimary,
        onSurface = FerrousColors.TextPrimary,
        onSurfaceVariant = FerrousColors.TextMuted
    )

    val typo = Typography(
        displaySmall = TextStyle(fontFamily = FerrousFonts.instrumentSerif, fontSize = 32.sp, lineHeight = 36.sp),
        headlineMedium = TextStyle(fontFamily = FerrousFonts.fraunces, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleMedium = TextStyle(fontFamily = FerrousFonts.geist, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        bodyMedium = TextStyle(fontFamily = FerrousFonts.geist, fontWeight = FontWeight.Normal, fontSize = 14.sp),
        labelSmall = TextStyle(fontFamily = FerrousFonts.geist, fontWeight = FontWeight.Medium, fontSize = 11.sp)
    )

    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}
