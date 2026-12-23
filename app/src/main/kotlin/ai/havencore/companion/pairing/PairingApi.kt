package ai.havencore.companion.pairing

import ai.havencore.companion.net.limitedText
import ai.havencore.companion.net.studioRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

internal fun httpsOrigin(input: String): String? {
    val raw = input.trim().removeSuffix("/")
    val url = raw.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || !raw.startsWith("https://", ignoreCase = true)) return null
    if (raw.drop(8).any { it in "/@?#\\" || it.isWhitespace() || it.isISOControl() }) return null
    return url.toString().removeSuffix("/")
}

@Serializable
internal class Pairing(
    val origin: String, val id: String, val label: String, val credential: String,
    val reminders: Boolean = false,
    val audio: ReceiverOptions = ReceiverOptions(),
)

@Serializable
private class Enrollment(val label: String, val reminders: Boolean, val display: Boolean = false)

@Serializable
internal class Reminder(
    val id: String,
    val title: String,
    val body: String,
    val expires_at: String,
    val task_id: String? = null,
    val posted: Boolean = false,
)

@Serializable
internal class ReminderResult(val task_id: String, val delivery_id: String, val state: String)

@Serializable
private class Identity(
    val pairing_id: String,
    val label: String,
    val paired_at: String,
    val scopes: List<String>,
    val credential: String? = null,
)

internal class Denied : Exception()
internal class InvalidEndpoint : Exception()

