package com.archieapps.chatapp.ui.management

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.core.media.ImageEdits
import com.archieapps.chatapp.core.media.ImageProcessor
import com.archieapps.chatapp.core.media.PickedImage
import com.archieapps.chatapp.core.network.OfflineException
import com.archieapps.chatapp.data.admin.Administration
import com.archieapps.chatapp.ui.components.Avatar
import com.archieapps.chatapp.ui.components.Field
import com.archieapps.chatapp.ui.components.FieldKind
import com.archieapps.chatapp.ui.components.Label
import com.archieapps.chatapp.ui.components.LightStatusBarIcons
import com.archieapps.chatapp.ui.components.Messenger
import com.archieapps.chatapp.ui.photo.CropEditor
import com.archieapps.chatapp.ui.theme.Theme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

private const val MIN_PARTICIPANTS = 3
private const val GROUP_PHOTO_SIDE = 512
private const val GROUP_PHOTO_QUALITY = 85

fun failureText(error: IOException, fallback: String): String =
    if (error is OfflineException) error.message ?: fallback else fallback

@Immutable
data class Person(val id: String, val name: String)

@Immutable
data class GroupTarget(val chatId: String, val name: String, val photoUrl: String?, val participants: List<String>)

@Stable
class GroupForm(val target: GroupTarget?) {
    val name = TextFieldState(target?.name.orEmpty())
    var selected by mutableStateOf(target?.participants.orEmpty())
    var saving by mutableStateOf(false)
    var savingPhoto by mutableStateOf(false)
    val busy: Boolean get() = saving || savingPhoto

    fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
    }
}

@Stable
class GroupRemoval(val chatId: String) {
    var busy by mutableStateOf(false)
}

@Stable
class GroupEditor(
    private val administration: Administration,
    private val processor: ImageProcessor,
    private val messenger: Messenger,
    private val screen: CoroutineScope,
    private val scope: CoroutineScope,
) {
    var form by mutableStateOf<GroupForm?>(null)
        private set
    var removal by mutableStateOf<GroupRemoval?>(null)
        private set
    var chosenPhoto by mutableStateOf<PickedImage?>(null)
        private set

    fun open(target: GroupTarget?) {
        form = GroupForm(target)
    }

    fun close() {
        if (form?.busy != true) form = null
    }

    fun submit(form: GroupForm) {
        val name = form.name.text.toString().trim()
        if (name.isEmpty() || form.busy) return
        form.saving = true
        scope.launch {
            try {
                if (form.target == null) {
                    administration.createGroup(name, form.selected)
                } else {
                    administration.updateGroup(form.target.chatId, name, form.selected)
                }
                if (this@GroupEditor.form === form) this@GroupEditor.form = null
            } catch (error: IOException) {
                val verb = if (form.target == null) "criar" else "salvar"
                messenger.alert("Erro ao $verb conversa", failureText(error, "Não foi possível $verb a conversa."))
            } finally {
                form.saving = false
            }
        }
    }

    fun openPhoto(source: Uri) {
        if (form?.busy != false) return
        screen.launch {
            try {
                chosenPhoto = processor.open(source)
            } catch (_: IOException) {
                messenger.alert("Não foi possível abrir a imagem", "Tente escolher a imagem novamente.")
            }
        }
    }

    fun discardPhoto() {
        chosenPhoto?.let(processor::discard)
        chosenPhoto = null
    }

    fun savePhoto(edits: ImageEdits) {
        val image = chosenPhoto ?: return
        chosenPhoto = null
        changePhoto("Erro ao enviar foto.") { chatId ->
            val file = File(image.file.path + ".jpg")
            try {
                processor.render(image, edits, file, maxSide = GROUP_PHOTO_SIDE, quality = GROUP_PHOTO_QUALITY)
                administration.savePhoto(chatId, file)
            } finally {
                file.delete()
                processor.discard(image)
            }
        }
    }

    fun removePhoto() = changePhoto("Erro ao remover foto.", administration::removePhoto)

    fun askRemoval(chatId: String) {
        removal = GroupRemoval(chatId)
    }

    fun closeRemoval() {
        if (removal?.busy != true) removal = null
    }

    fun remove(target: GroupRemoval) {
        if (target.busy) return
        target.busy = true
        scope.launch {
            try {
                administration.deleteGroup(target.chatId)
                if (removal === target) removal = null
            } catch (error: IOException) {
                messenger.alert("Erro ao apagar conversa", failureText(error, "Não foi possível apagar a conversa."))
            } finally {
                target.busy = false
            }
        }
    }

    private fun changePhoto(failure: String, change: suspend (chatId: String) -> Unit) {
        val form = form ?: return
        val chatId = form.target?.chatId ?: return
        if (form.busy) return
        form.savingPhoto = true
        scope.launch {
            try {
                change(chatId)
            } catch (error: IOException) {
                messenger.alert("Erro na foto", failureText(error, failure))
            } finally {
                form.savingPhoto = false
            }
        }
    }
}

