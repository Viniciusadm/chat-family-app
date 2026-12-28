package com.archieapps.chatapp.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.archieapps.chatapp.data.session.SessionState
import com.archieapps.chatapp.push.ChatTarget
import com.archieapps.chatapp.push.NotificationPermission
import com.archieapps.chatapp.ui.access.AccessScreen
import com.archieapps.chatapp.ui.access.AccessViewModel
import com.archieapps.chatapp.ui.access.RestoreScreen
import com.archieapps.chatapp.ui.access.RestoreViewModel
import com.archieapps.chatapp.ui.access.WaitingScreen
import com.archieapps.chatapp.ui.components.LoadingDots
import com.archieapps.chatapp.ui.components.Screen
import com.archieapps.chatapp.ui.conversation.ConversationScreen
import com.archieapps.chatapp.ui.conversation.ConversationViewModel
import com.archieapps.chatapp.ui.encryption.EncryptionScreen
import com.archieapps.chatapp.ui.encryption.EncryptionViewModel
import com.archieapps.chatapp.ui.home.HomeScreen
import com.archieapps.chatapp.ui.home.HomeViewModel
import com.archieapps.chatapp.ui.info.InfoScreen
import com.archieapps.chatapp.ui.info.InfoStart
import com.archieapps.chatapp.ui.info.InfoViewModel
import com.archieapps.chatapp.ui.management.ManagementScreen
import com.archieapps.chatapp.ui.management.ManagementViewModel
import com.archieapps.chatapp.ui.profile.ProfileScreen
import com.archieapps.chatapp.ui.profile.ProfileViewModel
import com.archieapps.chatapp.ui.theme.LocalFamilyColors
import com.archieapps.chatapp.ui.theme.closeScreen
import com.archieapps.chatapp.ui.theme.familyColors
import com.archieapps.chatapp.ui.theme.openScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object LoadingKey : NavKey

@Serializable
data object AccessKey : NavKey

@Serializable
data object WaitingKey : NavKey

@Serializable
data class RestoreKey(val userId: String) : NavKey

@Serializable
data class HomeKey(val userId: String) : NavKey

@Serializable
data class ProfileKey(val memberId: String? = null) : NavKey

@Serializable
data object ManagementKey : NavKey

@Serializable
data object EncryptionKey : NavKey

@Serializable
data class ConversationKey(val chatId: String, val messageId: String? = null) : NavKey

@Serializable
data class ConversationInfoKey(val chatId: String, val start: InfoStart = InfoStart.MEMBERS) : NavKey

private fun rootKey(state: SessionState, needsRestore: Boolean): NavKey = when (state) {
    SessionState.Loading -> LoadingKey
    is SessionState.SignedOut -> AccessKey
    is SessionState.SignedIn -> when {
        state.session.deviceApproved != true -> WaitingKey
        needsRestore -> RestoreKey(state.session.authUserId)
        else -> HomeKey(state.session.authUserId)
    }
}

private fun NavBackStack<NavKey>.open(key: NavKey) {
    if (lastOrNull() != key) add(key)
}

private fun NavBackStack<NavKey>.closeAll() {
    while (size > 1) removeAt(lastIndex)
}

private fun NavBackStack<NavKey>.close(key: NavKey) {
    if (size > 1 && lastOrNull() == key) removeAt(lastIndex)
}

private fun NavBackStack<NavKey>.returnTo(chatId: String): Boolean {
    val position = indexOfLast { it is ConversationKey && it.chatId == chatId }
    if (position < 0) return false
    while (lastIndex > position) removeAt(lastIndex)
    return true
}

@Composable
fun AppNavigation(app: ChatApplication, opening: ChatTarget?, onOpened: () -> Unit, onReady: () -> Unit) {
    val container = app.container
    val session by container.session.state.collectAsStateWithLifecycle()
    val backup by container.keyBackup.state.collectAsStateWithLifecycle()
    var started by remember { mutableStateOf(false) }
    if (session != SessionState.Loading) started = true
    if (!started) return
    val root = rootKey(session, backup.needsRestore)
    val backStack = rememberNavBackStack(root)
    var requested by remember { mutableStateOf<ConversationKey?>(null) }
    LaunchedEffect(root) {
        if (backStack.firstOrNull() != root) {
            backStack.add(0, root)
            while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
        }
        onReady()
    }
    LaunchedEffect(root, opening) {
        if (opening == null || root !is HomeKey) return@LaunchedEffect
        val key = ConversationKey(opening.chatId, opening.messageId)
        if (backStack.returnTo(opening.chatId)) requested = key else backStack.add(key)
        onOpened()
    }
    if (root is HomeKey) NotificationPermission()
    val tones = familyTones(container, (session as? SessionState.SignedIn)?.session?.user?.tenantId)
    CompositionLocalProvider(LocalFamilyColors provides tones) {
        Screens(app, backStack, requested) { requested = it }
    }
}

