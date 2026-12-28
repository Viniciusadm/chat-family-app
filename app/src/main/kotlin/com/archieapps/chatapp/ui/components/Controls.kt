package com.archieapps.chatapp.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.ControlShape
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.textStyle

private val fieldStyle = textStyle(16)
private val buttonStyle = textStyle(16, FontWeight.Bold, align = TextAlign.Center)
private val textButtonStyle = textStyle(15, FontWeight.Bold, align = TextAlign.Center)

enum class FieldKind { NAME, EMAIL, CODE, PASSWORD, NEW_PASSWORD }

private fun FieldKind.keyboard() = when (this) {
    FieldKind.NAME -> KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)
    FieldKind.EMAIL -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Done)
    FieldKind.CODE -> KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done)
    FieldKind.PASSWORD, FieldKind.NEW_PASSWORD ->
        KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
}

private fun FieldKind.autofill() = when (this) {
    FieldKind.NAME -> ContentType.PersonFullName
    FieldKind.EMAIL -> ContentType.EmailAddress
    FieldKind.PASSWORD -> ContentType.Password
    FieldKind.NEW_PASSWORD -> ContentType.NewPassword
    FieldKind.CODE -> null
}

@Composable
fun Field(
    state: TextFieldState,
    placeholder: String,
    kind: FieldKind,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    autofill: Boolean = true,
    onSubmit: (() -> Unit)? = null,
) {
    val colors = Theme.colors
    val sized = fieldStyle.inWholePixels()
    val style = remember(sized, colors) { sized.copy(color = colors.foreground) }
    val cursor = remember(colors) { SolidColor(colors.primary) }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val described = modifier.fillMaxWidth().semantics {
        contentDescription = placeholder
        if (autofill) kind.autofill()?.let { contentType = it }
    }
    val decorate = TextFieldDecorator { input ->
        Box(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .background(colors.field, ControlShape)
                .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.controlBorder, ControlShape)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (state.text.isEmpty()) Label(placeholder, fieldStyle, colors.inputPlaceholder, maxLines = 1)
            input()
        }
    }
    if (kind == FieldKind.PASSWORD || kind == FieldKind.NEW_PASSWORD) {
        BasicSecureTextField(
            state = state,
            modifier = described,
            enabled = enabled,
            textStyle = style,
            keyboardOptions = kind.keyboard(),
            onKeyboardAction = { close -> onSubmit?.invoke() ?: close() },
            interactionSource = interactions,
            cursorBrush = cursor,
            decorator = decorate,
        )
    } else {
        BasicTextField(
            state = state,
            modifier = described,
            enabled = enabled,
            textStyle = style,
            keyboardOptions = kind.keyboard(),
            onKeyboardAction = { close -> onSubmit?.invoke() ?: close() },
            lineLimits = TextFieldLineLimits.SingleLine,
            interactionSource = interactions,
            cursorBrush = cursor,
            decorator = decorate,
        )
    }
}

enum class ButtonKind { PRIMARY, TONAL, DANGER, DANGER_FILLED }

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    enabled: Boolean = true,
    busy: Boolean = false,
    label: String? = null,
    @DrawableRes icon: Int? = null,
) {
    val colors = Theme.colors
    val active = enabled || busy
    val surface = when {
        !active && kind == ButtonKind.PRIMARY -> colors.primaryTintStrong
        !active -> colors.muted
        kind == ButtonKind.PRIMARY -> colors.action
        kind == ButtonKind.DANGER_FILLED -> colors.danger
        else -> colors.muted
    }
    val content = when {
        !active && kind == ButtonKind.PRIMARY -> colors.primary
        !active -> colors.mutedForeground
        kind == ButtonKind.PRIMARY -> colors.actionForeground
        kind == ButtonKind.DANGER_FILLED -> colors.dangerForeground
        kind == ButtonKind.DANGER -> colors.destructive
        else -> colors.foreground
    }
    Pressable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        decoration = Modifier.background(surface, ControlShape).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        enabled = enabled && !busy,
        label = label,
        pressedAlpha = 0.85f,
        disabledAlpha = 1f,
        pressedScale = 0.98f,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) Spinner(content) else if (icon != null) Icon(icon, 20.dp, content)
            if (!busy || icon != null) CompactFontScale { Label(text, buttonStyle, content, maxLines = 2) }
        }
    }
}

@Composable
fun TextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Pressable(
        onClick = onClick,
        modifier = modifier,
        decoration = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
        enabled = enabled,
    ) {
        Label(text, textButtonStyle, Theme.colors.primary)
    }
}
