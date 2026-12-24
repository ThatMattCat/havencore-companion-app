package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlin.math.abs

/** One fresh surface per checked seek. The texture and drawing share the
 * fitted rectangle, including after an aspect ratio change at a part cut. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun RecordingVideo(
    view: RecordingPlayback, ended: () -> Unit, unsupported: () -> Unit, overlay: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val texture = remember { TextureView(context) }
    var ratio by remember { mutableFloatStateOf(16f / 9) }
    var rendered by remember { mutableStateOf(false) }
    var valid by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    val interval = checkNotNull(view.interval)
    LifecycleResumeEffect(view) {
        val handler = Handler(Looper.getMainLooper())
        try {
            val output = ExoPlayer.Builder(context).setUsePlatformDiagnostics(false).build()
            player = output
            output.setVideoTextureView(texture)
            output.addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    if (!tracks.isEmpty && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) unsupported()
                }

                override fun onRenderedFirstFrame() { rendered = true }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        valid = abs(output.duration - (interval[1] - interval[0])) <= 1
                        if (!valid) unsupported()
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        if (!rendered || !valid) unsupported() else if (view.playing) ended()
                    }
                }

                override fun onPlayerError(error: PlaybackException) = unsupported()
            })
            // Media3 calls this on the playback thread before the surface
            // release. Use the picture PTS, including on paused exact seeks.
            output.setVideoFrameMetadataListener { ptsUs, releaseNs, _, _ ->
                handler.postDelayed({ view.picture(ptsUs) }, ((releaseNs - System.nanoTime()) / 1_000_000).coerceAtLeast(0))
            }
            output.prepareVisit(checkNotNull(view.clip), checkNotNull(view.offset).toLong())
        } catch (_: Exception) {
            unsupported()
        }
        onPauseOrDispose {
            texture.visibility = View.INVISIBLE
            player?.clearVideoTextureView(texture)
            player?.release()
            handler.removeCallbacksAndMessages(null)
            player = null
        }
    }
    LaunchedEffect(player, view.playing) { player?.playWhenReady = view.playing }
    val ready = valid && rendered && view.frame != null
    LaunchedEffect(ready) {
        if (!ready) {
            delay(12_000)
            unsupported()
        }
    }
    Box(Modifier.aspectRatio(ratio).clipToBounds()) {
        AndroidView({ texture }, Modifier.matchParentSize().graphicsLayer { alpha = if (ready) 1f else 0f })
        if (ready) overlay()
    }
    if (!ready) Banner(BannerSeverity.Progress, label(S.visit_preparing))
}
