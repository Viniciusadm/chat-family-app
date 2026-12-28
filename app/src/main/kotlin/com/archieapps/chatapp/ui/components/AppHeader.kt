package com.archieapps.chatapp.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val titleStyle = textStyle(30, FontWeight.Bold)
private val titleWithBackStyle = textStyle(20, FontWeight.Bold)

class StatusBarIcons {
    private var lightRequests by mutableIntStateOf(0)

    val forceLight: Boolean get() = lightRequests > 0

    fun request() {
        lightRequests++
    }

    fun release() {
        lightRequests--
    }
}

val LocalStatusBarIcons = staticCompositionLocalOf { StatusBarIcons() }

@Composable
fun LightStatusBarIcons() {
    val icons = LocalStatusBarIcons.current
    DisposableEffect(icons) {
        icons.request()
        onDispose { icons.release() }
    }
}

class HeaderAction(val label: String, val onClick: () -> Unit, val content: @Composable () -> Unit)

@Composable
fun HeaderIcon(@DrawableRes id: Int) = Icon(id, 24.dp, Theme.colors.foreground)

@Composable
fun AppHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: List<HeaderAction> = emptyList(),
    titleLabel: String = title,
    onTitle: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    surface: Color = Theme.colors.background,
) {
    val colors = Theme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface)
            .statusBarsPadding()
            .padding(start = if (onBack == null) 20.dp else 8.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Pressable(onBack, Modifier.size(44.dp), label = "Voltar", pressedAlpha = 0.7f) {
                Icon(R.drawable.ic_arrow_back, 24.dp, colors.foreground)
            }
        }
        val style = if (onBack == null) titleStyle else titleWithBackStyle
        if (onTitle == null) {
            HeaderTitle(title, style, leading, Modifier.weight(1f))
        } else {
            Pressable(onTitle, Modifier.weight(1f), label = titleLabel, pressedAlpha = 0.7f, contentAlignment = Alignment.CenterStart) {
                HeaderTitle(title, style, leading, Modifier.fillMaxWidth())
            }
        }
        if (actions.isEmpty()) {
            Spacer(Modifier.size(44.dp))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (action in actions) {
                    Pressable(action.onClick, Modifier.size(44.dp), label = action.label, pressedAlpha = 0.7f) { action.content() }
                }
            }
        }
    }
}

@Composable
private fun HeaderTitle(title: String, style: TextStyle, leading: (@Composable () -> Unit)?, modifier: Modifier) {
    Row(modifier.heightIn(min = 44.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        leading?.invoke()
        Label(title, style, Theme.colors.foreground, Modifier.semantics { heading() }, maxLines = 1)
    }
}
