package ai.havencore.companion.push

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PushPayload(
    val v: Int = 1,
    val type: String = "ad_hoc",
    val title: String = "",
    val body: String = "",
    @SerialName("session_id") val sessionId: String? = null,
    val severity: String = "none",
    /** Only a `camera_hint` has one: the notification to fetch over the paired route. */
    val id: String? = null,
)

private val pushJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

fun parsePushPayload(bytes: ByteArray): Result<PushPayload> = runCatching {
    val text = bytes.toString(Charsets.UTF_8)
    pushJson.decodeFromString(PushPayload.serializer(), text)
}

/** What an incoming push asks for. A hint carries no content. It only says what to fetch over
 * the paired connection. */
internal sealed interface PushRoute {
    data object Ignore : PushRoute
    data object Reminder : PushRoute
    data class Camera(val id: String) : PushRoute
    data class General(val payload: PushPayload) : PushRoute
}

private val hintId = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

/** Bytes that are not the envelope, and a camera hint without a well-formed id, are ignored. */
internal fun routePush(bytes: ByteArray): PushRoute {
    val parsed = parsePushPayload(bytes).getOrNull() ?: return PushRoute.Ignore
    return when (parsed.type) {
        "reminder_hint" -> PushRoute.Reminder
        "camera_hint" -> parsed.id?.takeIf(hintId::matches)?.let(PushRoute::Camera) ?: PushRoute.Ignore
        // A hint of a kind this app does not know has nothing to show. It is not a message.
        else -> if (parsed.title.isBlank() && parsed.body.isBlank()) PushRoute.Ignore else PushRoute.General(parsed)
    }
}
