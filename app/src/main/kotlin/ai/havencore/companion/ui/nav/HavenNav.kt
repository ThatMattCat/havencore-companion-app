package ai.havencore.companion.ui.nav

import ai.havencore.companion.AppContainer
import ai.havencore.companion.data.ServerConfig
import ai.havencore.companion.ui.chat.ChatScreen
import ai.havencore.companion.ui.chat.ChatViewModel
import ai.havencore.companion.ui.history.HistoryScreen
import ai.havencore.companion.ui.history.HistoryViewModel
import ai.havencore.companion.ui.settings.SettingsScreen
import ai.havencore.companion.ui.settings.SettingsViewModel
import ai.havencore.companion.ui.today.TodayScreen
import ai.havencore.companion.ui.today.TodayViewModel
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

// A NavController can leave entries alive while waiting for an exit animation
// that will never run when the whole host is replaced. Preserve the active
// stack over rotation, but explicitly clear the outgoing stack on a switch.
private class DisplayStacks : ViewModel() {
    class Stack : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    val phone = Stack()
    val wall = Stack()

    override fun onCleared() {
        phone.viewModelStore.clear()
        wall.viewModelStore.clear()
    }
}

@Composable
fun HavenNav(
    container: AppContainer,
    kioskWindow: Boolean = false,
    reviewedDraft: MutableStateFlow<String?> = MutableStateFlow(null),
    onDraftConsumed: () -> Unit = {},
    pendingSessionId: StateFlow<String?> = MutableStateFlow(null),
    onSessionIdConsumed: () -> Unit = {},
    pendingWakeCapturePath: StateFlow<String?> = MutableStateFlow(null),
    onWakeCaptureConsumed: () -> Unit = {},
) {
    // Read the persisted ServerConfig once before deciding the start
    // destination; otherwise collectAsState's synchronous initial value would
    // route returning users with a saved baseUrl through Settings briefly on
    // every launch.
    val initialCfg by produceState<ServerConfig?>(initialValue = null) {
        value = container.settings.configFlow.first()
    }
    val wallDisplay by container.settings.wallDisplayEnabledFlow.collectAsState(initial = null)
    val review by container.settings.needsWallReview.collectAsState(initial = null)
    if (review == null) return
    if (review == true) {
        LaunchedEffect(Unit) {
            onSessionIdConsumed()
            onWakeCaptureConsumed()
            onDraftConsumed()
        }
        ai.havencore.companion.ui.kiosk.WallReview(container)
        return
    }
    val config = initialCfg
    if (config == null || wallDisplay == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val sharedDisplay = kioskWindow || wallDisplay == true
    val stacks: DisplayStacks = viewModel(factory = viewModelFactory { initializer { DisplayStacks() } })
    val active = if (sharedDisplay) stacks.wall else stacks.phone
    LaunchedEffect(active) {
        val previous = if (sharedDisplay) stacks.phone else stacks.wall
        previous.viewModelStore.clear()
    }
    val nav = key(sharedDisplay) { rememberNavController() }
    // A microphone request is a local tap. Never restore it from an intent or saved route.
    val voiceEntry = remember(sharedDisplay) { mutableStateOf<String?>(null) }
    val start = if (config.baseUrl.isBlank()) "settings" else "home"

    val draft by reviewedDraft.collectAsState()
    LaunchedEffect(draft) {
        if (draft != null) {
            if (sharedDisplay) {
                onDraftConsumed()
            } else {
                nav.navigate("chat?reviewed=true") { popUpTo("home") }
            }
        }
    }

    // Tap-through from a push notification: MainActivity sets the StateFlow
    // from EXTRA_SESSION_ID (cold-start via onCreate, warm via onNewIntent).
    // Consume links on a shared display without resuming or deferring the chat.
    val pendingSid by pendingSessionId.collectAsState()
    LaunchedEffect(pendingSid) {
        val sid = pendingSid ?: return@LaunchedEffect
        onSessionIdConsumed()
        if (sharedDisplay) return@LaunchedEffect
        nav.navigate("history") {
            popUpTo("home")
            launchSingleTop = true
        }
        nav.navigate("chat?sessionId=${Uri.encode(sid)}") {
            popUpTo("history")
            launchSingleTop = true
        }
    }

    // A tapped camera notification. Home hosts the Camera events screen, which takes the link
    // from the container once the phone is unlocked. A shared display drops it.
    val noticeLink by container.noticeLink.collectAsState()
    LaunchedEffect(noticeLink, sharedDisplay) {
        if (noticeLink == null) return@LaunchedEffect
        if (sharedDisplay || start != "home") container.noticeLink.value = null
        else runCatching { nav.popBackStack("home", inclusive = false) }
    }

    // Kiosk / wake-word hand-off. When the foreground service launches us
    // with a capture path, navigate straight to chat — resuming the last
    // session if there is one, otherwise starting a fresh session. The
    // composable below picks the capture path up from the same StateFlow and
    // calls ingestWakeCapture on the ChatViewModel.
    //
    // Key on the capture path only, and bail early when it's null: the
    // chat composable consumes the path by flipping the StateFlow back to
    // null, which would otherwise re-trigger this effect and re-navigate.
    // No popUpTo: combined with launchSingleTop on the same route it would
    // destroy the existing chat entry before pushing a new one, creating a
    // second ChatViewModel while a capture is being ingested.
    val pendingCapture by pendingWakeCapturePath.collectAsState()
    LaunchedEffect(pendingCapture) {
        if (pendingCapture == null) return@LaunchedEffect
        val lastSid = container.settings.lastSessionId()
        val route = if (lastSid.isNullOrBlank()) "chat" else "chat?sessionId=${Uri.encode(lastSid)}"
        nav.navigate(route) {
            launchSingleTop = true
        }
    }

    key(sharedDisplay) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides active) {
            HavenRoutes(container, nav, start, sharedDisplay, voiceEntry,
                reviewedDraft, onDraftConsumed, pendingWakeCapturePath, onWakeCaptureConsumed)
        }
    }
}

