package com.archieapps.chatapp.ui.conversation

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.data.ReplySnapshot
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.textStyle
import com.archieapps.chatapp.ui.voice.VoiceCapture
import com.archieapps.chatapp.ui.voice.formatSeconds
import kotlinx.coroutines.delay

private const val RECORDING_TICK = 250L

private val inputStyle = textStyle(15)
private val previewTitleStyle = textStyle(12, FontWeight.Bold)
private val previewStyle = textStyle(14)
private val bannerStyle = textStyle(14, align = TextAlign.Center)
private val optionStyle = textStyle(14, FontWeight.SemiBold)
private val timerStyle = textStyle(14, FontWeight.Bold, align = TextAlign.End)
private val shellShape = RoundedCornerShape(22.dp)
private val previewShape = RoundedCornerShape(12.dp)
private val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

@Composable
fun Composer(
    draft: TextFieldState,
    reply: ReplySnapshot?,
    editing: EditTarget?,
    focus: FocusRequester,
    onSubmit: () -> Unit,
    onAttach: () -> Unit,
    capture: VoiceCapture,
    onRecord: () -> Unit,
    onCancelReply: () -> Unit,
    onCancelEdit: () -> Unit,
) {
    val colors = Theme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.chatInputBg)
            .drawBehind { drawRect(colors.border, size = Size(size.width, 1f)) }
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(12.dp),
    ) {
        if (editing != null) {
            Preview("Editando mensagem", editing.original, colors.accent, "Cancelar edição", onCancelEdit, R.drawable.ic_pencil)
        } else if (reply != null) {
            Preview(reply.senderName, reply.preview, colors.primary, "Cancelar resposta", onCancelReply)
        }
        val recordingSince = capture.startedAt
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (editing == null) {
                        Pressable(
                            onAttach,
                            Modifier.size(36.dp),
                            enabled = recordingSince == null,
                            label = "Anexar imagem",
                            pressedAlpha = 0.85f,
                            pressedScale = 0.97f,
                        ) {
                            Icon(R.drawable.ic_add, 26.dp, colors.mutedForeground)
                        }
                    }
                    MessageField(draft, editing != null, focus, Modifier.weight(1f))
                }
                if (recordingSince != null) RecordingStatus(recordingSince, Modifier.matchParentSize())
            }
            SubmitButton(draft, editing, capture, onSubmit, onRecord)
        }
    }
}

@Composable
private fun MessageField(draft: TextFieldState, editing: Boolean, focus: FocusRequester, modifier: Modifier) {
    val colors = Theme.colors
    val sized = inputStyle.inWholePixels()
    BasicTextField(
        state = draft,
        modifier = modifier
            .focusRequester(focus)
            .semantics { contentDescription = if (editing) "Editar mensagem" else "Mensagem" },
        textStyle = remember(sized, colors) { sized.copy(color = colors.foreground) },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        cursorBrush = remember(colors) { SolidColor(colors.primary) },
        decorator = { input ->
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .background(colors.background, shellShape)
                    .border(1.dp, colors.inputBorder, shellShape)
                    .padding(horizontal = 17.dp, vertical = 13.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.text.isEmpty()) {
                    Label(if (editing) "Edite a mensagem" else "Digite uma mensagem", inputStyle, colors.inputPlaceholder, maxLines = 1)
                }
                Box(Modifier.heightIn(max = 120.dp), propagateMinConstraints = true) { input() }
            }
        },
    )
}

@Composable
private fun SubmitButton(draft: TextFieldState, editing: EditTarget?, capture: VoiceCapture, onSubmit: () -> Unit, onRecord: () -> Unit) {
    val hasText by remember(draft) { derivedStateOf { draft.text.isNotBlank() } }
    if (editing != null) {
        val changed by remember(draft, editing) { derivedStateOf { draft.text.trim().toString() != editing.original } }
        RoundButton(R.drawable.ic_checkmark, 20.dp, "Salvar edição", onSubmit, enabled = hasText && changed)
    } else if (hasText) {
        RoundButton(R.drawable.ic_send, 18.dp, "Enviar mensagem", onSubmit)
    } else {
        RecordButton(capture, onRecord)
    }
}

@Composable
private fun RecordButton(capture: VoiceCapture, onRecord: () -> Unit) {
    val colors = Theme.colors
    val press by rememberUpdatedState(onRecord)
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = if (pressed) 0.85f else 1f
                scaleX = if (pressed) 0.97f else 1f
                scaleY = scaleX
            }
            .size(44.dp)
            .background(colors.primary, CircleShape)
            .pointerInput(capture) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    press()
                    var completed = false
                    try {
                        completed = waitForUpOrCancelIgnoringBounds()
                    } finally {
                        pressed = false
                        capture.release(discard = !completed)
                    }
                }
            }
            .semantics {
                contentDescription = "Gravar mensagem de voz"
                role = Role.Button
                onClick(if (capture.startedAt == null) "gravar" else "enviar") {
                    if (capture.startedAt == null) press() else capture.release()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(R.drawable.ic_mic, 20.dp, colors.primaryForeground)
    }
}

