package com.archieapps.chatapp.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.bottomHairline
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.textStyle

private val fieldStyle = textStyle(15)

@Composable
fun SearchBar(query: TextFieldState, placeholder: String = "Buscar em mensagens", focus: FocusRequester? = null) {
    val colors = Theme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .background(colors.background)
            .bottomHairline(colors.border)
            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp).background(colors.muted, CircleShape).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(R.drawable.ic_search, 18.dp, colors.mutedForeground)
            CompactFontScale {
                val sized = fieldStyle.inWholePixels()
                BasicTextField(
                    state = query,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp)
                        .then(if (focus == null) Modifier else Modifier.focusRequester(focus))
                        .semantics { contentDescription = "Campo de busca de mensagens" },
                    textStyle = remember(sized, colors) { sized.copy(color = colors.foreground) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    onKeyboardAction = { close -> close() },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    cursorBrush = remember(colors) { SolidColor(colors.primary) },
                    decorator = { input ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.text.isEmpty()) Label(placeholder, fieldStyle, colors.inputPlaceholder, maxLines = 1)
                            input()
                        }
                    },
                )
            }
            if (query.text.isNotEmpty()) {
                Pressable({ query.clearText() }, Modifier.size(24.dp), label = "Limpar busca", pressedAlpha = 0.6f) {
                    Icon(R.drawable.ic_close_circle, 18.dp, colors.mutedForeground)
                }
            }
        }
    }
}
