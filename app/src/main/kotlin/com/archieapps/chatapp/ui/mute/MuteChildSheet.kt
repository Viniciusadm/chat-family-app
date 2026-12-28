package com.archieapps.chatapp.ui.mute

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.data.members.ChildMute
import com.archieapps.chatapp.data.members.MuteScope
import com.archieapps.chatapp.data.members.findDirectMute
import com.archieapps.chatapp.data.members.findGeneralMute
import com.archieapps.chatapp.data.members.formatMuteUntil
import com.archieapps.chatapp.data.members.nextExpiry
import com.archieapps.chatapp.data.sync.SyncEngine
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

private val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val optionShape = RoundedCornerShape(16.dp)
private val titleStyle = textStyle(18, FontWeight.SemiBold)
private val subtitleStyle = textStyle(14)
private val optionStyle = textStyle(16, FontWeight.SemiBold)
private val metaStyle = textStyle(12)
private val activeMetaStyle = textStyle(12, FontWeight.SemiBold)
private val buttonStyle = textStyle(14, FontWeight.SemiBold)

class MuteControl(private val sync: SyncEngine, private val messenger: Messenger, private val scope: CoroutineScope) {
    private val working = MutableStateFlow<MuteScope?>(null)

    val mutes: StateFlow<List<ChildMute>> = sync.childMutes
    val busy: StateFlow<MuteScope?> = working.asStateFlow()

    fun mute(childId: String, name: String, muteScope: MuteScope, onDone: () -> Unit) = change(muteScope, onDone) {
        sync.mute(childId, muteScope)
        if (muteScope == MuteScope.ALL) "Silêncio de 1h ativado para $name em todas as conversas" else "Silêncio de 1h ativado para $name"
    }

    fun unmute(childId: String, muteScope: MuteScope, onDone: () -> Unit) = change(muteScope, onDone) {
        sync.unmute(childId, muteScope)
        "Silêncio cancelado"
    }

    private fun change(muteScope: MuteScope, onDone: () -> Unit, action: suspend () -> String) {
        if (!working.compareAndSet(null, muteScope)) return
        scope.launch {
            try {
                messenger.toast(action())
                onDone()
            } catch (_: IOException) {
                messenger.alert("Não foi possível alterar o silêncio", "Verifique sua conexão e tente novamente.")
            } finally {
                working.value = null
            }
        }
    }
}

@Composable
fun MuteChildSheet(
    visible: Boolean,
    childId: String,
    childName: String,
    adultId: String,
    control: MuteControl,
    onClose: () -> Unit,
    withDirectOption: Boolean = true,
) {
    Overlay(visible, onBack = onClose, backdropLabel = "Fechar opções de silêncio") {
        val colors = Theme.colors
        val mutes by control.mutes.collectAsStateWithLifecycle()
        val busy by control.busy.collectAsStateWithLifecycle()
        val now = currentTime(mutes)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(colors.background, sheetShape)
                .pointerInput(Unit) {}
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Label("Silenciar $childName", titleStyle, colors.foreground, Modifier.semantics { heading() })
                Label(
                    "Durante 1 hora, $childName não consegue enviar mensagens. Ainda dá para ler e reagir.",
                    subtitleStyle,
                    colors.mutedForeground,
                    Modifier.padding(top = 4.dp),
                )
            }
            if (withDirectOption) {
                MuteOption(
                    icon = R.drawable.ic_person_outline,
                    title = "Só para mim",
                    description = "Bloqueia apenas a conversa com você",
                    activeUntil = findDirectMute(mutes, childId, adultId, now)?.until(now),
                    busy = busy == MuteScope.DIRECT,
                    enabled = busy == null,
                    onMute = { control.mute(childId, childName, MuteScope.DIRECT, onClose) },
                    onUnmute = { control.unmute(childId, MuteScope.DIRECT, onClose) },
                )
            }
            MuteOption(
                icon = R.drawable.ic_people_outline,
                title = "Em todas as conversas",
                description = "Bloqueia conversas e grupos",
                activeUntil = findGeneralMute(mutes, childId, now)?.until(now),
                busy = busy == MuteScope.ALL,
                enabled = busy == null,
                onMute = { control.mute(childId, childName, MuteScope.ALL, onClose) },
                onUnmute = { control.unmute(childId, MuteScope.ALL, onClose) },
            )
        }
    }
}

@Composable
private fun currentTime(mutes: List<ChildMute>): Long {
    var refresh by remember { mutableIntStateOf(0) }
    val now = remember(mutes, refresh) { System.currentTimeMillis() }
    LaunchedEffect(mutes, refresh) {
        val expiry = nextExpiry(mutes, now) ?: return@LaunchedEffect
        delay(expiry - now + 1)
        refresh++
    }
    return now
}

private fun ChildMute.until(now: Long): String = formatMuteUntil(expiresAt.toLocalTime(), now.toLocalTime().toLocalDate())

@Composable
private fun MuteOption(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    activeUntil: String?,
    busy: Boolean,
    enabled: Boolean,
    onMute: () -> Unit,
    onUnmute: () -> Unit,
) {
    val colors = Theme.colors
    val active = activeUntil != null
    Column(
        modifier = Modifier.fillMaxWidth().background(colors.muted, optionShape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(40.dp).background(if (active) colors.destructive else colors.primaryTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, 20.dp, if (active) colors.destructiveForeground else colors.primary)
            }
            Column(Modifier.weight(1f)) {
                Label(title, optionStyle, colors.foreground)
                Label(
                    text = if (active) "Silêncio ativo até $activeUntil" else description,
                    style = if (active) activeMetaStyle else metaStyle,
                    color = if (active) colors.destructive else colors.mutedForeground,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active) {
                MuteButton("Cancelar", "Cancelar silêncio: $title", enabled, onUnmute, Modifier.weight(1f), outline = true)
                MuteButton("Renovar 1h", "Renovar silêncio por 1 hora: $title", enabled, onMute, Modifier.weight(1f), busy = busy)
            } else {
                MuteButton("Silenciar por 1h", "Silenciar por 1 hora: $title", enabled, onMute, Modifier.weight(1f), busy = busy)
            }
        }
    }
}

@Composable
private fun MuteButton(
    text: String,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    outline: Boolean = false,
    busy: Boolean = false,
) {
    val colors = Theme.colors
    val surface = if (outline) Modifier.border(1.dp, colors.controlBorder, CircleShape) else Modifier.background(colors.primary, CircleShape)
    Pressable(onClick, modifier, surface.heightIn(min = 44.dp), enabled = enabled, label = label, pressedAlpha = 0.75f) {
        if (busy) {
            Spinner(colors.primaryForeground)
        } else {
            CompactFontScale { Label(text, buttonStyle, if (outline) colors.foreground else colors.primaryForeground) }
        }
    }
}