private suspend fun AwaitPointerEventScope.waitForUpOrCancelIgnoringBounds(): Boolean {
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.all { it.changedToUp() }) return true
        if (event.changes.none { it.pressed }) return false
        event.changes.forEach { it.consume() }
    }
}

@Composable
private fun RecordingStatus(since: Long, modifier: Modifier) {
    val colors = Theme.colors
    val seconds by produceState(0L, since) {
        while (true) {
            value = (SystemClock.elapsedRealtime() - since) / 1_000
            delay(RECORDING_TICK)
        }
    }
    Row(
        modifier = modifier
            .background(colors.muted, previewShape)
            .pointerInput(Unit) {}
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Gravando mensagem de voz" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(colors.recording, CircleShape))
        Label("Solte para enviar", optionStyle, colors.recording, Modifier.weight(1f), maxLines = 1)
        Label(formatSeconds(seconds.toDouble()), timerStyle, colors.foreground, Modifier.widthIn(min = 38.dp))
    }
}

@Composable
private fun RoundButton(@DrawableRes icon: Int, iconSize: Dp, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = Theme.colors
    Pressable(
        onClick = onClick,
        decoration = Modifier.size(44.dp).background(colors.primary, CircleShape),
        enabled = enabled,
        label = label,
        pressedAlpha = 0.85f,
        disabledAlpha = 0.5f,
        pressedScale = 0.97f,
    ) {
        Icon(icon, iconSize, colors.primaryForeground)
    }
}

@Composable
private fun Preview(
    title: String,
    text: String,
    accent: Color,
    cancelLabel: String,
    onCancel: () -> Unit,
    @DrawableRes icon: Int? = null,
) {
    val colors = Theme.colors
    Row(
        modifier = Modifier
            .padding(bottom = 8.dp)
            .fillMaxWidth()
            .clip(previewShape)
            .background(colors.background)
            .drawBehind { drawRect(accent, size = Size(4.dp.toPx(), size.height)) }
            .border(1.dp, colors.border, previewShape)
            .padding(start = 4.dp, top = 1.dp, end = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, 16.dp, accent)
            Column(Modifier.weight(1f)) {
                Label(title, previewTitleStyle, accent, maxLines = 1)
                Label(text.replace('\n', ' '), previewStyle, colors.mutedForeground, Modifier.padding(top = 2.dp), maxLines = 1)
            }
        }
        val interactions = remember { MutableInteractionSource() }
        val pressed by interactions.collectIsPressedAsState()
        Box(
            modifier = Modifier
                .padding(end = 4.dp)
                .size(36.dp)
                .background(if (pressed) colors.muted else Color.Transparent, CircleShape)
                .clickable(interactions, indication = null, role = Role.Button, onClick = onCancel)
                .semantics { contentDescription = cancelLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(R.drawable.ic_close, 18.dp, colors.mutedForeground)
        }
    }
}

@Composable
fun ReadOnlyBanner(@DrawableRes icon: Int, text: String) {
    val colors = Theme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.muted)
            .drawBehind { drawRect(colors.border, size = Size(size.width, 1f)) }
            .navigationBarsPadding()
            .padding(16.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 16.dp, colors.mutedForeground)
        Label(text, bannerStyle, colors.mutedForeground, Modifier.weight(1f, fill = false))
    }
}

@Composable
fun AttachmentSheet(visible: Boolean, onCamera: () -> Unit, onGallery: () -> Unit, onClose: () -> Unit) {
    Overlay(visible, onBack = onClose, backdropLabel = "Fechar menu de anexos") {
        val colors = Theme.colors
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(colors.background, sheetShape)
                .pointerInput(Unit) {}
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            val option = Modifier.weight(1f)
            AttachmentOption(R.drawable.ic_camera, "Câmera", colors.primary, colors.primaryForeground, option) {
                onClose()
                onCamera()
            }
            AttachmentOption(R.drawable.ic_image, "Galeria", colors.accent, colors.accentForeground, option) {
                onClose()
                onGallery()
            }
        }
    }
}

@Composable
private fun AttachmentOption(
    @DrawableRes icon: Int,
    label: String,
    background: Color,
    foreground: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Pressable(onClick, modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(56.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, 24.dp, foreground)
            }
            Label(label, optionStyle, Theme.colors.foreground)
        }
    }
}
