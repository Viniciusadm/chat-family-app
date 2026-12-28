package com.archieapps.chatapp.ui.photo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.time.formatViewerTimestamp
import com.archieapps.chatapp.core.time.toLocalTime
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LightStatusBarIcons
import com.archieapps.chatapp.ui.components.LocalPhoto
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.photoClip
import com.archieapps.chatapp.ui.components.shareFile
import com.archieapps.chatapp.ui.home.ChatRowState
import com.archieapps.chatapp.ui.theme.CompactFontScale
import com.archieapps.chatapp.ui.theme.inWholePixels
import com.archieapps.chatapp.ui.theme.textStyle
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.launch

private const val CHROME_MILLIS = 160
private const val VIEWER_SIDE = 2_048

private val nameStyle = textStyle(16, FontWeight.SemiBold)
private val dateStyle = textStyle(12)
private val replyStyle = textStyle(16)
private val menuStyle = textStyle(16)
private val sendColor = Color(0xFF1F7D50)
private val dangerColor = Color(0xFFFF6B6B)
private val replyShape = RoundedCornerShape(28.dp)
private val menuShape = RoundedCornerShape(12.dp)

@Immutable
data class ViewerPhoto(
    val messageId: String,
    val path: String?,
    val ratio: Float,
    val senderName: String,
    val mine: Boolean,
    val createdAt: Long,
)

interface ViewerActions {
    fun canDelete(photo: ViewerPhoto): Boolean
    fun load(messageId: String)
    suspend fun file(messageId: String): File?
    suspend fun save(file: File): Boolean
    fun reply(messageId: String, text: String)
    fun forward(messageId: String, chatId: String)
    fun delete(messageId: String)
    fun notify(text: String)
}

@Composable
fun PhotoViewer(
    openedId: String?,
    photos: List<ViewerPhoto>?,
    readOnly: Boolean,
    canReply: Boolean,
    chats: List<ChatRowState>?,
    actions: ViewerActions,
    onShowInChat: (messageId: String) -> Unit,
    onClose: () -> Unit,
) {
    var latest by remember { mutableStateOf(openedId) }
    if (openedId != null) latest = openedId
    Overlay(openedId != null, onBack = onClose, background = Color.Black, onBackdrop = null) {
        val first = latest ?: return@Overlay
        var currentId by rememberSaveable(first) { mutableStateOf(first) }
        var lastIndex by remember(first) { mutableStateOf<Int?>(null) }
        var forwarding by rememberSaveable { mutableStateOf(false) }
        if (!forwarding) LightStatusBarIcons()
        if (photos == null) return@Overlay
        val found = photos.indexOfFirst { it.messageId == currentId }
        LaunchedEffect(photos.isEmpty()) { if (photos.isEmpty()) onClose() }
        if (photos.isEmpty()) return@Overlay
        val index = if (found >= 0) found else lastIndex?.coerceAtMost(photos.lastIndex) ?: return@Overlay
        LaunchedEffect(index, photos[index].messageId) {
            lastIndex = index
            currentId = photos[index].messageId
        }
        val photo = photos[index]
        Gallery(photos, index, readOnly, canReply, actions, onIndex = { currentId = photos[it].messageId }, onForward = { forwarding = true }, {
            onShowInChat(photo.messageId)
            onClose()
        }, onClose)
        if (forwarding) {
            ForwardPicker(chats, onSelect = {
                forwarding = false
                actions.forward(photo.messageId, it)
            }, onClose = { forwarding = false })
        }
    }
}

@Composable
private fun BoxScope.Gallery(
    photos: List<ViewerPhoto>,
    index: Int,
    readOnly: Boolean,
    canReply: Boolean,
    actions: ViewerActions,
    onIndex: (Int) -> Unit,
    onForward: () -> Unit,
    onShowInChat: () -> Unit,
    onClose: () -> Unit,
) {
    val photo = photos[index]
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val scope = rememberCoroutineScope()
    var chrome by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    fun withFile(block: suspend (File) -> Unit) {
        scope.launch {
            val file = actions.file(photo.messageId)
            if (file == null) actions.notify("Imagem indisponível no momento") else block(file)
        }
    }
    val save = {
        withFile { actions.notify(if (actions.save(it)) "Imagem salva na galeria" else "Não foi possível salvar") }
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) save() else actions.notify("Não foi possível salvar")
    }
    PhotoPager(photos, index, onIndex, onTap = {
        if (ime.getBottom(density) > 0) focusManager.clearFocus() else chrome = !chrome
    }) { shown ->
        if (shown.path == null) {
            LaunchedEffect(shown.messageId) { actions.load(shown.messageId) }
            Spinner(Color.White, large = true)
        } else {
            LocalPhoto(
                path = shown.path,
                modifier = Modifier.fillMaxSize().semantics {
                    contentDescription = "Imagem em tela cheia"
                    role = Role.Image
                },
                crossfadeMillis = 120,
                contentScale = ContentScale.Fit,
                maxSide = VIEWER_SIDE,
            )
        }
    }
    val enter = fadeIn(tween(CHROME_MILLIS))
    val exit = fadeOut(tween(CHROME_MILLIS))
    AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter), enter, exit) {
        ViewerHeader(
            photo = photo,
            onBack = onClose,
            onSave = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                ) {
                    permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    save()
                }
            },
            onForward = {
                focusManager.clearFocus()
                onForward()
            },
            onMenu = {
                focusManager.clearFocus()
                menuOpen = true
            },
        )
    }
    if (!readOnly) {
        AnimatedVisibility(chrome, Modifier.align(Alignment.BottomCenter), enter, exit) {
            ReplyBar(canReply) {
                focusManager.clearFocus()
                actions.reply(photo.messageId, it)
            }
        }
    }
    if (menuOpen) {
        ViewerMenu(
            canDelete = !readOnly && actions.canDelete(photo),
            onClose = { menuOpen = false },
            onShowInChat = onShowInChat,
            onShare = { withFile { if (!shareFile(context, it, "image/jpeg")) actions.notify("Compartilhamento indisponível") } },
            onCopy = {
                withFile {
                    val copied = try {
                        clipboard.setClipEntry(photoClip(context, it).toClipEntry())
                        true
                    } catch (_: RuntimeException) {
                        false
                    }
                    if (!copied) {
                        actions.notify("Não foi possível copiar")
                    } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        actions.notify("Imagem copiada")
                    }
                }
            },
            onDelete = { actions.delete(photo.messageId) },
        )
    }
}

