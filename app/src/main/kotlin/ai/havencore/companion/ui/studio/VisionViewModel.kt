package ai.havencore.companion.ui.studio

import ai.havencore.companion.AppContainer
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.VisionResponse
import ai.havencore.companion.net.copyClip
import ai.havencore.companion.ui.share.readSharedPhoto
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable

@Serializable
internal data class VisionDraft(
    val question: String,
    val media: String? = null,
    val answer: VisionResponse? = null,
) {
    val video get() = media != null && !media.endsWith(".jpg")
}

internal enum class VisionWork { Opening, Analyzing }

internal class VisionViewModel(app: AppContainer, url: String, private val saved: SavedStateHandle) :
    MediaStudio(app, url, "vision") {
    private val inputs = cache("vision-input")
    private val captures = cache("vision-camera")
    private var task: Job? = null
    var draft: VisionDraft by mutableStateOf(saved.editor(VisionDraft(context.getString(S.vision_describe))) { draft })
        private set
    val file get() = draft.media?.let { File(inputs, it) }
    var photo by mutableStateOf<Bitmap?>(null)
        private set
    var work by mutableStateOf<VisionWork?>(null)
        private set
    var error by mutableStateOf<Int?>(null)

    init {
        // Restore local media only. Consent for a previous request never starts another upload.
        file?.let { local ->
            run(VisionWork.Opening, S.vision_lost) {
                photo = withContext(Dispatchers.IO) {
                    require(local.isFile && local.length() > 0)
                    if (draft.video) null else requireNotNull(BitmapFactory.decodeFile(local.path))
                }
            }
        }
    }

    fun edit(question: String) {
        if (work == null && question.length <= 4000) draft = draft.copy(question = question)
    }

    fun editAnswer(text: String) {
        if (text.length <= MAX_ANSWER) draft = draft.copy(answer = draft.answer?.copy(response = text))
    }

    fun askAgain() {
        draft = draft.copy(answer = null)
    }

    fun clear() {
        if (work != null) return
        file?.delete()
        photo = null
        error = null
        draft = VisionDraft(draft.question)
    }

    private fun run(kind: VisionWork, failure: Int, action: suspend () -> Unit) {
        if (work != null) return
        work = kind
        error = null
        task = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = failure
            } finally {
                work = null
            }
        }
    }

    fun cameraUri(): Uri {
        check(work == null)
        captures.mkdirs()
        val capture = File.createTempFile("camera-", ".jpg", captures)
        saved["capture"] = capture.name
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", capture)
    }

    fun cameraResult(success: Boolean) {
        val capture = File(captures, saved.remove<String>("capture") ?: return)
        if (!success || work != null) capture.delete()
        else openMedia(null, capture)
    }

    fun pick(uri: Uri) = openMedia(uri, null)

    private fun openMedia(uri: Uri?, capture: File?) = run(VisionWork.Opening, S.vision_import_error) {
        var temp: File? = null
        try {
            val preview = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                inputs.mkdirs()
                if (uri != null) {
                    require(uri.scheme == "content" && uri.authority?.substringAfterLast('@') !=
                        "${context.packageName}.fileprovider")
                    val mime = resolver.getType(uri)?.substringBefore(';')?.lowercase()
                    if (mime?.startsWith("video/") == true) {
                        require(mime == "video/mp4" || mime == "video/webm")
                        val clip = File.createTempFile("clip-", ".${mime.substringAfter('/')}", inputs)
                        temp = clip
                        requireNotNull(resolver.openInputStream(uri)).use { it.copyClip(clip) }
                        return@withContext null
                    }
                }
                val image = if (capture != null) readSharedPhoto(capture.inputStream())
                    else readSharedPhoto(resolver, requireNotNull(uri), context.packageName)
                val jpeg = File.createTempFile("photo-", ".jpg", inputs)
                temp = jpeg
                jpeg.writeBytes(image.jpeg)
                image.bitmap
            }
            file?.delete()
            photo = preview
            draft = VisionDraft(draft.question, requireNotNull(temp).name)
            temp = null
        } finally {
            capture?.delete()
            temp?.delete()
        }
    }

    fun analyze() {
        val media = file ?: return
        if (!ready || draft.answer != null || draft.question.isBlank() || (!draft.video && photo == null)) return
        run(VisionWork.Analyzing, S.vision_error) {
            checkDestination()
            val answer = app.visionApi.analyze(url, media, draft.question)
            require(answer.response.length <= MAX_ANSWER)
            draft = draft.copy(answer = answer.copy(model = answer.model?.take(128)))
        }
    }

    fun cancel() { task?.cancel() }

    companion object {
        const val MAX_ANSWER = 24_000
    }
}
