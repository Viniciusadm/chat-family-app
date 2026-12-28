package com.archieapps.chatapp.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.textStyle

private val fieldStyle = textStyle(16)
private val fieldShape = RoundedCornerShape(12.dp)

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
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 12.dp,
    minHeight: Dp = 0.dp,
    background: Color = Theme.colors.background,
    onSubmit: (() -> Unit)? = null,
) {
    val colors = Theme.colors
    val sized = fieldStyle.inWholePixels()
    val style = remember(sized, colors) { sized.copy(color = colors.foreground) }
    val cursor = remember(colors) { SolidColor(colors.primary) }
    val described = modifier.fillMaxWidth().semantics {
        contentDescription = placeholder
        if (autofill) kind.autofill()?.let { contentType = it }
    }
    val decorate: @Composable (@Composable () -> Unit) -> Unit = { input ->
        Box(
            modifier = Modifier
                .heightIn(min = minHeight)
                .background(background, fieldShape)
                .border(1.dp, colors.inputBorder, fieldShape)
                .padding(horizontal = horizontalPadding + 1.dp, vertical = verticalPadding + 1.dp),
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
            cursorBrush = cursor,
            decorator = decorate,
        )
    }
}

enum class ButtonKind { PRIMARY, OUTLINE, DANGER }

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    weight: FontWeight = FontWeight.Bold,
    enabled: Boolean = true,
    busy: Boolean = false,
    label: String? = null,
    @DrawableRes icon: Int? = null,
) {
    val colors = Theme.colors
    val content = when (kind) {
        ButtonKind.PRIMARY -> colors.primaryForeground
        ButtonKind.OUTLINE -> colors.foreground
        ButtonKind.DANGER -> colors.destructive
    }
    val surface = if (kind == ButtonKind.PRIMARY) {
        Modifier.background(colors.primary, fieldShape)
    } else {
        Modifier.border(1.dp, colors.border, fieldShape)
    }
    Pressable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        decoration = surface.heightIn(min = 48.dp),
        enabled = enabled && !busy,
        label = label,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) Spinner(content) else if (icon != null) Icon(icon, 18.dp, content)
            if (!busy || icon != null) ButtonLabel(text, weight, content)
        }
    }
}

@Composable
private fun ButtonLabel(text: String, weight: FontWeight, color: Color) =
    Label(text, remember(weight) { textStyle(16, weight) }, color)
