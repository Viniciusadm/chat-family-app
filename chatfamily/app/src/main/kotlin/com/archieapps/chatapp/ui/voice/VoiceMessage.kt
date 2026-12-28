package com.archieapps.chatapp.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlin.math.roundToInt

private const val STEP_MILLIS = 5_000

private val rateStyle = textStyle(11, FontWeight.SemiBold)
private val timeStyle = textStyle(11)
private val rateShape = RoundedCornerShape(12.dp)

fun formatSeconds(seconds: Double): String {
    val whole = seconds.toInt()
    return "${whole / 60}:${(whole % 60).toString().padStart(2, '0')}"
}

@Composable
fun VoiceMessage(messageId: String, seconds: Double, mine: Boolean, player: VoicePlayer, modifier: Modifier = Modifier) {
    val colors = Theme.colors
    val playing by remember(messageId, player) { derivedStateOf { player.playingId == messageId } }
    val loading by remember(messageId, player) { derivedStateOf { player.loadingId == messageId } }
    val duration = player.duration(messageId) ?: (seconds * 1_000).toInt()
    var dragged by remember { mutableStateOf<Float?>(null) }
    val progress = {
        dragged ?: if (duration > 0) (player.position(messageId).toFloat() / duration).coerceIn(0f, 1f) else 0f
    }
    val time by remember(messageId, player, duration) {
        derivedStateOf {
            val shown = dragged?.let { (it * duration).toInt() } ?: if (playing) player.position(messageId) else duration
            formatSeconds(shown / 1_000.0)
        }
    }
    Row(modifier.width(240.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Pressable(
            onClick = { player.toggle(messageId) },
            decoration = Modifier.size(42.dp).background(if (mine) colors.primaryTintStrong else colors.muted, CircleShape),
            enabled = !loading,
            label = if (loading) "Carregando áudio" else if (playing) "Pausar áudio" else "Reproduzir áudio",
            pressedAlpha = 1f,
            disabledAlpha = 0.7f,
        ) {
            when {
                loading -> Spinner(colors.primary)
                playing -> Icon(R.drawable.ic_pause, 20.dp, colors.primary)
                else -> Icon(R.drawable.ic_play, 20.dp, colors.primary, Modifier.offset(x = 1.dp))
            }
        }
        Pressable(
            onClick = player::changeRate,
            decoration = Modifier.widthIn(min = 34.dp).background(colors.progressTrack, rateShape).padding(horizontal = 8.dp, vertical = 4.dp),
            label = "Velocidade ${player.rate.toString().replace('.', ',')}x",
            pressedAlpha = 1f,
        ) {
            CompactFontScale { Label("${player.rate}x", rateStyle, colors.timestamp) }
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            VoiceTrack(
                progress = progress,
                description = { "${formatSeconds(player.position(messageId) / 1_000.0)} de ${formatSeconds(duration / 1_000.0)}" },
                onDrag = { dragged = it },
                onSeek = {
                    player.seek(messageId, (it * duration).toInt())
                    dragged = null
                },
                onStep = { player.seek(messageId, (player.position(messageId) + it).coerceIn(0, duration)) },
            )
            Label(time, timeStyle, colors.timestamp)
        }
    }
}

@Composable
private fun VoiceTrack(
    progress: () -> Float,
    description: () -> String,
    onDrag: (Float?) -> Unit,
    onSeek: (Float) -> Unit,
    onStep: (Int) -> Unit,
) {
    val colors = Theme.colors
    val drag by rememberUpdatedState(onDrag)
    val seek by rememberUpdatedState(onSeek)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) { detectSeek({ drag(it) }, { seek(it) }) }
            .semantics {
                contentDescription = "Posição do áudio"
                stateDescription = description()
                customActions = listOf(step("Avançar 5 segundos", STEP_MILLIS, onStep), step("Voltar 5 segundos", -STEP_MILLIS, onStep))
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(colors.border)
                .drawBehind {
                    drawRoundRect(colors.audioProgress, size = Size(size.width * progress(), size.height), cornerRadius = CornerRadius(size.height / 2))
                },
        )
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val knob = measurable.measure(constraints.copy(minWidth = 0))
                    layout(constraints.maxWidth, knob.height) {
                        knob.placeWithLayer((constraints.maxWidth * progress()).roundToInt() - knob.width / 2, 0)
                    }
                }
                .size(14.dp)
                .shadow(2.dp, CircleShape)
                .background(colors.audioProgress, CircleShape)
                .border(2.dp, colors.background, CircleShape),
        )
    }
}

private fun step(label: String, millis: Int, onStep: (Int) -> Unit) = CustomAccessibilityAction(label) {
    onStep(millis)
    true
}

private suspend fun PointerInputScope.detectSeek(onDrag: (Float?) -> Unit, onSeek: (Float) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    fun fraction(x: Float) = (x / size.width).coerceIn(0f, 1f)
    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
    if (start == null) {
        val up = currentEvent.changes.firstOrNull { it.id == down.id }
        if (up != null && up.changedToUp()) {
            up.consume()
            onSeek(fraction(up.position.x))
        }
        return@awaitEachGesture
    }
    var last = fraction(start.position.x)
    onDrag(last)
    val completed = horizontalDrag(start.id) {
        last = fraction(it.position.x)
        onDrag(last)
        it.consume()
    }
    if (completed) onSeek(last) else onDrag(null)
}