@Composable
private fun familyTones(container: AppContainer, tenantId: String?): Map<String, Int> {
    val tones by produceState(emptyMap<String, Int>(), container, tenantId) {
        if (tenantId == null) {
            value = emptyMap()
            return@produceState
        }
        val members = container.data.members
        members.changes()
            .map { familyColors(members.members(tenantId).associate { it.user.id to it.user.name }) }
            .flowOn(Dispatchers.Default)
            .collect { value = it }
    }
    return tones
}

@Composable
private fun Screens(
    app: ChatApplication,
    backStack: NavBackStack<NavKey>,
    requested: ConversationKey?,
    onRequested: (ConversationKey?) -> Unit,
) {
    val container = app.container
    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        transitionSpec = { openScreen() },
        popTransitionSpec = { closeScreen() },
        predictivePopTransitionSpec = { closeScreen() },
        entryProvider = entryProvider {
            entry<LoadingKey> {
                Screen { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingDots() } }
            }
            entry<AccessKey> { AccessScreen(viewModel { AccessViewModel(container.session, app.messenger) }) }
            entry<WaitingKey> { Waiting(app) }
            entry<RestoreKey> {
                RestoreScreen(viewModel { RestoreViewModel(container.keyBackup, app.messenger, container.scope) })
            }
            entry<HomeKey> {
                HomeScreen(
                    viewModel = viewModel { HomeViewModel(container.data, container.session, container.sync) },
                    onProfile = { backStack.open(ProfileKey()) },
                    onManagement = { backStack.open(ManagementKey) },
                    onChat = { chatId, messageId -> backStack.open(ConversationKey(chatId, messageId)) },
                )
            }
            entry<ProfileKey> { key ->
                val mode by app.themes.mode.collectAsStateWithLifecycle()
                ProfileScreen(
                    viewModel = viewModel { profileViewModel(app, key.memberId) },
                    mode = mode,
                    onMode = app.themes::select,
                    onBack = { backStack.close(key) },
                )
            }
            entry<ManagementKey> { key ->
                ManagementScreen(
                    viewModel = viewModel { ManagementViewModel(container, app.processor, app.messenger) },
                    mute = app.muteControl,
                    onEncryption = { backStack.open(EncryptionKey) },
                    onBack = { backStack.close(key) },
                )
            }
            entry<EncryptionKey> { key ->
                EncryptionScreen(
                    viewModel = viewModel { EncryptionViewModel(container.keyBackup, app.messenger, container.scope) },
                    onBack = { backStack.close(key) },
                )
            }
            entry<ConversationKey> { key ->
                ConversationScreen(
                    viewModel = viewModel {
                        ConversationViewModel(key.chatId, key.messageId, container, app.messenger, app, app.processor, app.conversationTools)
                    },
                    mute = app.muteControl,
                    messenger = app.messenger,
                    requestedMessage = requested?.takeIf { it.chatId == key.chatId }?.messageId,
                    onRequestHandled = { onRequested(null) },
                    onInfo = { backStack.open(ConversationInfoKey(key.chatId, it)) },
                    onProfile = { backStack.open(ProfileKey(it)) },
                    onBack = { backStack.close(key) },
                )
            }
            entry<ConversationInfoKey> { key ->
                InfoScreen(
                    viewModel = viewModel { InfoViewModel(key.chatId, container, app.messenger, app.conversationTools, app.processor) },
                    start = key.start,
                    mute = app.muteControl,
                    onMember = { backStack.open(ProfileKey(it)) },
                    onChat = { backStack.open(ConversationKey(it)) },
                    onMessage = {
                        onRequested(ConversationKey(key.chatId, it))
                        backStack.close(key)
                    },
                    onRemoved = backStack::closeAll,
                    onBack = { backStack.close(key) },
                )
            }
        },
    )
}

private fun profileViewModel(app: ChatApplication, memberId: String?): ProfileViewModel {
    val container = app.container
    return ProfileViewModel(
        memberId = memberId,
        session = container.session,
        members = container.data.members,
        photos = container.profilePhotos,
        processor = app.processor,
        messenger = app.messenger,
        scope = container.scope,
        online = container.online,
    )
}

@Composable
private fun Waiting(app: ChatApplication) {
    var leaving by remember { mutableStateOf(false) }
    WaitingScreen(leaving) {
        app.messenger.confirm("Usar outra conta", "Deseja sair e entrar com outra conta ou código?", "Sair") {
            leaving = true
            app.container.scope.launch {
                try {
                    app.container.session.logout()
                } finally {
                    leaving = false
                }
            }
        }
    }
}
