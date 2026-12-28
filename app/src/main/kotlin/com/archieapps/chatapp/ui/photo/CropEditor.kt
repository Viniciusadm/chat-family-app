package com.archieapps.chatapp.ui.photo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.media.Area
import com.archieapps.chatapp.core.media.CropHandle
import com.archieapps.chatapp.core.media.Extent
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.PickedImage
import com.archieapps.chatapp.core.media.centeredCrop
import com.archieapps.chatapp.core.media.fitInside
import com.archieapps.chatapp.core.media.flippedHorizontally
import com.archieapps.chatapp.core.media.moveCrop
import com.archieapps.chatapp.core.media.normalized
import com.archieapps.chatapp.core.media.resizeCrop
import com.archieapps.chatapp.core.media.rotateClockwiseOnScreen
import com.archieapps.chatapp.core.media.rotated
import com.archieapps.chatapp.core.media.rotatedClockwise
import com.archieapps.chatapp.core.media.scaledTo
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.launch
import kotlin.math.abs

private val StagePadding = 24.dp
private val MinCrop = 56.dp
private val HandleReach = 22.dp
private val CornerLength = 22.dp
private val BarThickness = 4.dp
private val EdgeLength = 24.dp
private val FrameWidth = 1.5.dp

private val maskColor = Color(0f, 0f, 0f, 0.6f)
private val gridColor = Color(1f, 1f, 1f, 0.5f)
private val titleStyle = textStyle(16, FontWeight.SemiBold)
private val chipStyle = textStyle(14)
private val chosenChipStyle = textStyle(14, FontWeight.SemiBold)

private enum class Aspect(val label: String, val ratio: Float?) {
    FREE("Livre", null),
    SQUARE("1:1", 1f),
    CLASSIC("4:3", 4f / 3f),
    WIDE("16:9", 16f / 9f),
}

private class CropState(private val image: PickedImage, initial: ImageEdits, private val square: Boolean) {
    var rotation by mutableStateOf(initial.rotation)
    var flipped by mutableStateOf(initial.flipped)
    var aspect by mutableStateOf(if (square) Aspect.SQUARE else Aspect.FREE)
    var crop by mutableStateOf(if (square) centered(initial.rotation, Aspect.SQUARE) else initial.crop)

    val edits: ImageEdits get() = ImageEdits(rotation, flipped, crop)
    val handles: List<CropHandle>
        get() = if (aspect == Aspect.FREE) CropHandle.entries else CropHandle.entries.filter { it.isCorner }

    fun rotate() {
        rotation = rotateClockwiseOnScreen(rotation, flipped)
        crop = if (aspect == Aspect.FREE) crop.rotatedClockwise() else centered(rotation, aspect)
    }

    fun flip() {
        flipped = !flipped
        crop = crop.flippedHorizontally()
    }

    fun choose(option: Aspect) {
        aspect = option
        crop = centered(rotation, option)
    }

    fun reset() {
        rotation = 0
        flipped = false
        choose(if (square) Aspect.SQUARE else Aspect.FREE)
    }

    fun box(stage: IntSize, density: Density): Area = with(density) {
        val padding = StagePadding.toPx()
        val room = Extent(maxOf(0f, stage.width - padding * 2), maxOf(0f, stage.height - padding * 2))
        fitInside(image.size.rotated(rotation), room).let { it.copy(x = it.x + padding, y = it.y + padding) }
    }

    private fun centered(rotation: Int, option: Aspect): Area {
        val shown = image.size.rotated(rotation)
        return centeredCrop(shown, option.ratio).normalized(shown)
    }
}

@Composable
fun CropEditor(
    image: PickedImage,
    initial: ImageEdits,
    square: Boolean = false,
    onCancel: () -> Unit,
    onDone: (ImageEdits) -> Unit,
) {
    val state = remember(image) { CropState(image, initial, square) }
    BackHandler(onBack = onCancel)
    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {}) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaTextButton("Cancelar", "Cancelar edição", onClick = onCancel)
            CompactFontScale { Label("Recortar", titleStyle, Color.White, Modifier.semantics { heading() }) }
            MediaTextButton("Concluir", "Concluir edição", strong = true) { onDone(state.edits) }
        }
        Stage(image, state, Modifier.weight(1f).fillMaxWidth())
        Column(
            modifier = Modifier.navigationBarsPadding().padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!square) {
                Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    Aspect.entries.forEach { option -> AspectChip(option, option == state.aspect) { state.choose(option) } }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                MediaIconButton(R.drawable.ic_refresh_outline, "Girar 90 graus", 48.dp, state::rotate)
                MediaIconButton(R.drawable.ic_swap_horizontal_outline, "Espelhar", 48.dp, state::flip)
                MediaTextButton("Redefinir", "Redefinir edição", onClick = state::reset)
            }
        }
    }
}