// Never inherit the legacy client's interceptors or attach credentials globally.
internal class PairingApi(builder: OkHttpClient.Builder = OkHttpClient.Builder()) {
    private val outcomes = Json { ignoreUnknownKeys = true }
    private val client = builder.followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS)
        .build()
    private val conversationClient by lazy { client.newBuilder().readTimeout(60, TimeUnit.SECONDS).build() }

    fun enroll(origin: String, label: String, invitation: String): Pairing =
        request(origin, invitation, label)

    // The display has its own invitation and never requests a phone inbox.
    fun enrollDisplay(origin: String, label: String, invitation: String): Pairing =
        request(origin, invitation, label, displayOnly = true)

    private fun inbox(saved: Pairing, path: String = ""): Request.Builder {
        require(saved.reminders && httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url("${saved.origin}/api/companion/pairing/reminders$path")
            .header("Authorization", "Bearer ${saved.credential}")
    }

    fun pickup(saved: Pairing, endpoint: String?): List<Reminder> {
        val body = Json.encodeToString(mapOf("endpoint" to endpoint))
        val request = inbox(saved, "?snapshot=true").post(body.toRequestBody("application/json".toMediaType())).build()
        return client.newCall(request).execute().use {
            if (it.code == 401 || it.code == 403) throw Denied()
            check(it.code == 200)
            Json.decodeFromString(it.body!!.string())
        }
    }

    fun acknowledge(saved: Pairing, id: String) {
        val request = inbox(saved, "/${UUID.fromString(id)}").delete().build()
        client.newCall(request).execute().use { check(it.code == 204) }
    }

    fun submit(saved: Pairing, change: ReminderAction): ReminderResult? {
        require(saved.id == change.pairingId)
        val body = Json.encodeToString(mapOf("action" to change.action, "delivery_id" to change.deliveryId))
        val request = inbox(saved, "/${UUID.fromString(change.taskId)}")
            .post(body.toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use {
            when (it.code) {
                200 -> {
                    val result = outcomes.decodeFromString<ReminderResult>(it.body!!.string())
                    check(result.task_id == change.taskId)
                    check(result.state == "done" || change.action == "snooze" &&
                        (result.state == "snoozed" || result.delivery_id != change.deliveryId))
                    return result
                }
                404 -> return null // Expired or no longer available.
                401, 403 -> throw Denied()
                else -> error("Reminder update unconfirmed")
            }
        }
    }

    // Prevent OkHttp from replaying a write even on 503 with Retry-After zero.
    private fun oneShot(json: String) = object : RequestBody() {
        override fun contentType() = "application/json".toMediaType()
        override fun isOneShot() = true
        override fun writeTo(sink: BufferedSink) {
            sink.writeUtf8(json)
        }
    }

    private fun home(saved: Pairing, command: HomeCommand? = null): String {
        require(httpsOrigin(saved.origin) == saved.origin)
        val builder = Request.Builder().url("${saved.origin}/api/companion/pairing/home")
            .header("Authorization", "Bearer ${saved.credential}")
        if (command != null) builder.post(oneShot(Json.encodeToString(command)))
        return client.newCall(builder.build()).execute().use {
            if (it.code != 200) throw RoomError(it.code)
            it.body!!.string()
        }
    }

    private fun display(saved: Pairing, command: DisplayCommand? = null): String {
        require(!saved.reminders && httpsOrigin(saved.origin) == saved.origin)
        val builder = management(saved, "display")
        if (command != null) builder.post(oneShot(Json.encodeToString(command)))
        return client.newCall(builder.build()).execute().use {
            if (it.code != 200) throw RoomError(it.code)
            it.body!!.string()
        }
    }

    fun dashboard(saved: Pairing) = outcomes.decodeFromString<Dashboard>(display(saved)).also { room ->
        check(room.pairing_id == saved.id && UUID.fromString(room.assignment).toString() == room.assignment)
        check(room.revision >= 0 && (room.revision == 0L) == (room.dashboard == null))
        room.dashboard?.let { document ->
            check(document.tiles.map { it.entity_id } == room.entities.map { it.entity_id })
        }
        room.entities.forEach(room::checkAccess)
        room.management?.let { check(UUID.fromString(it).toString() == it) }
        check(room.room.isNotBlank() && room.area_id.isNotBlank())
        check(room.entities.size <= 64 && room.entities.distinctBy { it.entity_id }.size == room.entities.size)
    }

    suspend fun converse(saved: Pairing, question: DisplayQuestion): DisplayReply {
        require(!saved.reminders)
        val request = management(saved, "display/conversation")
            .post(oneShot(Json.encodeToString(question))).build()
        return conversationClient.studioRequest(request, 60) {
            Json.decodeFromString<DisplayReply>(it.limitedText()).also { reply ->
                check(reply.pairing_id == saved.id && reply.assignment == question.assignment &&
                    reply.revision == question.revision)
                check((reply.answer != null) == reply.commands.isEmpty())
                reply.answer?.let { text -> check(text.isNotBlank() && text.length <= 480) }
                check(reply.commands.size <= question.selection.size &&
                    reply.commands.all { command -> command.entity_id in question.selection })
            }
        }
    }

    private fun editorPost(saved: Pairing, path: String, body: String, grant: EditorGrant? = null): String {
        require(!saved.reminders)
        val request = management(saved, "display/$path").post(oneShot(body))
        if (grant != null) request.header("X-Display-Editor", grant.header(saved))
        return client.newCall(request.build()).execute().use {
            if (it.code != 200) throw RoomError(it.code)
            it.body!!.string()
        }
    }

    @Serializable private class EditorResponse(val editor: String, val expires_at: String)

    fun editor(saved: Pairing): EditorGrant {
        val response = outcomes.decodeFromString<EditorResponse>(editorPost(saved, "editor", ""))
        val expiry = Instant.parse(response.expires_at)
        check(response.editor.isNotBlank() && expiry.isAfter(Instant.now()))
        return EditorGrant(saved, response.editor, expiry)
    }

    fun closeEditor(saved: Pairing, grant: EditorGrant) {
        require(!saved.reminders)
        val request = management(saved, "display/editor")
            .header("X-Display-Editor", grant.header(saved)).delete().build()
        client.newCall(request).execute().close()
    }

    fun catalog(saved: Pairing, grant: EditorGrant, search: String): Catalog {
        require(search.length <= 120)
        val body = Json.encodeToString(mapOf("search" to search))
        return outcomes.decodeFromString<Catalog>(editorPost(saved, "catalog", body, grant)).also {
            check(it.entities.distinctBy { row -> row.entity_id }.size == it.entities.size)
        }
    }

    fun cameras(saved: Pairing, grant: EditorGrant): List<CatalogEntry> {
        val body = editorPost(saved, "catalog", """{"cameras_only":true}""", grant)
        return outcomes.decodeFromString<Catalog>(body).entities.also { rows ->
            check(rows.all { cameraId.matches(it.entity_id) } && rows.distinctBy { it.entity_id }.size == rows.size)
        }
    }

    fun selectCamera(saved: Pairing, grant: EditorGrant, camera: CatalogEntry, revision: Long) {
        require(camera.streamable && revision >= 0)
        val selection = CameraSelection(camera.entity_id, revision)
        val body = editorPost(saved, "cameras/select", Json.encodeToString(selection), grant)
        check(outcomes.decodeFromString<CameraSelection>(body) == selection)
    }

    fun publish(saved: Pairing, draft: Publication, grant: EditorGrant?): Published =
        outcomes.decodeFromString<Published>(
            editorPost(saved, "dashboard", Json.encodeToString(draft), grant)
        ).also {
            check(it.pairing_id == saved.id && it.revision == draft.revision + 1)
            check(UUID.fromString(it.assignment).toString() == it.assignment)
            check(draft.assignment == null || draft.assignment == it.assignment)
            check(it.dashboard == draft.dashboard)
        }

    fun adjust(saved: Pairing, command: DisplayCommand) =
        outcomes.decodeFromString<DisplayResult>(display(saved, command)).also {
            check(it.entity.entity_id == command.entity_id)
        }

    private fun management(saved: Pairing, path: String): Request.Builder {
        require(httpsOrigin(saved.origin) == saved.origin)
        return Request.Builder().url("${saved.origin}/api/companion/pairing/$path")
            .header("Authorization", "Bearer ${saved.credential}").header("Cache-Control", "no-store")
    }

    suspend fun reportDisplay(saved: Pairing, room: Dashboard, prefs: DisplayPreferences, power: PowerReading): Appearance? {
        require(!saved.reminders && saved.id == room.pairing_id)
        val grant = checkNotNull(room.management)
        val enabled = prefs.managementGrant == grant
        val report = DisplayReport(room.assignment, grant, power.battery.takeIf { enabled },
            power.charging.takeIf { enabled }, prefs.appearance().takeIf { enabled })
        val request = management(saved, "display/report").post(oneShot(Json.encodeToString(report))).build()
        return client.studioRequest(request, 4) {
            val update = outcomes.decodeFromString<DisplayUpdate>(it.limitedText())
            check(update.pairing_id == saved.id && update.assignment == room.assignment && update.grant_id == grant)
            update.pending.takeIf { enabled }
        }
    }

    suspend fun managedDisplays(saved: Pairing): List<ManagedDisplay> =
        client.studioRequest(management(saved, "displays").build(), 8) {
            outcomes.decodeFromString<List<ManagedDisplay>>(it.limitedText()).also { rows ->
                check(rows.distinctBy { row -> row.pairing_id }.size == rows.size)
            }
        }

    suspend fun configureDisplay(saved: Pairing, display: ManagedDisplay, settings: Appearance) {
        require(display.online && display.pending == null && display.reported != settings)
        val edit = DisplayEdit(display.assignment, display.grant_id, display.revision, settings)
        val request = management(saved, "displays/${UUID.fromString(display.pairing_id)}")
            .post(oneShot(Json.encodeToString(edit))).build()
        client.studioRequest(request, 8) { Unit }
    }

    fun operations(saved: Pairing) = OperationsApi(client, saved)

    fun alerts(saved: Pairing, assignment: String) = DisplayAlertApi(client, saved, assignment)

    fun stream(snapshot: DisplayStore.Snapshot, room: Dashboard, id: String): CameraStream {
        val saved = snapshot.pairing
        require(!saved.reminders && saved.id == room.pairing_id && room.assignment == snapshot.assignment &&
            snapshot.revision == room.revision && room.canStream(id, snapshot.preferences))
        val body = PlaybackRequest(room.assignment, room.revision, id, local_opt_in = true)
        val request = management(saved, "display/streams").post(oneShot(Json.encodeToString(body))).build()
        return CameraStream(client, request)
    }

    fun visitors(saved: Pairing) = VisitorApi(client, saved)
    fun visits(saved: Pairing) = VisitApi(client, saved)
    fun cameraAlerts(saved: Pairing) = CameraAlertApi(client, saved, ::oneShot)
    fun setup(saved: Pairing) = CameraSetupApi(client, saved, ::oneShot)
    fun rules(saved: Pairing) = CameraRulesApi(client, saved, ::oneShot)

    fun automations(saved: Pairing) = AutomationApi(client, saved)

    fun memory(saved: Pairing) = MemoryApi(client, saved)

    fun speakers(saved: Pairing) = SpeakerApi(client, saved)
    fun roomAudio(saved: Pairing) = RoomAudioApi(client, saved)

    fun rooms(saved: Pairing): RoomInventory =
        outcomes.decodeFromString<RoomInventory>(home(saved)).also { snapshot ->
            check(snapshot.entities.map { it.entity_id }.toSet().size == snapshot.entities.size)
        }

    fun change(saved: Pairing, command: HomeCommand): HomeResult =
        outcomes.decodeFromString<HomeResult>(home(saved, command)).also {
            check(it.entity.entity_id == command.entity_id)
        }

    fun verify(saved: Pairing, displayOnly: Boolean = false) {
        require(!displayOnly || !saved.reminders)
        val result = request(saved.origin, saved.credential, null, displayOnly)
        check(result.id == saved.id && result.label == saved.label)
    }

    private fun request(origin: String, token: String, label: String?, displayOnly: Boolean = false): Pairing {
        require(httpsOrigin(origin) == origin)
        val route = if (label == null) "me" else "enroll"
        val builder = Request.Builder().url("$origin/api/companion/pairing/$route")
            .header("Authorization", "Bearer $token")
        if (label != null) {
            val json = Json.encodeToString(Enrollment(label, reminders = !displayOnly, display = displayOnly))
            builder.post(oneShot(json))
        }
        client.newCall(builder.build()).execute().use { response ->
            when (response.code) {
                401 -> throw Denied()
                403, 422 -> throw InvalidEndpoint()
            }
            check(response.code == (if (label == null) 200 else 201))
            val identity = Json.decodeFromString<Identity>(response.body!!.string())
            if (displayOnly && identity.scopes != listOf("identity", "display")) throw Denied()
            // Owner grants can change after enrollment. Protected routes check them on every request.
            val scopes = if (label == null) identity.scopes.filterNot {
                it == "operations_read" || it == "home_read" || it == "home_control" || it == "speakers" ||
                    it == "memory_read" || it == "memory_manage" ||
                    it in listOf("camera_read", "people_read", "people_review") ||
                    it in listOf("automation_read", "automation_manage", "automation_decide", "automation_admin")
            } else identity.scopes
            val reminders = scopes == listOf("identity", "reminders")
            check(displayOnly || reminders || (label == null && scopes == listOf("identity")))
            check(UUID.fromString(identity.pairing_id).toString() == identity.pairing_id)
            if (label != null) check(identity.label == label && !identity.credential.isNullOrBlank())
            return Pairing(origin, identity.pairing_id, identity.label, identity.credential ?: token, reminders)
        }
    }
}
