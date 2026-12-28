package com.archieapps.chatapp.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.data.UserRole
import com.archieapps.chatapp.ui.components.ActionButton
import com.archieapps.chatapp.ui.components.AppHeader
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.ButtonKind
import com.archieapps.chatapp.ui.components.EnlargedPhoto
import com.archieapps.chatapp.ui.components.Icon
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LightStatusBarIcons
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Overlay
import com.archieapps.chatapp.ui.components.Photo
import com.archieapps.chatapp.ui.components.Pressable
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.components.Spinner
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.components.bottomHairline
import com.archieapps.chatapp.ui.photo.CropEditor
import com.archieapps.chatapp.ui.theme.Theme
import com.archieapps.chatapp.ui.theme.ThemeMode
import com.archieapps.chatapp.ui.theme.textStyle

private val nameStyle = textStyle(22, FontWeight.Bold, align = TextAlign.Center)
private val roleStyle = textStyle(14)
private val noticeStyle = textStyle(14, lineHeight = 20, align = TextAlign.Center)
private val sectionStyle = textStyle(14, FontWeight.Bold, letterSpacing = 0.5.sp)
private val optionStyle = textStyle(16)
private val groupShape = RoundedCornerShape(12.dp)

@Composable
fun ProfileScreen(viewModel: ProfileViewModel, mode: ThemeMode, onMode: (ThemeMode) -> Unit, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var enlarged by rememberSaveable { mutableStateOf(false) }
    val photoUrl = (state as? ProfileState.Shown)?.user?.photoUrl
    val showPhoto = enlarged && photoUrl != null
    val chosen by viewModel.chosenPhoto.collectAsStateWithLifecycle()
    Box(Modifier.behindOverlay(showPhoto || chosen != null)) {
        Screen {
            AppHeader("Perfil", onBack)
            when (val shown = state) {
                ProfileState.Loading -> Centered { LoadingDots() }
                ProfileState.Missing -> Centered {
                    Label("Este participante não faz mais parte da família.", noticeStyle, Theme.colors.mutedForeground)
                }
                is ProfileState.Shown -> Profile(viewModel, shown, mode, onMode) { enlarged = true }
            }
        }
    }
    EnlargedPhoto(photoUrl, showPhoto, closeTop = 48.dp, Modifier.padding(16.dp).fillMaxWidth().fillMaxHeight(0.82f)) { enlarged = false }
    chosen?.let {
        LightStatusBarIcons()
        CropEditor(it, ImageEdits(), square = true, onCancel = viewModel::discardPhoto, onDone = viewModel::savePhoto)
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) { content() }

@Composable
private fun Profile(
    viewModel: ProfileViewModel,
    state: ProfileState.Shown,
    mode: ThemeMode,
    onMode: (ThemeMode) -> Unit,
    onEnlarge: () -> Unit,
) {
    val colors = Theme.colors
    val user = state.user
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) viewModel.openPhoto(it) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, top = 36.dp, end = 24.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Pressable(
            onClick = onEnlarge,
            modifier = Modifier.size(132.dp),
            decoration = Modifier.clip(CircleShape),
            enabled = user.photoUrl != null,
            label = "Foto de perfil de ${user.name}",
            role = if (user.photoUrl == null) Role.Image else Role.Button,
            disabledAlpha = 1f,
        ) {
            Avatar(user.name, user.photoUrl, 132.dp)
            if (state.saving) {
                Box(Modifier.fillMaxSize().background(colors.modalBackdrop), contentAlignment = Alignment.Center) {
                    Spinner(Color.White)
                }
            }
        }
        Label(user.name, nameStyle, colors.foreground, Modifier.padding(top = 16.dp).semantics { heading() })
        Label(
            if (user.role == UserRole.ADULT) "Adulto" else "Criança",
            roleStyle,
            colors.mutedForeground,
            Modifier.padding(top = 4.dp),
        )
        if (!state.own) return@Column
        if (state.online) {
            Column(Modifier.padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton(
                    text = if (user.photoUrl == null) "Adicionar foto" else "Trocar foto",
                    onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                    enabled = !state.saving,
                    icon = R.drawable.ic_image_outline,
                )
                if (user.photoUrl != null) {
                    ActionButton(
                        text = "Remover foto",
                        onClick = viewModel::removePhoto,
                        kind = ButtonKind.DANGER,
                        enabled = !state.saving,
                        icon = R.drawable.ic_trash_outline,
                    )
                }
            }
        }
        ThemePicker(mode, onMode)
        ActionButton(
            text = "Sair",
            onClick = viewModel::logout,
            modifier = Modifier.padding(top = 24.dp),
            kind = ButtonKind.DANGER,
            busy = state.leaving,
            label = "Sair da conta",
            icon = R.drawable.ic_log_out_outline,
        )
    }
}

@Composable
private fun ThemePicker(mode: ThemeMode, onMode: (ThemeMode) -> Unit) {
    val colors = Theme.colors
    Column(Modifier.padding(top = 32.dp).fillMaxWidth()) {
        Label("APARÊNCIA", sectionStyle, colors.mutedForeground, Modifier.padding(bottom = 8.dp).semantics { heading() })
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.card, groupShape)
                .border(1.dp, colors.border, groupShape)
                .padding(1.dp)
                .selectableGroup(),
        ) {
            for (option in ThemeMode.entries) {
                val last = option == ThemeMode.entries.last()
                Pressable(
                    onClick = { onMode(option) },
                    modifier = Modifier.fillMaxWidth(),
                    decoration = (if (last) Modifier else Modifier.bottomHairline(colors.border)).semantics { selected = option == mode },
                    role = Role.RadioButton,
                    pressedAlpha = 0.6f,
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(option.label, optionStyle, colors.foreground, Modifier.weight(1f))
                        if (option == mode) Icon(R.drawable.ic_checkmark, 22.dp, colors.primary)
                    }
                }
            }
        }
    }
}
