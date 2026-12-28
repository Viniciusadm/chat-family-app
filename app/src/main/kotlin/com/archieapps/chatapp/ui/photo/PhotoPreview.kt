package com.archieapps.chatapp.ui.photo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.media.Area
import com.archieapps.chatapp.core.media.Extent
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.PickedImage
import com.archieapps.chatapp.core.media.fitInside
import com.archieapps.chatapp.core.media.rotated
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LightStatusBarIcons
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle

private const val SLIDE_MILLIS = 300

private val hintStyle = textStyle(16, FontWeight.Medium)

data class PhotoDraft(val image: PickedImage? = null, val edits: ImageEdits = ImageEdits(), val sending: Boolean = false)

@Composable
fun PhotoPreview(draft: PhotoDraft?, onEdit: (ImageEdits) -> Unit, onSend: () -> Unit, onCancel: () -> Unit) {
    var latest by remember { mutableStateOf(draft) }
    if (draft != null) latest = draft
    AnimatedVisibility(
        visible = draft != null,
        enter = slideInVertically(tween(SLIDE_MILLIS, easing = LinearOutSlowInEasing)) { it },
        exit = slideOutVertically(tween(SLIDE_MILLIS, easing = LinearOutSlowInEasing)) { it },
    ) {
        val shown = latest ?: return@AnimatedVisibility
        var editing by remember { mutableStateOf(false) }
        LightStatusBarIcons()
        BackHandler(enabled = draft != null) { if (!shown.sending) onCancel() }
        LaunchedEffect(shown.image) { if (shown.image == null) editing = false }
        if (editing && shown.image != null) {
            CropEditor(shown.image, shown.edits, onCancel = { editing = false }) {
                onEdit(it)
                editing = false
            }
        } else {
            Preview(shown, onCrop = { editing = true }, onSend, onCancel)
        }
    }
}

@Composable
private fun Preview(draft: PhotoDraft, onCrop: () -> Unit, onSend: () -> Unit, onCancel: () -> Unit) {
    val colors = Theme.colors
    val ready = draft.image != null && !draft.sending
    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {}) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, top = 12.dp, end = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val decoration = Modifier.size(44.dp).background(colors.overlayLight, CircleShape)
            Pressable(onCancel, decoration = decoration, enabled = !draft.sending, label = "Cancelar envio da imagem", pressedAlpha = 1f) {
                Icon(R.drawable.ic_close, 26.dp, Color.White)
            }
            Pressable(onCrop, decoration = decoration, enabled = ready, label = "Recortar imagem", pressedAlpha = 1f) {
                Icon(R.drawable.ic_crop, 24.dp, Color.White)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (draft.image == null) Spinner(Color.White, large = true) else EditedPhoto(draft.image, draft.edits)
        }
        Row(
            modifier = Modifier.navigationBarsPadding().padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label("Enviar imagem?", hintStyle, Color.White, Modifier.weight(1f))
            Pressable(
                onClick = onSend,
                decoration = Modifier.size(56.dp).background(colors.action, CircleShape),
                enabled = ready,
                label = "Enviar imagem",
                pressedAlpha = 0.85f,
                pressedScale = 0.97f,
            ) {
                if (draft.sending) Spinner(colors.actionForeground) else Icon(R.drawable.ic_send, 22.dp, colors.actionForeground)
            }
        }
    }
}

@Composable
private fun EditedPhoto(image: PickedImage, edits: ImageEdits) {
    val bitmap = remember(image) { image.preview.asImageBitmap() }
    Canvas(
        Modifier.fillMaxSize().semantics {
            contentDescription = "Imagem escolhida"
            role = Role.Image
        },
    ) {
        val turned = image.size.rotated(edits.rotation)
        val crop = edits.crop
        val shown = fitInside(Extent(turned.width * crop.width, turned.height * crop.height), Extent(size.width, size.height))
        val width = shown.width / crop.width
        val height = shown.height / crop.height
        clipRect(shown.x, shown.y, shown.right, shown.bottom) {
            drawTurned(bitmap, edits, Area(shown.x - crop.x * width, shown.y - crop.y * height, width, height))
        }
    }
}