@Composable
private fun ViewerHeader(photo: ViewerPhoto, onBack: () -> Unit, onSave: () -> Unit, onForward: () -> Unit, onMenu: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(OverMediaBar)
            .pointerInput(Unit) {}
            .statusBarsPadding()
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaIconButton(R.drawable.ic_arrow_back, "Voltar", onClick = onBack)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            CompactFontScale {
                Label(photo.senderName, nameStyle, Color.White, maxLines = 1)
                val date = remember(photo.createdAt) { formatViewerTimestamp(photo.createdAt.toLocalTime(), LocalDate.now()) }
                Label(date, dateStyle, OverMediaMuted, maxLines = 1)
            }
        }
        MediaIconButton(R.drawable.ic_download_outline, "Salvar na galeria", onClick = onSave)
        MediaIconButton(R.drawable.ic_arrow_redo_outline, "Encaminhar", onClick = onForward)
        MediaIconButton(R.drawable.ic_ellipsis_vertical, "Mais opções", onClick = onMenu)
    }
}

@Composable
private fun ReplyBar(canReply: Boolean, onSend: (String) -> Unit) {
    val draft = rememberTextFieldState()
    val hasText by remember { derivedStateOf { draft.text.isNotBlank() } }
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(OverMediaSurface, replyShape)
                .pointerInput(Unit) {}
                .heightIn(min = 56.dp)
                .padding(start = 20.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!canReply) {
                Label("Respostas pausadas", replyStyle, OverMediaMuted, Modifier.weight(1f), maxLines = 1)
                return@Row
            }
            val style = replyStyle.inWholePixels()
            BasicTextField(
                state = draft,
                modifier = Modifier.weight(1f).semantics { contentDescription = "Responder à imagem" },
                textStyle = remember(style) { style.copy(color = Color.White) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                cursorBrush = remember { SolidColor(Color.White) },
                decorator = { input ->
                    Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.text.isEmpty()) Label("Responder", replyStyle, OverMediaMuted, maxLines = 1)
                        Box(Modifier.heightIn(max = 104.dp), propagateMinConstraints = true) { input() }
                    }
                },
            )
            if (hasText) {
                Pressable(
                    onClick = {
                        val text = draft.text.toString().trim()
                        draft.clearText()
                        onSend(text)
                    },
                    decoration = Modifier.size(44.dp).background(sendColor, CircleShape),
                    label = "Enviar resposta",
                    pressedAlpha = 0.85f,
                ) {
                    Icon(R.drawable.ic_send, 20.dp, Color.White)
                }
            }
        }
    }
}

@Composable
private fun ViewerMenu(
    canDelete: Boolean,
    onClose: () -> Unit,
    onShowInChat: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onClose)
            .semantics { contentDescription = "Fechar menu" },
    ) {
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 8.dp)
                .shadow(8.dp, menuShape)
                .background(OverMediaSurface, menuShape)
                .width(IntrinsicSize.Max)
                .widthIn(min = 220.dp)
                .padding(vertical = 4.dp),
        ) {
            fun choose(action: () -> Unit) = {
                onClose()
                action()
            }
            ViewerMenuRow("Mostrar na conversa", R.drawable.ic_chatbubble_ellipses_outline, onClick = choose(onShowInChat))
            ViewerMenuRow("Compartilhar", R.drawable.ic_share_social_outline, onClick = choose(onShare))
            ViewerMenuRow("Copiar imagem", R.drawable.ic_copy_outline, onClick = choose(onCopy))
            if (canDelete) ViewerMenuRow("Apagar", R.drawable.ic_trash_outline, dangerColor, choose(onDelete))
        }
    }
}

@Composable
private fun ViewerMenuRow(text: String, @DrawableRes icon: Int, color: Color = Color.White, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (pressed) OverMediaPressed else Color.Transparent)
            .clickable(interactions, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 20.dp, color)
        CompactFontScale { Label(text, menuStyle, color, maxLines = 1) }
    }
}