@Composable
private fun HavenRoutes(
    container: AppContainer,
    nav: NavHostController,
    start: String,
    sharedDisplay: Boolean,
    voiceEntry: MutableState<String?>,
    reviewedDraft: MutableStateFlow<String?>,
    onDraftConsumed: () -> Unit,
    pendingWakeCapturePath: StateFlow<String?>,
    onWakeCaptureConsumed: () -> Unit,
) {
    NavHost(navController = nav, startDestination = start) {

        composable("settings") {
            val vm: SettingsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        SettingsViewModel(
                            container.settings,
                            container.api,
                            container.pushManager,
                            container.appContext,
                        )
                    }
                },
            )
            SettingsScreen(
                initialSetup = start == "settings" && nav.previousBackStackEntry == null,
                pairing = if (sharedDisplay) null else container.pairing,
                notices = if (sharedDisplay) null else container.cameraNotices,
                vm = vm,
                onBack = {
                    if (nav.previousBackStackEntry != null) {
                        nav.popBackStack()
                    } else if (vm.config.value.baseUrl.isNotBlank()) {
                        nav.navigate("home") {
                            popUpTo("settings") { inclusive = true }
                        }
                    }
                },
            )
        }

        composable("home") {
            if (sharedDisplay) {
                // Never fetch the phone's personal review queue for a wall display.
                Conversations(container, nav)
            } else {
                val vm: TodayViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { TodayViewModel(container.settings, container.todayApi, container.pairing) }
                    },
                )
                TodayScreen(
                    vm = vm,
                    noticeLink = container.noticeLink,
                    onHistory = { nav.navigate("history") },
                    onDraft = { reviewedDraft.value = it },
                    onNew = { voice ->
                        nav.navigate("chat")
                        if (voice) voiceEntry.value = nav.currentBackStackEntry?.id
                    },
                    onResume = { sid -> nav.navigate("chat?sessionId=${Uri.encode(sid)}") },
                    conversations = { back -> Conversations(container, nav, back) },
                    onSettings = { nav.navigate("settings") },
                )
            }
        }

        composable("history") {
            Conversations(container, nav, onBack = { nav.popBackStack() })
        }

        composable(
            route = "chat?sessionId={sessionId}&reviewed={reviewed}",
            arguments = listOf(
                navArgument("sessionId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("reviewed") {
                    type = NavType.BoolType
                    defaultValue = false
                },
            ),
        ) { entry ->
            val sid = entry.arguments?.getString("sessionId")
            val vm: ChatViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        ChatViewModel(
                            settings = container.settings,
                            chatApi = container.chatApi,
                            ws = container.newChatSession(),
                            sttApi = container.sttApi,
                            ttsApi = container.ttsApi,
                            ttsStreamApi = container.ttsStreamApi,
                            mic = container.mic,
                            ttsPlayer = container.ttsPlayer,
                            visemeScheduler = container.visemeScheduler,
                            deviceActionDispatcher = container.deviceActionDispatcher,
                            sessionToResume = sid,
                        )
                    }
                },
            )
            if (entry.arguments?.getBoolean("reviewed") == true) {
                LaunchedEffect(entry) {
                    reviewedDraft.value?.let { text ->
                        vm.updateDraft(text)
                        onDraftConsumed()
                    }
                }
            }
            val capturePath by pendingWakeCapturePath.collectAsState()
            LaunchedEffect(capturePath) {
                val p = capturePath ?: return@LaunchedEffect
                vm.ingestWakeCapture(java.io.File(p))
                onWakeCaptureConsumed()
            }
            ChatScreen(
                wall = sharedDisplay,
                vm = vm,
                voiceRequested = !sharedDisplay && voiceEntry.value == entry.id,
                consumeVoiceRequest = { voiceEntry.value = null },
                onBack = { nav.popBackStack() },
                onOpenSettings = { nav.navigate("settings") },
            )
        }
    }
}

@Composable
private fun Conversations(container: AppContainer, nav: NavHostController, onBack: (() -> Unit)? = null) {
    // The Chat tab shares the lifetime of Home. Never reuse its list for
    // a different server after returning from connection settings.
    val config by container.settings.configFlow.collectAsState(initial = null)
    val url = config?.baseUrl ?: return
    val vm: HistoryViewModel = viewModel(
        key = "history:$url",
        factory = viewModelFactory {
            initializer { HistoryViewModel(container.settings, container.chatApi) }
        },
    )
    HistoryScreen(
        vm = vm,
        onOpen = { sid -> nav.navigate("chat?sessionId=${Uri.encode(sid)}") },
        onNew = { nav.navigate("chat") },
        onOpenSettings = { nav.navigate("settings") },
        onBack = onBack,
    )
}
