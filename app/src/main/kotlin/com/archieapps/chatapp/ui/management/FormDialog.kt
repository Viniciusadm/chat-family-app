package com.archieapps.chatapp.ui.management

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.ButtonKind
import com.archieapps.chatapp.ui.components.DialogCard
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val checkStyle = textStyle(16, FontWeight.Medium)
private val descriptionStyle = textStyle(16, lineHeight = 22)
val formLabelStyle = textStyle(15, FontWeight.Bold)

class FormAction(
    val text: String,
    val enabled: Boolean,
    val destructive: Boolean = false,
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
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxHeight(0.85f), contentAlignment = Alignment.Center) {
                DialogCard(title(shown)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { content(shown) }
                    FormActions(action(shown), busy(shown), onClose)
                }
            }
        }
    }
}

@Composable
private fun FormActions(action: FormAction, busy: Boolean, onClose: () -> Unit) = Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(8.dp)) {
    ActionButton("Cancelar", onClose, Modifier.weight(1f), kind = ButtonKind.TONAL, enabled = !busy)
    ActionButton(
        text = action.text,
        onClick = action.onClick,
        modifier = Modifier.weight(1f),
        kind = if (action.destructive) ButtonKind.DANGER_FILLED else ButtonKind.PRIMARY,
        enabled = action.enabled,
        busy = busy,
    )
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
                24.dp,
                if (checked) colors.primary else colors.controlBorder,
            )
            Label(text, checkStyle, colors.foreground, Modifier.weight(1f))
        }
    }
}
