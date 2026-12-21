package ai.havencore.companion.ui.studio

import ai.havencore.companion.AppContainer
import ai.havencore.companion.R.string as S
import ai.havencore.companion.net.*
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable

@Serializable
internal data class ImageOptions(val seed: String = "", val steps: String = "") {
    val validSeed get() = seed.isEmpty() || (seed.toLongOrNull() ?: -1) >= 0
    val validSteps get() = steps.isEmpty() || (steps.toIntOrNull() ?: 0) in 1..100
    val valid get() = validSeed && validSteps
}

@Serializable
internal data class Artwork(
    val grant: ImageGrant,
    val index: Int,
    val elapsed: Long,
    val local: String = UUID.randomUUID().toString() + ".png",
)

@Serializable
internal data class ImageDraft(
    val prompt: String = "",
    val options: ImageOptions = ImageOptions(),
    val aspectRatio: String = "1:1",
    val suggestion: String? = null,
    val undo: String? = null,
    val pending: ImageGrant? = null,
    val results: List<Artwork> = emptyList(),
    val selected: Int = 0,
    val viewing: Boolean = false,
)

internal class ImageViewModel(app: AppContainer, url: String, saved: SavedStateHandle) :
    MediaStudio(app, url, "comfy") {
    private val api = ImageApi(app.http, url, app.imageKey)
    private val outputs = cache("image-output")
    var draft: ImageDraft by mutableStateOf(saved.editor(ImageDraft()) { draft })
        private set
    var submitting by mutableStateOf(false)
        private set
    var elapsed by mutableLongStateOf(0L)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var exportFeedback by mutableStateOf<Int?>(null)
    private var rewrite: Job? = null
    var enhancing by mutableStateOf(false)
        private set
    var enhanceFailed by mutableStateOf(false)
        private set
    val sizes get() = health.value?.aspect_ratios.orEmpty()
    val supportsEnhance get() = health.value?.enhance == true
    val supportedRatio get() = draft.aspectRatio == "1:1" || sizes.any { it.ratio == draft.aspectRatio }
    val busy get() = submitting || draft.pending != null
    val canEnhance get() = !busy && !enhancing && ready && supportsEnhance &&
        supportedRatio && draft.prompt.isNotBlank()
    val canSubmit get() = !busy && !enhancing && draft.suggestion == null && ready &&
        supportedRatio && draft.prompt.isNotBlank() && draft.options.valid

    fun edit(prompt: String = draft.prompt, options: ImageOptions = draft.options, ratio: String = draft.aspectRatio) {
        if (busy || prompt.length > 4000) return
        val changed = prompt != draft.prompt
        if (changed || ratio != draft.aspectRatio) discard()
        draft = draft.copy(prompt = prompt, options = options, aspectRatio = ratio,
            undo = if (changed) null else draft.undo)
    }

    fun enhance() {
        if (!canEnhance || draft.viewing) return
        val source = draft
        enhanceFailed = false
        enhancing = true
        rewrite = viewModelScope.launch {
            try {
                checkDestination()
                val result = api.enhance(source.prompt, source.aspectRatio)
                checkDestination()
                ensureActive()
                draft = draft.copy(suggestion = result)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                enhanceFailed = true
            } finally {
                if (isActive) enhancing = false
            }
        }
    }

    fun discard() {
        rewrite?.cancel()
        enhancing = false
        enhanceFailed = false
        draft = draft.copy(suggestion = null)
    }

    fun revise(text: String) {
        if (!enhancing && draft.suggestion != null && text.length <= 4000) {
            draft = draft.copy(suggestion = text)
        }
    }

    fun accept() {
        val text = draft.suggestion?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (enhancing || busy) return
        enhanceFailed = false
        draft = draft.copy(prompt = text, undo = draft.prompt, suggestion = null)
    }

    fun undo() {
        if (busy || enhancing) return
        val original = draft.undo ?: return
        discard()
        draft = draft.copy(prompt = original, undo = null)
    }

    fun view(show: Boolean, index: Int = draft.selected) {
        if (saving || busy || enhancing || index !in draft.results.indices) return
        exportFeedback = null
        draft = draft.copy(viewing = show, selected = index)
    }

    fun submit() {
        if (!canSubmit || draft.viewing) return
        val options = draft.options
        val args = ImageRequest(draft.prompt.trim(), options.seed.toLongOrNull(), options.steps.toIntOrNull(),
            draft.aspectRatio)
        submitting = true
        error = null
        elapsed = 0L
        viewModelScope.launch {
            try {
                checkDestination()
                draft = draft.copy(pending = api.submit(args))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A dropped reply may mean that a job was queued. Never replay this POST.
                error = S.image_submit_error
            } finally {
                submitting = false
            }
        }
    }

    // Owned by the resumed screen. Re-entry and process restoration only repeat GETs.
    suspend fun follow(grant: ImageGrant) {
        try {
            while (draft.pending == grant) {
                checkDestination()
                val job = api.status(grant)
                if (draft.pending != grant) return
                elapsed = job.elapsed
                when (job.status) {
                    "pending" -> delay(1500)
                    "done" -> {
                        if (job.images.isEmpty() || job.images.size > MAX_RESULTS ||
                            job.images.indices.any { job.images[it].url != grant.output(it) }) {
                            finishError(S.image_no_results)
                            return
                        }
                        val images = job.images.indices.map { Artwork(grant, it, job.elapsed) }
                        draft = draft.copy(pending = null, viewing = true, selected = 0,
                            results = (images + draft.results).take(MAX_RESULTS))
                    }
                    "error" -> finishError(S.image_job_error)
                    else -> error("Unknown job state")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (draft.pending != grant) return
            if (e is StudioHttpError && e.code in listOf(401, 403, 404)) finishError(S.image_expired)
            else error = S.image_poll_error
        }
    }

    private fun finishError(reason: Int) {
        draft = draft.copy(pending = null)
        error = reason
    }

    fun retryStatus() { error = null }

    fun stopTracking() {
        draft = draft.copy(pending = null)
        error = S.image_stopped
    }

    fun file(art: Artwork) = File(outputs, art.local)

    /** Download only visible results. Strip embedded workflow and prompt data before export. */
    suspend fun load(art: Artwork): Bitmap = withContext(Dispatchers.IO) {
        val file = file(art)
        if (file.isFile) return@withContext decode(file)
        checkDestination()
        outputs.mkdirs()
        val raw = File.createTempFile("download-", null, context.cacheDir)
        val png = File.createTempFile("clean-", null, outputs)
        try {
            api.download(art.grant, art.index, raw)
            val bitmap = decode(raw)
            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            ensureActive()
            check(png.renameTo(file))
            bitmap
        } finally {
            raw.delete()
            png.delete()
        }
    }

    private fun decode(input: File): Bitmap {
        val data = java.nio.ByteBuffer.wrap(input.readBytes())
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(data)) { decoder, info, _ ->
            require(!info.isAnimated && info.mimeType == "image/png")
            require(info.size.width.toLong() * info.size.height <= 8_000_000 &&
                maxOf(info.size.width, info.size.height) <= 4096)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    fun save(file: File, uri: Uri) {
        if (saving || file != file(draft.results[draft.selected])) return
        saving = true
        exportFeedback = null
        viewModelScope.launch {
            try {
                saveMedia(context, file, uri)
                exportFeedback = S.image_saved
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                exportFeedback = S.image_save_error
            } finally {
                saving = false
            }
        }
    }

    companion object {
        const val MAX_RESULTS = 12
    }
}
