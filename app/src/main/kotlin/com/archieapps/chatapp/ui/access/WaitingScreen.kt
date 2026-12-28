package com.archieapps.chatapp.ui.access

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private val titleStyle = textStyle(22, FontWeight.SemiBold, align = TextAlign.Center)
private val messageStyle = textStyle(15, align = TextAlign.Center)
private val actionStyle = textStyle(15, FontWeight.SemiBold)
private val actionShape = RoundedCornerShape(12.dp)

@Composable
fun WaitingScreen(leaving: Boolean, onSwitchAccount: () -> Unit) {
    val colors = Theme.colors
    Screen(background = colors.muted, padTop = true) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.padding(bottom = 24.dp).size(80.dp).background(colors.primaryTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(R.drawable.ic_time_outline, 40.dp, colors.primary)
            }
            Label(
                "Aguardando aprovação do dispositivo",
                titleStyle,
                colors.foreground,
                Modifier.padding(bottom = 12.dp).semantics { heading() },
            )
            Label("Peça para um responsável liberar o acesso", messageStyle, colors.mutedForeground, Modifier.widthIn(max = 280.dp))
            LoadingDots(Modifier.padding(top = 28.dp))
            Pressable(
                onClick = onSwitchAccount,
                modifier = Modifier.padding(top = 40.dp),
                decoration = Modifier
                    .border(1.dp, colors.border, actionShape)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 21.dp),
                enabled = !leaving,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (leaving) Spinner(colors.foreground) else Icon(R.drawable.ic_log_out_outline, 18.dp, colors.foreground)
                    Label("Usar outra conta", actionStyle, colors.foreground)
                }
            }
        }
    }
}
