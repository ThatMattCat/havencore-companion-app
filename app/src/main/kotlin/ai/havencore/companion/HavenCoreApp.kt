package ai.havencore.companion

import ai.havencore.companion.audio.MicRecorder
import ai.havencore.companion.audio.TtsPlayer
import ai.havencore.companion.data.SettingsRepository
import ai.havencore.companion.device.DeviceActionDispatcher
import ai.havencore.companion.net.ChatApi
import ai.havencore.companion.net.ChatWsSession
import ai.havencore.companion.net.CompanionUploadApi
import ai.havencore.companion.net.ConversationsApi
import ai.havencore.companion.net.HavenCoreClient
import ai.havencore.companion.net.PushApi
import ai.havencore.companion.net.SttApi
import ai.havencore.companion.net.TodayApi
import ai.havencore.companion.net.TtsApi
import ai.havencore.companion.net.TtsStreamApi
import ai.havencore.companion.net.VisionApi
import ai.havencore.companion.pairing.CameraInbox
import ai.havencore.companion.pairing.ProtectedFile
import ai.havencore.companion.push.CameraNotifications
import ai.havencore.companion.pairing.DisplayStore
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.pairing.PairingStore
import ai.havencore.companion.pairing.ReminderInbox
import ai.havencore.companion.push.DeviceIdProvider
import ai.havencore.companion.push.PushChannel
import ai.havencore.companion.push.PushManager
import ai.havencore.companion.push.PushNotifier
import ai.havencore.companion.ui.kiosk.DisplayController
import ai.havencore.companion.ui.share.ReviewedDrafts
import ai.havencore.companion.voice.avatar.VisemeScheduler
import ai.havencore.companion.wakeword.AvatarOverlayService
import ai.havencore.companion.wakeword.MicrophoneForegroundService
import ai.havencore.companion.wakeword.WakeWordAutostart
import ai.havencore.companion.wakeword.WakeWordChannel
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class HavenCoreApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        PushChannel.register(this)
        WakeWordChannel.register(this)
        if (container.display.active.value) getSystemService(NotificationManager::class.java).cancelAll()
        container.reminders.observe(appScope)
        container.cameraInbox.observe(appScope)
        appScope.launch(Dispatchers.Main.immediate) {
            container.display.active.drop(1).collect {
                stopService(Intent(this@HavenCoreApp, MicrophoneForegroundService::class.java))
                stopService(Intent(this@HavenCoreApp, AvatarOverlayService::class.java))
                container.mic.cancel()
                container.ttsPlayer.stop()
                container.reviewedDrafts.clear()
                getSystemService(NotificationManager::class.java).cancelAll()
                startActivity(Intent(this@HavenCoreApp, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
            }
        }
        appScope.launch { WakeWordAutostart.maybeStart(this@HavenCoreApp) }
    }
}

class AppContainer(ctx: Context) {
    val appContext: Context = ctx.applicationContext
    val settings: SettingsRepository = SettingsRepository(ctx)
    internal val display = DisplayStore(appContext.noBackupFilesDir)
    internal val dashboard by lazy { DisplayController(display) }
    private val pairingStore = PairingStore(appContext.noBackupFilesDir)
    internal val pairing = PairingController(pairingStore)
    internal val cameraInbox by lazy {
        CameraInbox(pairing, settings, display.active, CameraNotifications(appContext) { !display.active.value },
            ProtectedFile(appContext.noBackupFilesDir.resolve("camera-receipts.v1")) {
                ai.havencore.companion.pairing.deviceKey("havencore.camera-receipts.v1")
            })
    }
    internal val reminders by lazy {
        ReminderInbox(pairingStore, pairing, settings, pushNotifier, personal = { !display.active.value })
    }
    val http = HavenCoreClient.build()
    internal val imageKey = { ai.havencore.companion.pairing.deviceKey("havencore.images.v1") }
    val api = ConversationsApi(http)
    val chatApi = ChatApi(http)
    val todayApi = TodayApi(http)
    val visionApi = VisionApi(http)
    val reviewedDrafts = ReviewedDrafts()
    // An outgoing chat can clear after the next chat has connected during a
    // navigation transition. Each view model must close only its own socket.
    fun newChatSession() = ChatWsSession(http)
    val sttApi = SttApi(http)
    val ttsApi = TtsApi(http)
    val ttsStreamApi = TtsStreamApi(http)
    val companionUploadApi = CompanionUploadApi(http)
    val mic = MicRecorder(ctx)
    val ttsPlayer = TtsPlayer(ctx)
    val visemeScheduler = VisemeScheduler(ttsPlayer)
    val deviceActionDispatcher =
        DeviceActionDispatcher(appContext, settings, companionUploadApi)

    // Phase 4
    val pushApi = PushApi(http)
    val pushNotifier = PushNotifier(appContext) { !display.active.value }
    val deviceIdProvider = DeviceIdProvider(settings)
    val pushManager = PushManager(appContext, settings, pushApi, deviceIdProvider)
}
