package ai.havencore.companion.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private val favoritePairing = stringPreferencesKey("favorite_pairing")
    private val favorites = stringSetPreferencesKey("favorite_entities")
    private val keyHomePins = stringPreferencesKey("home_pins")
    private val keyBaseUrl = stringPreferencesKey("base_url")
    private val keyDeviceName = stringPreferencesKey("device_name")
    private val keyLastSessionId = stringPreferencesKey("last_session_id")
    private val keyVoiceSessionId = stringPreferencesKey("voice_session_id")
    private val keyAutoSpeak = booleanPreferencesKey("auto_speak")
    private val keyAssistPromptSeen = booleanPreferencesKey("default_assistant_prompt_seen")
    private val keyPushEnabled = booleanPreferencesKey("push_enabled")
    private val keyPushDeviceId = stringPreferencesKey("push_device_id")
    private val keyPushEndpoint = stringPreferencesKey("push_endpoint")
    private val keyPushDistributorPkg = stringPreferencesKey("push_distributor_pkg")
    private val keySilenceTimeoutMs = longPreferencesKey("silence_timeout_ms")
    private val keyDynamicColor = booleanPreferencesKey("dynamic_color")
    private val keyEventLayers = intPreferencesKey("event_overlay_layers")
    private val keyThemeMode = stringPreferencesKey("theme_mode")
    private val keyCameraNotify = booleanPreferencesKey("camera_notify_enabled")
    private val keyCameraNotifyLock = booleanPreferencesKey("camera_notify_lock_content")
    private val keyCompanionCameraTakePhotoEnabled =
        booleanPreferencesKey("companion_camera_take_photo_enabled")
    private val keyCompanionCameraIdentifyEnabled =
        booleanPreferencesKey("companion_camera_identify_enabled")
    private val keyCompanionCameraReadTextEnabled =
        booleanPreferencesKey("companion_camera_read_text_enabled")
    private val keyCompanionCameraWhoIsInViewEnabled =
        booleanPreferencesKey("companion_camera_who_is_in_view_enabled")
    private val keyWallReviewed = booleanPreferencesKey("wall_reviewed")
    private val keyWallDisplayEnabled = booleanPreferencesKey("wall_display_enabled")
    private val keyWakeWordModelAsset = stringPreferencesKey("wakeword_model_asset")
    private val keyWakeWordThresholdMilli = longPreferencesKey("wakeword_threshold_milli")
    private val keyAvatarOverlayEnabled = booleanPreferencesKey("avatar_overlay_enabled")
    private val keyAvatarIdleTimeoutMs = longPreferencesKey("avatar_idle_timeout_ms")

    val configFlow: Flow<ServerConfig> = store.data.map { prefs ->
        ServerConfig(
            baseUrl = prefs[keyBaseUrl] ?: "",
            deviceName = prefs[keyDeviceName] ?: (Build.MODEL ?: "android-phone"),
        )
    }

    val lastSessionIdFlow: Flow<String?> = store.data.map { prefs ->
        prefs[keyLastSessionId]?.takeIf(String::isNotBlank)
    }

    suspend fun lastSessionId(): String? = lastSessionIdFlow.first()

    suspend fun update(baseUrl: String, deviceName: String) {
        val cleaned = baseUrl.trim().trimEnd('/')
        store.edit { prefs ->
            if (prefs[keyBaseUrl] != cleaned) prefs.remove(keyHomePins)
            prefs[keyBaseUrl] = cleaned
            prefs[keyDeviceName] = deviceName.trim()
        }
    }

    internal fun favorites(pairingId: String) = store.data.map {
        if (it[favoritePairing] == pairingId) it[favorites].orEmpty() else emptySet()
    }

    internal suspend fun toggleFavorite(pairingId: String, entityId: String) {
        store.edit {
            val ids = if (it[favoritePairing] == pairingId) it[favorites].orEmpty() else emptySet()
            it[favoritePairing] = pairingId
            it[favorites] = if (entityId in ids) ids - entityId else ids + entityId
        }
    }

    val homePinsFlow: Flow<List<String>> = store.data.map { prefs ->
        prefs[keyHomePins].orEmpty().split(',').filter(String::isNotBlank)
    }

    suspend fun editHomePins(baseUrl: String, transform: (List<String>) -> List<String>) {
        store.edit { prefs ->
            if (prefs[keyBaseUrl] != baseUrl) return@edit
            val pins = prefs[keyHomePins].orEmpty().split(',').filter(String::isNotBlank)
            prefs[keyHomePins] = transform(pins).distinct().joinToString(",")
        }
    }

    suspend fun setLastSessionId(sid: String?) {
        store.edit { prefs ->
            if (sid.isNullOrBlank()) {
                prefs.remove(keyLastSessionId)
            } else {
                prefs[keyLastSessionId] = sid
            }
        }
    }

    /**
     * The conversation used by the assistant overlay and the avatar. It is
     * kept apart from the text chat's [lastSessionId] so a spoken request
     * never continues a long written conversation, and so the server may
     * summarise it after [VOICE_IDLE_TIMEOUT_SECONDS] without touching chat.
     */
    suspend fun voiceSessionId(): String? =
        store.data.map { prefs -> prefs[keyVoiceSessionId]?.takeIf(String::isNotBlank) }.first()

    suspend fun setVoiceSessionId(sid: String?) {
        store.edit { prefs ->
            if (sid.isNullOrBlank()) {
                prefs.remove(keyVoiceSessionId)
            } else {
                prefs[keyVoiceSessionId] = sid
            }
        }
    }

    val autoSpeakFlow: Flow<Boolean> = store.data.map { prefs -> prefs[keyAutoSpeak] ?: false }

    suspend fun setAutoSpeak(on: Boolean) {
        store.edit { prefs -> prefs[keyAutoSpeak] = on }
    }

    val dynamicColorFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyDynamicColor] ?: false }

    suspend fun setDynamicColor(on: Boolean) {
        store.edit { prefs -> prefs[keyDynamicColor] = on }
    }

    /** Which drawings are shown over a recorded event's clip, as the bits of `EventLayers`. Null until chosen. */
    val eventLayersFlow: Flow<Int?> = store.data.map { prefs -> prefs[keyEventLayers] }

    suspend fun setEventLayers(bits: Int) {
        store.edit { prefs -> prefs[keyEventLayers] = bits }
    }

    /** Whether this phone posts camera notifications at all. The owner's permission on the
     * server is separate, and off there by default. */
    val cameraNotifyFlow: Flow<Boolean> = store.data.map { prefs -> prefs[keyCameraNotify] ?: true }

    suspend fun setCameraNotify(on: Boolean) {
        store.edit { prefs -> prefs[keyCameraNotify] = on }
    }

    /** Whether a camera notification shows its sentence and picture on a locked screen. */
    val cameraNotifyLockFlow: Flow<Boolean> = store.data.map { prefs -> prefs[keyCameraNotifyLock] ?: false }

    suspend fun setCameraNotifyLock(on: Boolean) {
        store.edit { prefs -> prefs[keyCameraNotifyLock] = on }
    }

    val themeModeFlow: Flow<ThemeMode> = store.data.map { prefs ->
        ThemeMode.fromKey(prefs[keyThemeMode])
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { prefs -> prefs[keyThemeMode] = mode.key }
    }

    val defaultAssistantPromptSeenFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyAssistPromptSeen] ?: false }

    suspend fun setDefaultAssistantPromptSeen(seen: Boolean) {
        store.edit { prefs -> prefs[keyAssistPromptSeen] = seen }
    }

    val pushEnabledFlow: Flow<Boolean> = store.data.map { prefs -> prefs[keyPushEnabled] ?: false }

    val pushDeviceIdFlow: Flow<String?> = store.data.map { prefs -> prefs[keyPushDeviceId] }

    val pushEndpointFlow: Flow<String?> = store.data.map { prefs -> prefs[keyPushEndpoint] }

    val pushDistributorPkgFlow: Flow<String?> =
        store.data.map { prefs -> prefs[keyPushDistributorPkg] }

    suspend fun pushDeviceId(): String? = pushDeviceIdFlow.first()

    suspend fun setPushDeviceId(id: String) {
        store.edit { prefs -> prefs[keyPushDeviceId] = id }
    }

    suspend fun setPushEnabled(on: Boolean) {
        store.edit { prefs -> prefs[keyPushEnabled] = on }
    }

    suspend fun setPushEndpoint(url: String?) {
        store.edit { prefs ->
            if (url.isNullOrBlank()) prefs.remove(keyPushEndpoint) else prefs[keyPushEndpoint] = url
        }
    }

    suspend fun setPushDistributorPkg(pkg: String?) {
        store.edit { prefs ->
            if (pkg.isNullOrBlank()) {
                prefs.remove(keyPushDistributorPkg)
            } else {
                prefs[keyPushDistributorPkg] = pkg
            }
        }
    }

    val silenceTimeoutMsFlow: Flow<Long> =
        store.data.map { prefs -> prefs[keySilenceTimeoutMs] ?: DEFAULT_SILENCE_TIMEOUT_MS }

    suspend fun silenceTimeoutMs(): Long = silenceTimeoutMsFlow.first()

    suspend fun setSilenceTimeoutMs(ms: Long) {
        val clamped = ms.coerceIn(MIN_SILENCE_TIMEOUT_MS, MAX_SILENCE_TIMEOUT_MS)
        store.edit { prefs -> prefs[keySilenceTimeoutMs] = clamped }
    }

    // Companion-app camera tools.
    //
    // The take_photo flow is the master gate (no separate toggle for it on the
    // Settings card — its switch IS the master). Vision-chained tools each
    // have their own switch underneath; they require the master to be on,
    // and additionally honor their own toggle for fine-grained control
    // (e.g. user wants take_photo but not OCR). All default ON so a fresh
    // install gets every camera capability after granting CAMERA.
    val companionCameraTakePhotoEnabledFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyCompanionCameraTakePhotoEnabled] ?: true }

    suspend fun setCompanionCameraTakePhotoEnabled(enabled: Boolean) {
        store.edit { prefs -> prefs[keyCompanionCameraTakePhotoEnabled] = enabled }
    }

    val companionCameraIdentifyEnabledFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyCompanionCameraIdentifyEnabled] ?: true }

    suspend fun setCompanionCameraIdentifyEnabled(enabled: Boolean) {
        store.edit { prefs -> prefs[keyCompanionCameraIdentifyEnabled] = enabled }
    }

    val companionCameraReadTextEnabledFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyCompanionCameraReadTextEnabled] ?: true }

    suspend fun setCompanionCameraReadTextEnabled(enabled: Boolean) {
        store.edit { prefs -> prefs[keyCompanionCameraReadTextEnabled] = enabled }
    }

    val companionCameraWhoIsInViewEnabledFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyCompanionCameraWhoIsInViewEnabled] ?: true }

    suspend fun setCompanionCameraWhoIsInViewEnabled(enabled: Boolean) {
        store.edit { prefs -> prefs[keyCompanionCameraWhoIsInViewEnabled] = enabled }
    }

    // Wall-display / wake-word.
    //
    // Default OFF — phone users get the unchanged behavior. Flipping this on
    // is the user's signal that this install is a kiosk; HavenCoreApp starts
    // MicrophoneForegroundService on cold start when it's true.
    val wallDisplayEnabledFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyWallDisplayEnabled] ?: false }

    val needsWallReview = store.data.map { it[keyWallDisplayEnabled] == true && it[keyWallReviewed] != true }

    suspend fun wallDisplayEnabled(): Boolean = wallDisplayEnabledFlow.first()

    suspend fun setWallDisplayEnabled(on: Boolean) {
        store.edit { prefs ->
            prefs[keyWallDisplayEnabled] = on
            prefs[keyWallReviewed] = true
        }
    }

    // Asset filename (under assets/wakeword/) for the wake-word classifier
    // ONNX. The lib resolves it relative to AssetManager. Configurable so the
    // custom hey_selene.onnx can swap in by changing this string only.
    val wakeWordModelAssetFlow: Flow<String> = store.data.map { prefs ->
        prefs[keyWakeWordModelAsset] ?: DEFAULT_WAKEWORD_MODEL_ASSET
    }

    suspend fun setWakeWordModelAsset(asset: String) {
        store.edit { prefs -> prefs[keyWakeWordModelAsset] = asset }
    }

    // Threshold stored as integer milli-units to keep types simple in
    // DataStore (no floatPreferencesKey here). 50 -> 0.050f.
    val wakeWordThresholdFlow: Flow<Float> = store.data.map { prefs ->
        val milli = prefs[keyWakeWordThresholdMilli] ?: DEFAULT_WAKEWORD_THRESHOLD_MILLI
        milli / 1000f
    }

    suspend fun setWakeWordThreshold(value: Float) {
        val milli = (value * 1000f).toLong().coerceIn(1L, 1000L)
        store.edit { prefs -> prefs[keyWakeWordThresholdMilli] = milli }
    }

    // Live2D avatar overlay. When on, MicrophoneForegroundService routes
    // detected wake-utterances to AvatarOverlayService (overlay-on-HA path)
    // instead of MainActivity (legacy fullscreen-chat path).
    //
    // Default-OFF: the 2D avatar is temporarily shelved while we prioritize
    // low-latency voice responses. All avatar + viseme code stays wired and
    // the feature can be re-enabled anytime from the Settings toggle (or by
    // flipping this default back to true). With it off, wake-utterances take
    // the legacy fullscreen-chat path — STT, TTS, and audio all still work.
    val avatarOverlayEnabledFlow: Flow<Boolean> =
        store.data.map { prefs -> prefs[keyAvatarOverlayEnabled] ?: false }

    suspend fun avatarOverlayEnabled(): Boolean = avatarOverlayEnabledFlow.first()

    suspend fun setAvatarOverlayEnabled(on: Boolean) {
        store.edit { prefs -> prefs[keyAvatarOverlayEnabled] = on }
    }

    val avatarIdleTimeoutMsFlow: Flow<Long> = store.data.map { prefs ->
        prefs[keyAvatarIdleTimeoutMs] ?: DEFAULT_AVATAR_IDLE_TIMEOUT_MS
    }

    suspend fun avatarIdleTimeoutMs(): Long = avatarIdleTimeoutMsFlow.first()

    suspend fun setAvatarIdleTimeoutMs(ms: Long) {
        val clamped = ms.coerceIn(MIN_AVATAR_IDLE_TIMEOUT_MS, MAX_AVATAR_IDLE_TIMEOUT_MS)
        store.edit { prefs -> prefs[keyAvatarIdleTimeoutMs] = clamped }
    }

    companion object {
        /** Idle seconds after which the server summarises the voice session. */
        const val VOICE_IDLE_TIMEOUT_SECONDS = 300

        const val DEFAULT_SILENCE_TIMEOUT_MS = 2000L
        const val MIN_SILENCE_TIMEOUT_MS = 600L
        const val MAX_SILENCE_TIMEOUT_MS = 4000L
        const val SILENCE_TIMEOUT_STEP_MS = 200L

        // Phase 1.5 custom-trained model from the openWakeWord pipeline
        // (synthetic Kokoro positives + Piper-generated hard negatives,
        // 100% precision / 96.7% recall against held-out synth eval).
        // Sigmoid is baked into the ONNX export so the lib's
        // `output > threshold` compare operates directly in probability
        // space, matching the Home Assistant / wyoming-openwakeword
        // convention.
        const val DEFAULT_WAKEWORD_MODEL_ASSET = "wakeword/hey_selene.onnx"

        // Probability-space threshold from the corrected eval (0.420). The
        // earlier 0.610 came from an eval script that double-applied
        // sigmoid; the same recall/precision/FA numbers map to 0.420 once
        // measured against the raw (already-post-sigmoid) ONNX output.
        // Real-world recall is expected to be lower than synth eval —
        // retune downward after the first field session.
        const val DEFAULT_WAKEWORD_THRESHOLD_MILLI = 420L

        const val DEFAULT_AVATAR_IDLE_TIMEOUT_MS = 8_000L
        const val MIN_AVATAR_IDLE_TIMEOUT_MS = 3_000L
        const val MAX_AVATAR_IDLE_TIMEOUT_MS = 30_000L
        const val AVATAR_IDLE_TIMEOUT_STEP_MS = 1_000L
    }
}
