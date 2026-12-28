package com.archieapps.chatapp.ui.conversation

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.components.AppHeader
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.HeaderAction
import com.archieapps.chatapp.ui.components.HeaderIcon
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.MenuItem
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.components.OverflowMenu
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.components.bottomHairline
import com.archieapps.chatapp.ui.components.newCameraFile
import com.archieapps.chatapp.ui.components.sharedUri
import com.archieapps.chatapp.ui.components.vibrateLightly
import com.archieapps.chatapp.ui.info.InfoStart
import com.archieapps.chatapp.ui.mute.MuteChildSheet
import com.archieapps.chatapp.ui.mute.MuteControl
import com.archieapps.chatapp.ui.photo.PhotoPreview
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.textStyle
import kotlinx.coroutines.launch
import java.io.File

private val noticeStyle = textStyle(12)
private val noticeActionStyle = textStyle(12, FontWeight.SemiBold)

private data class MenuTarget(val messageId: String, val bounds: Rect)

@Composable
fun ConversationScreen(
    viewModel: ConversationViewModel,
    mute: MuteControl,
    messenger: Messenger,
    requestedMessage: String?,
    onRequestHandled: () -> Unit,
    onInfo: (InfoStart) -> Unit,
    onProfile: (memberId: String) -> Unit,
    onBack: () -> Unit,
) {
    val header by viewModel.header.collectAsStateWithLifecycle()
    val timeline by viewModel.timeline.collectAsStateWithLifecycle()
    val jump by viewModel.jump.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var openedPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var menuTarget by remember { mutableStateOf<MenuTarget?>(null) }
    var reactionsOf by remember { mutableStateOf<String?>(null) }
    var optionsOpen by remember { mutableStateOf(false) }
    var attaching by remember { mutableStateOf(false) }
    var muting by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, viewModel) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.markRead() }
    }
    val leave by rememberUpdatedState(onBack)
    LaunchedEffect(viewModel) {
        viewModel.awaitRemoval()
        leave()
    }
    LaunchedEffect(requestedMessage) {
        if (requestedMessage == null) return@LaunchedEffect
        viewModel.open(requestedMessage)
        onRequestHandled()
    }
    val draft by viewModel.photoDraft.collectAsStateWithLifecycle()
    val gallery = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) viewModel.openPhoto(it) }
    val camera = rememberLauncherForActivityResult(TakePicture()) { taken ->
        val file = cameraPath?.let(::File) ?: return@rememberLauncherForActivityResult
        cameraPath = null
        if (taken) viewModel.openPhoto(Uri.fromFile(file), onRead = file::delete) else file.delete()
    }
    val microphone = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) {
            messenger.toast("Segure o botão para gravar")
        } else {
            messenger.alert("Permissão necessária", "Permita acesso ao microfone para gravar mensagens de voz.")
        }
    }
    val write: () -> Unit = {
        focus.requestFocus()
        keyboard?.show()
    }
    val actions = remember(viewModel) {
        object : BubbleActions {
            override fun menu(row: ConversationRow.Bubble, bounds: Rect) {
                vibrateLightly(context)
                menuTarget = MenuTarget(row.messageId, bounds)
            }

            override fun reply(row: ConversationRow.Bubble) {
                viewModel.startReply(row)
                write()
            }

            override fun copy(row: ConversationRow.Bubble) {
                val text = (row.content as? BubbleContent.Text)?.text ?: return
                scope.launch {
                    clipboard.setClipEntry(ClipData.newPlainText(null, text).toClipEntry())
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) messenger.toast("Mensagem copiada")
                }
            }

            override fun edit(row: ConversationRow.Bubble) {
                viewModel.startEdit(row.messageId)
                write()
            }

            override fun delete(row: ConversationRow.Bubble) = viewModel.delete(row.messageId)
            override fun retry(row: ConversationRow.Bubble) = viewModel.retry(row.messageId)
            override fun quote(messageId: String) = viewModel.jumpTo(messageId)
            override fun sender(memberId: String) = onProfile(memberId)
            override val voices = viewModel.voices

            override fun photo(row: ConversationRow.Bubble) {
                focusManager.clearFocus()
                openedPhoto = row.messageId
            }

            override fun download(messageId: String) = viewModel.download(messageId)

            override fun reactions(row: ConversationRow.Bubble) {
                focusManager.clearFocus()
                reactionsOf = row.messageId
            }
        }
    }
    val menuRow = remember(timeline, menuTarget) { timeline.bubble(menuTarget?.messageId)?.takeIf { it.canReact } }
    val reactionsRow = remember(timeline, reactionsOf) { timeline.bubble(reactionsOf)?.takeIf { it.chips.isNotEmpty() } }
    if (menuRow == null && menuTarget != null) menuTarget = null
    if (reactionsRow == null && reactionsOf != null) reactionsOf = null
    val covered = menuRow != null || reactionsRow != null || optionsOpen || attaching || muting || openedPhoto != null || draft != null
    Box(Modifier.fillMaxSize().background(Theme.colors.chatBg)) {
        Column(Modifier.fillMaxSize().behindOverlay(covered)) {
            ConversationTop(header, onBack, onInfo = { onInfo(InfoStart.MEMBERS) }, onOptions = { optionsOpen = true }, onMute = {
                focusManager.clearFocus()
                muting = true
            })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val loaded = timeline
                if (loaded == null) {
                    Loading()
                } else {
                    ConversationList(loaded, listState, jump, actions, viewModel::jumped, viewModel::loadOlder)
                }
            }
            val shown = header
            when {
                shown?.closed == true -> ReadOnlyBanner(
                    R.drawable.ic_lock_closed_outline,
                    "Este usuário foi excluído. As mensagens são apenas leitura.",
                )
                shown?.sendBlock != null -> ReadOnlyBanner(R.drawable.ic_volume_mute_outline, shown.sendBlock)
                else -> {
                    val reply by viewModel.reply.collectAsStateWithLifecycle()
                    val editing by viewModel.editing.collectAsStateWithLifecycle()
                    Composer(
                        draft = viewModel.draft,
                        reply = reply,
                        editing = editing,
                        focus = focus,
                        onSubmit = {
                            vibrateLightly(context)
                            viewModel.submit()
                        },
                        onAttach = {
                            focusManager.clearFocus()
                            attaching = true
                        },
                        capture = viewModel.capture,
                        onRecord = {
                            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                viewModel.record()
                            } else {
                                microphone.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onCancelReply = viewModel::cancelReply,
                        onCancelEdit = viewModel::cancelEdit,
                    )
                }
            }
        }
        val target = menuTarget
        if (menuRow != null && target != null) {
            MessageMenu(
                row = menuRow,
                bounds = target.bounds,
                actions = actions,
                onEmoji = {
                    viewModel.react(menuRow, it)
                    menuTarget = null
                },
                onClose = { menuTarget = null },
            )
        }
        ReactionsDialog(reactionsRow, viewModel.memberId, viewModel::nameOf, viewModel::removeReaction) { reactionsOf = null }
        AttachmentSheet(
            visible = attaching,
            onCamera = {
                val file = newCameraFile(context)
                cameraPath = file.path
                try {
                    camera.launch(sharedUri(context, file))
                } catch (_: ActivityNotFoundException) {
                    cameraPath = null
                    file.delete()
                    messenger.alert("Câmera indisponível", "Nenhum aplicativo de câmera foi encontrado neste aparelho.")
                }
            },
            onGallery = { gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            onClose = { attaching = false },
        )
        header?.child?.let { child ->
            MuteChildSheet(muting, child.id, child.name, viewModel.memberId, mute, onClose = { muting = false })
        }
        OverflowMenu(
            visible = optionsOpen,
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
            items = options(header, onInfo, onMute = { muting = true }, viewModel::export, viewModel::clear),
            onClose = { optionsOpen = false },
        )
        DeskViewer(
            desk = viewModel.photos,
            openedId = openedPhoto,
            readOnly = header?.closed == true,
            canReply = header?.sendBlock == null,
            onShowInChat = viewModel::jumpTo,
            onClose = { openedPhoto = null },
        )
        PhotoPreview(draft, viewModel::editPhoto, viewModel::sendPhoto, viewModel::discardPhoto)
    }
}

