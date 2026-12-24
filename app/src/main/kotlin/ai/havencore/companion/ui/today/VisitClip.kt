package ai.havencore.companion.ui.today

import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.VisitMedia
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun ExoPlayer.prepareVisit(clip: VisitMedia.Clip, offset: Long = 0) {
    volume = 0f
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    val source = ProgressiveMediaSource.Factory { ByteArrayDataSource(clip.bytes) }
        .createMediaSource(MediaItem.fromUri("memory:///silent.mp4"))
    setMediaSource(source, offset)
    prepare()
}

internal fun ExoPlayer.seekVisit(offset: Long): Boolean {
    if (offset !in 0 until duration) return false
    pause()
    seekTo(offset)
    return true
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VisitClip(
    clip: VisitMedia.Clip, dismiss: () -> Unit,
    prepare: (ExoPlayer, VisitMedia.Clip, Player.Listener) -> Unit = { player, media, listener ->
        player.addListener(listener)
        player.prepareVisit(media)
    },
    controls: @Composable ((Long) -> Unit) -> Unit = {},
    unsupported: () -> Unit,
) {
    val context = LocalContext.current
    val texture = remember { TextureView(context) }
    var video by remember { mutableStateOf<ExoPlayer?>(null) }
    var ratio by remember { mutableFloatStateOf(16f / 9) }
    var ready by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(clip) {
        try {
            val player = ExoPlayer.Builder(context).setUsePlatformDiagnostics(false).build()
            video = player
            player.setVideoTextureView(texture)
            prepare(player, clip, object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.height > 0 && videoSize.width > 0) {
                        ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    }
                }

                override fun onRenderedFirstFrame() { ready = true }

                override fun onTracksChanged(tracks: Tracks) {
                    if (!tracks.isEmpty && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) unsupported()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    ended = playbackState == Player.STATE_ENDED
                    if (ended && !ready) unsupported()
                }

                override fun onPlayerError(error: PlaybackException) = unsupported()
            })
            player.play()
        } catch (_: Exception) {
            unsupported()
        }
        onPauseOrDispose {
            texture.visibility = View.INVISIBLE
            video?.clearVideoTextureView(texture)
            video?.release()
            video = null
            // Scrolling the viewer out of the list must not auto-replay it on return.
            dismiss()
        }
    }
    LaunchedEffect(ready) {
        if (!ready) {
            delay(12_000)
            unsupported()
        }
    }
    Box(Modifier.fillMaxWidth().heightIn(max = Layout.DetailHeight), contentAlignment = Alignment.Center) {
        AndroidView({ texture }, Modifier.aspectRatio(ratio))
        if (!ready) Banner(BannerSeverity.Progress, label(S.visit_preparing))
    }
    if (ready) HavenButton({
        val player = video ?: return@HavenButton
        if (ended) player.seekTo(0)
        paused = !ended && !paused
        if (paused) player.pause() else player.play()
    }, Modifier.fillMaxWidth()) {
        Text(label(if (ended) S.visit_replay else if (paused) S.visit_resume else S.visit_pause))
    }
    if (ready) controls { offset ->
        if (video?.seekVisit(offset) == true) {
            paused = true
            ended = false
        }
    }
}
