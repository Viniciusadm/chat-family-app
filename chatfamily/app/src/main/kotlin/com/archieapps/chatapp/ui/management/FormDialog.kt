package com.archieapps.chatapp.ui.management

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val cardShape = RoundedCornerShape(16.dp)
private val buttonShape = RoundedCornerShape(12.dp)
private val titleStyle = textStyle(18, FontWeight.SemiBold)
private val ghostStyle = textStyle(16)
private val actionStyle = textStyle(16, FontWeight.SemiBold)
private val checkStyle = textStyle(15)
private val descriptionStyle = textStyle(14, lineHeight = 20)
val formLabelStyle = textStyle(14, FontWeight.Medium)

class FormAction(
    val text: String,
    val enabled: Boolean,
    val destructive: Boolean = false,
    val spinning: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun <T : Any> FormDialog(
    form: T?,
    title: (T) -> String,
    busy: (T) -> Boolean,
    onClose: () -> Unit,
    action: @Composable (T) -> FormAction,
    content: @Composable (T) -> Unit,
) {
    var latest by remember { mutableStateOf(form) }
    if (form != null) latest = form
    Overlay(form != null, onBack = onClose, backdropLabel = "Fechar") {
        val shown = latest ?: return@Overlay
        val colors = Theme.colors
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxHeight(0.85f), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .padding(horizontal = 20.dp)
                        .fillMaxWidth()
                        .background(colors.card, cardShape)
                        .pointerInput(Unit) {}
                        .semantics { paneTitle = title(shown) }
                        .padding(20.dp),
                ) {
                    Label(title(shown), titleStyle, colors.foreground, Modifier.padding(bottom = 16.dp).semantics { heading() })
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { content(shown) }
                    FormActions(action(shown), busy(shown), onClose)
                }
            }
        }
    }
}

@Composable
private fun FormActions(action: FormAction, busy: Boolean, onClose: () -> Unit) {
    val colors = Theme.colors
    Row(Modifier.padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.End), Alignment.CenterVertically) {
        Pressable(onClose, enabled = !busy, pressedAlpha = 1f) {
            Label("Cancelar", ghostStyle, colors.mutedForeground, Modifier.padding(12.dp))
        }
        Pressable(
            onClick = action.onClick,
            decoration = Modifier.background(if (action.destructive) colors.destructive else colors.primary, buttonShape),
            enabled = action.enabled,
            pressedAlpha = 1f,
            disabledAlpha = 0.5f,
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (action.spinning) Spinner(colors.primaryForeground)
                Label(action.text, actionStyle, colors.primaryForeground)
            }
        }
    }
}

@Composable
fun FormDescription(text: String) =
    Label(text, descriptionStyle, Theme.colors.mutedForeground, Modifier.padding(bottom = 8.dp))

@Composable
fun CheckRow(text: String, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val colors = Theme.colors
    Pressable(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        decoration = Modifier.semantics { toggleableState = ToggleableState(checked) },
        enabled = enabled,
        role = Role.Checkbox,
        pressedAlpha = 1f,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Icon(
                if (checked) R.drawable.ic_checkbox else R.drawable.ic_square_outline,
                22.dp,
                if (checked) colors.primary else colors.controlBorder,
            )
            Label(text, checkStyle, colors.foreground, Modifier.weight(1f))
        }
    }
}

@Composable
fun OutlineButton(
    text: String,
    icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Theme.colors.foreground,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    Pressable(
        onClick = onClick,
        modifier = modifier,
        decoration = Modifier.border(1.dp, Theme.colors.border, buttonShape),
        enabled = enabled,
        pressedAlpha = 0.85f,
        disabledAlpha = 0.5f,
    ) {
        Row(Modifier.padding(horizontal = 17.dp, vertical = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (busy) Spinner(color) else Icon(icon, 18.dp, color)
            Label(text, checkStyle, color)
        }
    }
}
