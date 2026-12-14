package com.zero.assistant.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat

enum class ZeroThemeMode(val persistenceValue: String, val label: String) {
    System("system", "System / Default"),
    Dark("dark", "Dark"),
    Light("light", "Light"),
}

class ZeroThemePreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mode(): ZeroThemeMode = ZeroThemeMode.entries.firstOrNull { it.persistenceValue == preferences.getString(KEY_MODE, ZeroThemeMode.System.persistenceValue) } ?: ZeroThemeMode.System
    fun setMode(mode: ZeroThemeMode) = preferences.edit().putString(KEY_MODE, mode.persistenceValue).apply()

    companion object {
        private const val PREFS = "zero_theme"
        private const val KEY_MODE = "mode"
    }
}

object ZeroGlassTokens {
    val cardShape = RoundedCornerShape(20.dp)
    val capsuleShape = RoundedCornerShape(50)
    val iconSize = 20.dp
    val cardPadding = 16.dp
    val sectionSpacing = 12.dp
    val borderAlpha = 0.16f
}

fun zeroDarkColors() = darkColorScheme(
    primary = FlagshipColors.Teal,
    onPrimary = FlagshipColors.Obsidian,
    secondary = FlagshipColors.Purple,
    onSecondary = FlagshipColors.PureWhite,
    tertiary = FlagshipColors.Purple,
    background = FlagshipColors.Obsidian,
    onBackground = FlagshipColors.PureWhite,
    surface = FlagshipColors.Charcoal,
    onSurface = FlagshipColors.PureWhite,
    surfaceVariant = Color(0xFF1A2030),
    onSurfaceVariant = FlagshipColors.Slate,
    primaryContainer = Color(0xFF123A38),
    onPrimaryContainer = FlagshipColors.Teal,
    secondaryContainer = Color(0xFF30284D),
    onSecondaryContainer = Color(0xFFC4B5FD),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF263142),
    error = Color(0xFFFF8D9A),
)

fun zeroLightColors() = lightColorScheme(
    primary = FlagshipColors.RichTeal,
    onPrimary = Color.White,
    secondary = FlagshipColors.RoyalPurple,
    onSecondary = Color.White,
    tertiary = FlagshipColors.RoyalPurple,
    background = FlagshipColors.Pearl,
    onBackground = FlagshipColors.Ink,
    surface = Color.White,
    onSurface = FlagshipColors.Ink,
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = FlagshipColors.MutedSlate,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF115E59),
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF5B21B6),
    outline = FlagshipColors.Hairline,
    outlineVariant = Color(0xFFE8EDF4),
)

fun zeroTypography() = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 54.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, letterSpacing = (-0.25).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
)

@Composable
fun ZeroTheme(mode: ZeroThemeMode, content: @Composable () -> Unit) {
    val useDarkTheme = when (mode) {
        ZeroThemeMode.System -> isSystemInDarkTheme()
        ZeroThemeMode.Dark -> true
        ZeroThemeMode.Light -> false
    }
    val view = LocalView.current
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        val background = (if (useDarkTheme) FlagshipColors.Obsidian else FlagshipColors.Pearl).toArgb()
        window.decorView.setBackgroundColor(background)
        window.statusBarColor = background
        window.navigationBarColor = background
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !useDarkTheme
            isAppearanceLightNavigationBars = !useDarkTheme
        }
    }
    Crossfade(targetState = useDarkTheme, animationSpec = tween(300), label = "ZERO theme") { dark ->
        MaterialTheme(
            colorScheme = if (dark) zeroDarkColors() else zeroLightColors(),
            typography = zeroTypography(),
            content = content,
        )
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        val next = current.baseContext
        if (next === current) break
        current = next
    }
    return current as? Activity
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, shape: Shape = ZeroGlassTokens.cardShape, content: @Composable () -> Unit) {
    val isDark = MaterialTheme.colorScheme.background == FlagshipColors.Obsidian
    val surface = if (isDark) FlagshipColors.Charcoal.copy(alpha = 0.85f) else Color.White
    val border = if (isDark) {
        Brush.linearGradient(listOf(FlagshipColors.Teal.copy(alpha = 0.3f), FlagshipColors.Purple.copy(alpha = 0.3f)))
    } else {
        Brush.linearGradient(listOf(FlagshipColors.Hairline, FlagshipColors.Hairline))
    }
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxWidth().background(border, shape).padding(1.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            colors = CardDefaults.cardColors(containerColor = surface),
            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 2.dp else 4.dp),
            content = { Column(Modifier.padding(ZeroGlassTokens.cardPadding)) { content() } },
        )
    }
}

@Composable
fun GlassIconButton(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)),
        content = content,
    )
}

@Composable
fun ThemeModeSelector(mode: ZeroThemeMode, onModeChange: (ZeroThemeMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ZeroThemeMode.entries.forEach { option ->
            FilterChip(
                selected = mode == option,
                onClick = { onModeChange(option) },
                modifier = Modifier.weight(1f),
                shape = ZeroGlassTokens.capsuleShape,
                label = { Text(option.name, maxLines = 1, softWrap = false) },
            )
        }
    }
}
