package com.archieapps.chatapp.ui.conversation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.ui.photo.PhotoViewer

@Composable
fun DeskViewer(
    desk: PhotoDesk,
    openedId: String?,
    readOnly: Boolean,
    canReply: Boolean,
    onShowInChat: (messageId: String) -> Unit,
    onClose: () -> Unit,
) {
    if (openedId == null) return PhotoViewer(null, null, readOnly, canReply, null, desk, onShowInChat, onClose)
    val photos by desk.all.collectAsStateWithLifecycle()
    val chats by desk.chats.collectAsStateWithLifecycle()
    PhotoViewer(openedId, photos, readOnly, canReply, chats, desk, onShowInChat, onClose)
}
