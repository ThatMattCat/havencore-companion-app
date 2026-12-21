package ai.havencore.companion.ui.studio

import ai.havencore.companion.AppContainer
import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.net.HavenJson
import ai.havencore.companion.net.StudioApi
import ai.havencore.companion.ui.today.HomeSource
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.concurrent.TimeUnit

@Composable
internal fun imageModel(url: String): ImageViewModel {
    val app = (LocalContext.current.applicationContext as HavenCoreApp).container
    return viewModel(key = "image:$url", factory = viewModelFactory {
        initializer { ImageViewModel(app, url, createSavedStateHandle()) }
    })
}

@Composable
internal fun visionModel(url: String): VisionViewModel {
    val app = (LocalContext.current.applicationContext as HavenCoreApp).container
    return viewModel(key = "vision:$url", factory = viewModelFactory {
        initializer { VisionViewModel(app, url, createSavedStateHandle()) }
    })
}

/** Keep only bounded editor state and private cache handles in the server-specific back stack. */
internal inline fun <reified T> SavedStateHandle.editor(initial: T, crossinline current: () -> T): T {
    val restored = get<android.os.Bundle>("editor")?.getString("json")?.let {
        runCatching { HavenJson.decodeFromString<T>(it) }.getOrNull()
    }
    setSavedStateProvider("editor") { bundleOf("json" to HavenJson.encodeToString(current())) }
    return restored ?: initial
}

internal abstract class MediaStudio(
    protected val app: AppContainer,
    protected val url: String,
    service: String,
) : ViewModel() {
    protected val context get() = app.appContext
    val destination = url.toHttpUrlOrNull()?.takeIf {
        it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    }?.toString()?.trimEnd('/')
    val supported = service != "comfy" || ai.havencore.companion.pairing.httpsOrigin(url) != null
    val health = HomeSource(viewModelScope) {
        try {
            destination?.takeIf { supported }?.let { StudioApi(app.http, it).healthy(service).takeIf { ok -> ok } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    val ready get() = health.value == true && !health.failed && !health.refreshing

    protected suspend fun checkDestination() {
        check(destination != null && app.settings.configFlow.first().baseUrl == url &&
            !app.settings.wallDisplayEnabled())
    }

    protected fun cache(name: String) = File(context.cacheDir, name).also { dir ->
        viewModelScope.launch(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }
}
