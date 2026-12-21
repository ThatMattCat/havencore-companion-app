package ai.havencore.companion.voice.avatar

/**
 * Lifecycle phases the avatar overlay can be in. Separate from
 * [ai.havencore.companion.voice.Phase] (the assist-overlay enum) — the
 * avatar surface has no Transcribing / NoSpeech / PermissionMissing
 * states because those are upstream of the overlay (the wake-word service
 * gates capture before this surface ever shows).
 */
enum class AvatarPhase {
    Idle,
    Listening,
    Thinking,
    Speaking,
    Error,
}

/**
 * Single state object consumed by the WebView bridge. Phase 4's
 * AvatarController reduces multiple event streams (wake / chat / TTS /
 * viseme) into a [StateFlow] of this type.
 *
 * [mouthA] / [mouthI] / [mouthU] / [mouthE] / [mouthO] (each 0..1) map to
 * Mao's five Cubism vowel params; all are ignored unless [phase] is
 * Speaking — the JS side holds the mouth closed otherwise. [expression]
 * is one of the fixed affect-enum values and selects a Cubism expression
 * via the JS-side EXPRESSION_MAP.
 */
data class AvatarUiState(
    val phase: AvatarPhase = AvatarPhase.Idle,
    val expression: String = "neutral",
    val mouthA: Float = 0f,
    val mouthI: Float = 0f,
    val mouthU: Float = 0f,
    val mouthE: Float = 0f,
    val mouthO: Float = 0f,
    val caption: String? = null,
)