@Composable
private fun AspectChip(option: Aspect, chosen: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val surface = if (pressed) OverMediaPressed else if (chosen) Color.White else OverMediaSurface
    Box(
        modifier = Modifier
            .background(surface, CircleShape)
            .clickable(interactions, indication = null, onClick = onClick)
            .semantics {
                contentDescription = "Proporção ${option.label}"
                role = Role.RadioButton
                selected = chosen
            }
            .heightIn(min = 36.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompactFontScale {
            Label(option.label, if (chosen) chosenChipStyle else chipStyle, if (chosen) Color.Black else OverMediaMuted, maxLines = 1)
        }
    }
}

@Composable
private fun Stage(image: PickedImage, state: CropState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val grid = remember { Animatable(0.35f) }
    val bitmap = remember(image) { image.preview.asImageBitmap() }
    Canvas(
        modifier
            .semantics {
                contentDescription = "Imagem sendo recortada"
                role = Role.Image
            }
            .pointerInput(state) {
                detectCrop(state) { dragging ->
                    scope.launch { grid.animateTo(if (dragging) 1f else 0.35f, tween(if (dragging) 120 else 200)) }
                }
            },
    ) {
        val box = state.box(IntSize(size.width.toInt(), size.height.toInt()), this)
        val crop = state.crop.scaledTo(Extent(box.width, box.height)).let { it.copy(x = it.x + box.x, y = it.y + box.y) }
        drawTurned(bitmap, state.edits, box)
        drawMask(box, crop)
        drawFrame(crop, grid.value)
        state.handles.forEach { drawHandle(it, crop) }
    }
}

private fun DrawScope.drawMask(box: Area, crop: Area) {
    drawRect(maskColor, Offset(box.x, box.y), Size(box.width, maxOf(0f, crop.y - box.y)))
    drawRect(maskColor, Offset(box.x, crop.bottom), Size(box.width, maxOf(0f, box.bottom - crop.bottom)))
    drawRect(maskColor, Offset(box.x, crop.y), Size(maxOf(0f, crop.x - box.x), crop.height))
    drawRect(maskColor, Offset(crop.right, crop.y), Size(maxOf(0f, box.right - crop.right), crop.height))
}

private fun DrawScope.drawFrame(crop: Area, gridAlpha: Float) {
    for (part in 1..2) {
        val x = crop.x + crop.width * part / 3
        val y = crop.y + crop.height * part / 3
        drawRect(gridColor, Offset(x, crop.y), Size(1f, crop.height), alpha = gridAlpha)
        drawRect(gridColor, Offset(crop.x, y), Size(crop.width, 1f), alpha = gridAlpha)
    }
    val border = FrameWidth.toPx()
    drawRect(
        Color.White,
        Offset(crop.x + border / 2, crop.y + border / 2),
        Size(crop.width - border, crop.height - border),
        style = Stroke(border),
    )
}

private fun DrawScope.drawHandle(handle: CropHandle, crop: Area) {
    val x = crop.x + crop.width * (handle.horizontal + 1) / 2
    val y = crop.y + crop.height * (handle.vertical + 1) / 2
    val thick = BarThickness.toPx()
    if (!handle.isCorner) {
        val long = EdgeLength.toPx()
        val bar = if (handle.horizontal == 0) Size(long, thick) else Size(thick, long)
        drawRoundRect(Color.White, Offset(x - bar.width / 2, y - bar.height / 2), bar, CornerRadius(thick / 2))
        return
    }
    val long = CornerLength.toPx()
    fun start(center: Float, side: Int, length: Float) = if (side < 0) center - thick / 2 else center + thick / 2 - length
    drawRect(Color.White, Offset(start(x, handle.horizontal, long), start(y, handle.vertical, thick)), Size(long, thick))
    drawRect(Color.White, Offset(start(x, handle.horizontal, thick), start(y, handle.vertical, long)), Size(thick, long))
}

private suspend fun PointerInputScope.detectCrop(state: CropState, onDragging: (Boolean) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val box = state.box(size, this)
    val bounds = Extent(box.width, box.height)
    if (bounds.width <= 0 || bounds.height <= 0) return@awaitEachGesture
    val start = state.crop.scaledTo(bounds)
    val touch = down.position - Offset(box.x, box.y)
    val handle = state.handles.lastOrNull { it.reaches(touch, start, HandleReach.toPx()) }
    val inside = touch.x in start.x..start.right && touch.y in start.y..start.bottom
    if (handle == null && !inside) return@awaitEachGesture
    var moved = Offset.Zero
    if (handle == null) {
        awaitTouchSlopOrCancellation(down.id) { change, over ->
            change.consume()
            moved = over
        } ?: return@awaitEachGesture
    }
    onDragging(true)
    fun apply() {
        val next = if (handle == null) {
            moveCrop(start, moved.x, moved.y, bounds)
        } else {
            resizeCrop(start, handle, moved.x, moved.y, bounds, minOf(MinCrop.toPx(), bounds.width, bounds.height), state.aspect.ratio)
        }
        state.crop = next.normalized(bounds)
    }
    if (handle == null) apply()
    drag(down.id) {
        moved += it.positionChange()
        it.consume()
        apply()
    }
    onDragging(false)
}

private fun CropHandle.reaches(touch: Offset, crop: Area, reach: Float): Boolean {
    val x = crop.x + crop.width * (horizontal + 1) / 2
    val y = crop.y + crop.height * (vertical + 1) / 2
    return abs(touch.x - x) <= reach && abs(touch.y - y) <= reach
}
