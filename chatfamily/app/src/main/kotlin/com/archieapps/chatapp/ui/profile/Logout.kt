package com.archieapps.chatapp.ui.profile

import com.archieapps.chatapp.ui.components.Messenger

fun Messenger.confirmLogout(onConfirm: () -> Unit) =
    confirm("Sair", "Deseja sair da sua conta neste aparelho?", "Sair", onConfirm)