private fun Timeline?.bubble(messageId: String?): ConversationRow.Bubble? =
    if (messageId == null) null else this?.rows?.firstOrNull { it.key == messageId } as? ConversationRow.Bubble

private fun options(
    header: ConversationHeader?,
    onInfo: (InfoStart) -> Unit,
    onMute: () -> Unit,
    onExport: () -> Unit,
    onClear: () -> Unit,
): List<MenuItem> = buildList {
    val isGroup = header?.isGroup == true
    add(
        MenuItem(
            if (isGroup) "Dados do grupo" else "Dados do contato",
            if (isGroup) R.drawable.ic_people_outline else R.drawable.ic_person_circle_outline,
            onClick = { onInfo(InfoStart.MEMBERS) },
        ),
    )
    add(MenuItem("Pesquisar", R.drawable.ic_search_outline) { onInfo(InfoStart.SEARCH) })
    add(MenuItem("Mídias", R.drawable.ic_images_outline) { onInfo(InfoStart.MEDIA) })
    if (header?.child != null) {
        val muted = header.childMute != null
        add(
            MenuItem(
                if (muted) "Gerenciar silêncio" else "Silenciar criança",
                if (muted) R.drawable.ic_volume_mute else R.drawable.ic_volume_mute_outline,
                onClick = onMute,
            ),
        )
    }
    add(MenuItem("Exportar conversa", R.drawable.ic_share_outline, onClick = onExport))
    add(MenuItem("Limpar conversa", R.drawable.ic_remove_circle_outline, destructive = true, onClick = onClear))
}

@Composable
private fun ConversationTop(
    header: ConversationHeader?,
    onBack: () -> Unit,
    onInfo: () -> Unit,
    onOptions: () -> Unit,
    onMute: () -> Unit,
) {
    AppHeader(
        title = header?.title.orEmpty(),
        onBack = onBack,
        actions = listOf(HeaderAction("Mais opções", onOptions) { HeaderIcon(R.drawable.ic_ellipsis_vertical) }),
        titleLabel = header?.infoLabel ?: "Dados da conversa",
        onTitle = onInfo,
        leading = {
            Avatar(header?.avatarName.orEmpty(), header?.photoUrl, 32.dp, header?.icon ?: R.drawable.ic_chatbubble_outline)
        },
    )
    val notice = header?.childMute ?: return
    val colors = Theme.colors
    Pressable(
        onClick = onMute,
        modifier = Modifier.fillMaxWidth(),
        decoration = Modifier.background(colors.muted).bottomHairline(colors.border),
        pressedAlpha = 1f,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(R.drawable.ic_volume_mute, 16.dp, colors.destructive)
            Label(notice, noticeStyle, colors.foreground, Modifier.weight(1f))
            Label("Gerenciar", noticeActionStyle, colors.primary)
        }
    }
}

@Composable
private fun Loading() {
    Box(
        modifier = Modifier.fillMaxSize().semantics {
            contentDescription = "Carregando mensagens"
            liveRegion = LiveRegionMode.Polite
        },
        contentAlignment = Alignment.Center,
    ) {
        Spinner(Theme.colors.primary, large = true)
    }
}
