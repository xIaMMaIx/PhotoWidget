package com.photowidget.app.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String) { SYSTEM("ตามระบบ"), LIGHT("สว่าง"), DARK("มืด") }

object ThemePrefs {
    private fun prefs(context: Context) = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun load(context: Context): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == prefs(context).getString("theme", null) }
            ?: ThemeMode.SYSTEM

    fun save(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString("theme", mode.name).apply()
    }
}

private val Light = lightColorScheme(
    primary = Color(0xFF3B4252),
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFE5E7EB),
    onSecondaryContainer = Color(0xFF1F2430),
    background = Color(0xFFFAFAFA),
    surface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFEEEEF0),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFD8DEE9),
    onPrimary = Color(0xFF1F2430),
    secondaryContainer = Color(0xFF353A45),
    onSecondaryContainer = Color(0xFFE6E8EE),
    background = Color(0xFF121212),
    surface = Color(0xFF121212),
    surfaceVariant = Color(0xFF222226),
)

@Composable
fun ComponentActivity.AppTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    LaunchedEffect(dark) {
        val style = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
