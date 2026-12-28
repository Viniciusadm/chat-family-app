package com.archieapps.chatapp.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.ui.theme.Accelerate
import com.archieapps.chatapp.ui.theme.CardShape
import com.archieapps.chatapp.ui.theme.MODAL_FADE_MILLIS
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TOAST_MILLIS = 2_000L
private const val TOAST_FADE_MILLIS = 180

private val titleStyle = textStyle(22, FontWeight.Bold, lineHeight = 28)
private val messageStyle = textStyle(16, lineHeight = 22)
private val toastStyle = textStyle(14, FontWeight.Medium, align = TextAlign.Center)
private val mediaToastColor = Color(40, 40, 40, 235)

enum class AlertButtonKind { DEFAULT, CANCEL, DESTRUCTIVE }

class AlertButton(val text: String, val kind: AlertButtonKind = AlertButtonKind.DEFAULT, val onClick: () -> Unit = {})

class AlertRequest(val title: String, val message: String?, val buttons: List<AlertButton>)

class ToastRequest(val text: String, val overMedia: Boolean)

class Messenger {
    private val queue = MutableStateFlow<List<AlertRequest>>(emptyList())
    private val shownToast = MutableStateFlow<ToastRequest?>(null)

    val alerts: StateFlow<List<AlertRequest>> = queue.asStateFlow()
    val toast: StateFlow<ToastRequest?> = shownToast.asStateFlow()

    fun alert(title: String, message: String? = null, buttons: List<AlertButton> = listOf(AlertButton("OK"))) =
        queue.update { it + AlertRequest(title, message, buttons) }

    fun confirm(title: String, message: String, action: String, onConfirm: () -> Unit) = alert(
        title,
        message,
        listOf(AlertButton("Cancelar", AlertButtonKind.CANCEL), AlertButton(action, AlertButtonKind.DESTRUCTIVE, onConfirm)),
    )

    fun dismiss(request: AlertRequest, button: AlertButton? = null) {
        if (request !in queue.value) return
        queue.update { it - request }
        button?.onClick?.invoke()
    }

    fun toast(text: String, overMedia: Boolean = false) {
        shownToast.value = ToastRequest(text, overMedia)
    }

    fun toastEnded(request: ToastRequest) {
        shownToast.compareAndSet(request, null)
    }
}

fun Modifier.behindOverlay(covered: Boolean): Modifier = if (covered) clearAndSetSemantics {} else this

@Composable
fun Overlay(
    visible: Boolean,
    onBack: () -> Unit,
    background: Color = Theme.colors.modalBackdrop,
    backdropLabel: String? = null,
    onBackdrop: (() -> Unit)? = onBack,
    content: @Composable BoxScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(MODAL_FADE_MILLIS, easing = Accelerate)),
        exit = fadeOut(tween(MODAL_FADE_MILLIS, easing = Accelerate)),
    ) {
        BackHandler(enabled = visible, onBack = onBack)
        Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxSize().then(
                    if (onBackdrop == null) {
                        Modifier.pointerInput(Unit) {}
                    } else {
                        Modifier
                            .clickable(interactionSource = null, indication = null, enabled = visible, onClick = onBackdrop)
                            .semantics { if (backdropLabel != null) contentDescription = backdropLabel }
                    },
                ),
            )
            content()
        }
    }
}

@Composable
fun DialogCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = Theme.colors
    Column(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .shadow(12.dp, CardShape)
            .background(colors.card, CardShape)
            .pointerInput(Unit) {}
            .semantics { paneTitle = title }
            .padding(24.dp),
    ) {
        Label(title, titleStyle, colors.foreground, Modifier.padding(bottom = 8.dp).semantics { heading() })
        content()
    }
}

@Composable
fun AlertHost(messenger: Messenger) {
    val queue by messenger.alerts.collectAsStateWithLifecycle()
    val request = queue.firstOrNull()
    var latest by remember { mutableStateOf(request) }
    if (request != null) latest = request
    val shown = latest ?: return
    val cancel = shown.buttons.firstOrNull { it.kind == AlertButtonKind.CANCEL }
    Overlay(
        visible = request != null,
        onBack = { messenger.dismiss(shown, cancel ?: shown.buttons.singleOrNull()) },
        backdropLabel = "Fechar alerta",
        onBackdrop = if (cancel == null) null else ({ messenger.dismiss(shown, cancel) }),
    ) {
        AlertCard(shown) { messenger.dismiss(shown, it) }
    }
}

@Composable
private fun AlertCard(request: AlertRequest, onClick: (AlertButton) -> Unit) {
    val colors = Theme.colors
    val scale = remember(request) { Animatable(0.92f) }
    val opacity = remember(request) { Animatable(0f) }
    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } / 2
    LaunchedEffect(request) {
        launch { scale.animateTo(1f, spring(dampingRatio = 0.624f, stiffness = 325f)) }
        launch { opacity.animateTo(1f, tween(140)) }
    }
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = opacity.value
            }
            .shadow(12.dp, CardShape)
            .background(colors.card, CardShape)
            .pointerInput(Unit) {}
            .semantics { paneTitle = request.title }
            .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 20.dp),
    ) {
        Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
            Label(request.title, titleStyle, colors.foreground, Modifier.semantics { heading() })
            if (request.message != null) Label(request.message, messageStyle, colors.mutedForeground, Modifier.padding(top = 8.dp))
        }
        val buttons = request.buttons.sortedBy { it.kind != AlertButtonKind.CANCEL }
        if (buttons.size == 2) {
            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                buttons.forEach { AlertAction(it, Modifier.weight(1f)) { onClick(it) } }
            }
        } else {
            Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                buttons.forEach { AlertAction(it, Modifier.fillMaxWidth()) { onClick(it) } }
            }
        }
    }
}

@Composable
private fun AlertAction(button: AlertButton, modifier: Modifier, onClick: () -> Unit) = ActionButton(
    text = button.text,
    onClick = onClick,
    modifier = modifier,
    kind = when (button.kind) {
        AlertButtonKind.DEFAULT -> ButtonKind.PRIMARY
        AlertButtonKind.CANCEL -> ButtonKind.TONAL
        AlertButtonKind.DESTRUCTIVE -> ButtonKind.DANGER_FILLED
    },
)

@Composable
fun BoxScope.ToastHost(messenger: Messenger) {
    val request = messenger.toast.collectAsStateWithLifecycle().value ?: return
    val colors = Theme.colors
    val opacity = remember { Animatable(0f) }
    LaunchedEffect(request) {
        opacity.animateTo(1f, tween(TOAST_FADE_MILLIS))
        delay(TOAST_MILLIS - TOAST_FADE_MILLIS)
        opacity.animateTo(0f, tween(TOAST_FADE_MILLIS))
        messenger.toastEnded(request)
    }
    Label(
        text = request.text,
        style = toastStyle,
        color = if (request.overMedia) Color.White else colors.background,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(start = 16.dp, end = 16.dp, bottom = 96.dp)
            .graphicsLayer {
                alpha = opacity.value
                translationY = (1 - opacity.value) * 16.dp.toPx()
            }
            .shadow(4.dp, CircleShape)
            .background(if (request.overMedia) mediaToastColor else colors.foreground, CircleShape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 20.dp, vertical = 12.dp),
    )
}