@Composable
fun GroupDialogs(editor: GroupEditor, people: List<Person>, photoOf: (chatId: String) -> String?) {
    FormDialog(
        form = editor.form,
        title = { if (it.target == null) "Criar conversa" else "Editar conversa" },
        busy = { it.busy },
        onClose = editor::close,
        action = { form ->
            val creating = form.target == null
            FormAction(
                text = when {
                    form.saving -> if (creating) "Criando..." else "Salvando..."
                    else -> if (creating) "Criar" else "Salvar"
                },
                enabled = !form.busy && form.name.text.isNotBlank() && people.count { it.id in form.selected } >= MIN_PARTICIPANTS,
                spinning = creating && form.saving,
                onClick = { editor.submit(form) },
            )
        },
    ) { form ->
        val colors = Theme.colors
        if (form.target != null) GroupPhoto(editor, form, form.target.name, photoOf(form.target.chatId))
        Field(
            state = form.name,
            placeholder = "Nome do grupo",
            kind = FieldKind.NAME,
            modifier = Modifier.padding(bottom = 12.dp),
            enabled = !form.saving,
            autofill = false,
            horizontalPadding = 12.dp,
            background = colors.card,
        )
        Label("Participantes (mínimo 3)", formLabelStyle, colors.mutedForeground, Modifier.padding(bottom = 8.dp))
        LazyColumn(Modifier.heightIn(max = 220.dp).padding(bottom = 8.dp)) {
            items(people, key = { it.id }) { person ->
                CheckRow(person.name, person.id in form.selected, !form.saving) { form.toggle(person.id) }
            }
        }
    }
    FormDialog(
        form = editor.removal,
        title = { "Apagar conversa?" },
        busy = { it.busy },
        onClose = editor::closeRemoval,
        action = { target -> deletion(target.busy) { editor.remove(target) } },
    ) {
        FormDescription("Esta ação não pode ser desfeita. Todas as mensagens desta conversa serão removidas permanentemente.")
    }
    editor.chosenPhoto?.let {
        LightStatusBarIcons()
        CropEditor(it, ImageEdits(), square = true, onCancel = editor::discardPhoto, onDone = editor::savePhoto)
    }
}

fun deletion(busy: Boolean, onClick: () -> Unit) =
    FormAction(if (busy) "Apagando..." else "Apagar", enabled = !busy, destructive = true, onClick = onClick)

@Composable
private fun GroupPhoto(editor: GroupEditor, form: GroupForm, name: String, photoUrl: String?) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) editor.openPhoto(it) }
    Column(
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterHorizontally,
    ) {
        Avatar(name, photoUrl, 88.dp, R.drawable.ic_people_outline)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlineButton(
                text = if (photoUrl == null) "Adicionar foto" else "Trocar foto",
                icon = R.drawable.ic_camera_outline,
                onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                enabled = !form.busy,
                busy = form.savingPhoto,
            )
            if (photoUrl != null) {
                OutlineButton(
                    "Remover",
                    R.drawable.ic_trash_outline,
                    editor::removePhoto,
                    color = Theme.colors.destructive,
                    enabled = !form.busy,
                )
            }
        }
    }
}
