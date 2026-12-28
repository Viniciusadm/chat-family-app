package com.archieapps.chatapp.ui.access

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.ButtonKind
import com.archieapps.chatapp.ui.components.FamilyBubbles
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val titleStyle = textStyle(26, FontWeight.Bold, lineHeight = 32, align = TextAlign.Center)
private val messageStyle = textStyle(16, lineHeight = 22, align = TextAlign.Center)

@Composable
fun WaitingScreen(leaving: Boolean, onSwitchAccount: () -> Unit) {
    val colors = Theme.colors
    Screen(padTop = true) {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            FamilyBubbles()
            Label(
                "Falta só a aprovação",
                titleStyle,
                colors.foreground,
                Modifier.padding(top = 16.dp, bottom = 8.dp).semantics { heading() },
            )
            Label(
                "Peça para um responsável liberar este aparelho em Gerenciamento.",
                messageStyle,
                colors.mutedForeground,
                Modifier.widthIn(max = 320.dp),
            )
            LoadingDots(Modifier.padding(top = 28.dp))
        }
        ActionButton(
            text = "Usar outra conta",
            onClick = onSwitchAccount,
            modifier = Modifier.padding(24.dp),
            kind = ButtonKind.TONAL,
            busy = leaving,
            icon = R.drawable.ic_log_out_outline,
        )
    }
}
