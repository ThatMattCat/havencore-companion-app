package ai.havencore.companion.ui.share

import ai.havencore.companion.AppContainer
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class ShareViewModel(
    private val container: AppContainer,
    intent: Intent,
    initialQuestion: String,
) : ViewModel() {
    enum class Phase { Loading, Unconfigured, Invalid, Preview, Analyzing, Draft }

    var phase by mutableStateOf(Phase.Loading)
        private set
    var question by mutableStateOf(initialQuestion)
    var draft by mutableStateOf("")
    var photo by mutableStateOf<SharedPhoto?>(null)
        private set
    var destination by mutableStateOf("")
        private set
    var failed by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            val url = container.settings.configFlow.first().baseUrl.toHttpUrlOrNull()?.takeIf {
                it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
            }
            if (url == null || container.settings.wallDisplayEnabled()) {
                phase = Phase.Unconfigured
                return@launch
            }
            destination = url.toString().trimEnd('/')
            try {
                require(intent.action == Intent.ACTION_SEND)
                if (intent.type == "text/plain") {
                    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
                    require(!text.isNullOrEmpty() && text.length <= 32_000)
                    draft = text
                    phase = Phase.Draft
                } else {
                    require(intent.type?.startsWith("image/") == true)
                    val uri = requireNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                    val ctx = container.appContext
                    photo = withContext(Dispatchers.IO) { readSharedPhoto(ctx.contentResolver, uri, ctx.packageName) }
                    phase = Phase.Preview
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                phase = Phase.Invalid
            }
        }
    }

    fun analyze() {
        val image = photo ?: return
        if (phase != Phase.Preview || question.isBlank()) return
        phase = Phase.Analyzing
        failed = false
        viewModelScope.launch {
            try {
                draft = container.visionApi.ask(destination, image.jpeg, question)
                phase = Phase.Draft
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                phase = Phase.Preview
            }
        }
    }
}
