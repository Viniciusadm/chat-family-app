package com.archieapps.chatapp.ui.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val value: String, val label: String) {
    LIGHT("light", "Claro"),
    DARK("dark", "Escuro"),
    SYSTEM("system", "Sistema"),
}

fun ThemeMode.isDark(systemIsDark: Boolean): Boolean = when (this) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemIsDark
}

class ThemeStore(context: Context) {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        ThemeMode.entries.firstOrNull { it.value == preferences.getString(MODE, null) } ?: ThemeMode.SYSTEM,
    )

    val mode: StateFlow<ThemeMode> = current.asStateFlow()

    fun select(mode: ThemeMode) {
        current.value = mode
        preferences.edit { putString(MODE, mode.value) }
    }

    private companion object {
        const val MODE = "theme-mode"
    }
}

private val LocalColors = staticCompositionLocalOf { lightColors }

object Theme {
    val colors: Colors
        @Composable @ReadOnlyComposable
        get() = LocalColors.current
}

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = mode.isDark(isSystemInDarkTheme())

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) darkColors else lightColors
    val selection = remember(colors) { TextSelectionColors(colors.primary, colors.primary.copy(alpha = 0.4f)) }
    CompositionLocalProvider(LocalColors provides colors, LocalTextSelectionColors provides selection, content = content)
}
