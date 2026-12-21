package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.*
import android.content.Context
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import kotlinx.coroutines.*
import java.io.IOException

internal enum class CameraStatus(val label: Int) {
    Hidden(S.camera_preview_hidden), Off(S.camera_off), Snapshot(S.camera_snapshot),
    Unsupported(S.camera_unsupported), Unavailable(S.room_unavailable), Connecting(S.camera_connecting),
    Live(S.camera_live), Paused(S.camera_paused), Stalled(S.camera_stalled), Denied(S.camera_denied)
}

internal interface CameraDecoder : AutoCloseable {
    val lastFrame: Long?
    fun start(stream: CameraStream, failure: (IOException) -> Unit)
    @Composable fun Output(modifier: Modifier)
}

/** No audio focus, disk cache, analytics, recording or public HTTP data source. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class HlsCameraDecoder(context: Context) : CameraDecoder {
    private val player = ExoPlayer.Builder(context).setUsePlatformDiagnostics(false).build()
    private var texture: TextureView? = null
    private var ratio by mutableFloatStateOf(16f / 9)
    @Volatile private var rendered = false
    @Volatile override var lastFrame: Long? = null
        private set

    override fun start(stream: CameraStream, failure: (IOException) -> Unit) {
        val data = DataSource.Factory {
            ByteArrayDataSource { uri ->
                try {
                    stream.read(uri.toString())
                } catch (e: IOException) {
                    // Fail even if the decoder still has buffered video.
                    failure(e)
                    throw IOException("Live view ended")
                }
            }
        }
        val source = HlsMediaSource.Factory(data)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
            .createMediaSource(MediaItem.fromUri(StreamRoot + "master.m3u8"))
        player.volume = 0f
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setForceLowestBitrate(true).build()
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
            override fun onRenderedFirstFrame() {
                rendered = true
                lastFrame = SystemClock.elapsedRealtime()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) failure(IOException())
            }
            override fun onPlayerError(error: PlaybackException) = failure(IOException())
        })
        player.setVideoFrameMetadataListener { _, _, _, _ ->
            if (rendered) lastFrame = SystemClock.elapsedRealtime()
        }
        player.setMediaSource(source)
        player.prepare()
        player.play()
    }

    @Composable override fun Output(modifier: Modifier) {
        Box(modifier, contentAlignment = Alignment.Center) {
            AndroidView(factory = {
                TextureView(it).also { view ->
                    texture = view
                    player.setVideoTextureView(view)
                }
            }, modifier = Modifier.aspectRatio(ratio), onRelease = { view ->
                if (texture === view) {
                    player.clearVideoTextureView(view)
                    texture = null
                }
            })
        }
    }

    override fun close() {
        texture?.visibility = View.INVISIBLE
        texture = null
        player.clearVideoSurface()
        player.release()
    }
}

/** One visible tile. Renew only after dropping the old surface and checking
 * the current dashboard and local opt-in again. */
internal class CameraPlayback(
    private val controller: DisplayController, private val room: Dashboard, private val id: String,
) {
    var status by mutableStateOf(CameraStatus.Connecting)
        private set
    var decoder by mutableStateOf<CameraDecoder?>(null)
        private set
    private var stream: CameraStream? = null

    fun clear() {
        stream?.close()
        stream = null
        decoder?.close()
        decoder = null
    }

    suspend fun run(context: Context) {
        try {
            while (currentCoroutineContext().isActive) {
                status = CameraStatus.Connecting
                val lease = controller.stream(room, id)
                stream = lease
                withContext(Dispatchers.IO) { lease.open() }
                val failed = CompletableDeferred<IOException>()
                val video = controller.decoder(context)
                decoder = video
                video.start(lease) { failed.complete(it) }
                val start = SystemClock.elapsedRealtime()
                val end = start + lease.remainingMillis.coerceAtMost(300_000)
                while (true) {
                    val now = SystemClock.elapsedRealtime()
                    val remaining = minOf(end - now, lease.remainingMillis)
                    if (remaining <= 0) break
                    val frame = video.lastFrame
                    if (now - (frame ?: start) >= 12_000) throw IOException()
                    if (frame != null) status = CameraStatus.Live
                    val error = withTimeoutOrNull(minOf(remaining, 250L)) { failed.await() }
                    if (error != null) throw error
                }
                clear()
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val code = (e as? StreamError)?.status
            status = when (code) {
                401, 403, 409 -> CameraStatus.Denied
                404, 410 -> CameraStatus.Unavailable
                422 -> if (e.detail == "snapshot_only") CameraStatus.Snapshot else CameraStatus.Unsupported
                else -> CameraStatus.Stalled
            }
            if (code != null && status == CameraStatus.Denied) controller.streamDenied(room, code)
        } finally {
            clear()
        }
    }
}
