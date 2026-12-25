package ai.havencore.companion.ui.today

import ai.havencore.companion.pairing.EventClip
import ai.havencore.companion.pairing.EventError
import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.EOFException
import kotlinx.coroutines.delay

/** What the event screen needs from a video player. Tests replace Media3 with their own. */
internal interface EventPlayer : AutoCloseable {
    /** The first picture is on screen. */
    val ready: Boolean
    val buffering: Boolean
    /** Asked to play and not yet at the end. */
    val playing: Boolean
    val ended: Boolean
    /** Milliseconds. Zero until the clip's length is known. */
    val duration: Long
    /** Width over height. Zero until the picture size is known. */
    val ratio: Float
    val position: Long
    fun play()
    fun pause()
    fun seek(position: Long)
    @Composable fun Output(zoom: EventZoom, modifier: Modifier)

    /** Reports the position for as long as the caller listens, often enough to draw over the picture. */
    suspend fun follow(report: (Long) -> Unit) {
        while (true) {
            report(position)
            delay(100)
        }
    }
}

/** Builds a player at a position. The last argument reports one refusal or failure on the main thread. */
internal typealias EventPlayers = (Context, EventClip, Long, Boolean, (EventError) -> Unit) -> EventPlayer

/** Fit, pinch and pan for a wide picture inside a viewport. Sizes are in pixels.
 * At scale one the whole picture is visible. A camera panorama is far wider than a phone. */
@Stable
internal class EventZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set
    var viewport by mutableStateOf(IntSize.Zero)
        private set
    private var ratio by mutableFloatStateOf(16f / 9)
    val zoomed get() = scale > 1.01f

    private fun fitted(): Size {
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        if (width <= 0f || height <= 0f) return Size.Zero
        return if (width / height > ratio) Size(height * ratio, height) else Size(width, width / ratio)
    }

    /** The scale at which the picture covers the viewport. */
    val fill: Float
        get() {
            val fit = fitted()
            return if (fit.width <= 0f) 1f else maxOf(viewport.width / fit.width, viewport.height / fit.height)
        }

    fun layout(size: IntSize, picture: Float) {
        viewport = size
        if (picture > 0f) ratio = picture
        clamp()
    }

    /** Keeps the picture under the fingers in place while it grows or moves. */
    fun transform(centroid: Offset, drag: Offset, zoom: Float) {
        val next = (scale * zoom).coerceIn(1f, MaxScale)
        val point = centroid - Offset(viewport.width / 2f, viewport.height / 2f)
        pan = point - (point - pan) * (next / scale) + drag
        scale = next
        clamp()
    }

    /** Double tap or the zoom button. Covers the viewport around a point, then returns to the whole picture. */
    fun toggle(point: Offset? = null) {
        if (zoomed) return reset()
        val target = fill.takeIf { it > 1.2f } ?: 2.5f
        transform(point ?: Offset(viewport.width / 2f, viewport.height / 2f), Offset.Zero, target / scale)
    }

    fun reset() {
        scale = 1f
        pan = Offset.Zero
    }

    private fun clamp() {
        val fit = fitted()
        val x = ((fit.width * scale - viewport.width) / 2f).coerceAtLeast(0f)
        val y = ((fit.height * scale - viewport.height) / 2f).coerceAtLeast(0f)
        pan = Offset(pan.x.coerceIn(-x, x), pan.y.coerceIn(-y, y))
    }

    /** Where the picture is drawn inside the viewport. */
    fun frame(): Rect {
        val fit = fitted()
        val width = fit.width * scale
        val height = fit.height * scale
        val left = (viewport.width - width) / 2f + pan.x
        val top = (viewport.height - height) / 2f + pan.y
        return Rect(left, top, left + width, top + height)
    }

    private companion object {
        const val MaxScale = 8f
    }
}

/** Two fingers always zoom. One finger pans only a zoomed picture, so the page still scrolls
 * over a clip at its normal size. Taps stay with the tap detector. */
internal suspend fun PointerInputScope.zoomGestures(zoom: EventZoom) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    var moved = Offset.Zero
    var active = false
    do {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } > 1) {
            active = true
        } else if (!active && zoom.zoomed) {
            moved += event.calculatePan()
            active = moved.getDistance() > viewConfiguration.touchSlop
        }
        val centroid = event.calculateCentroid(useCurrent = false)
        if (active && centroid.isSpecified) {
            zoom.transform(centroid, event.calculatePan(), event.calculateZoom())
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        }
    } while (event.changes.any { it.pressed })
}

// Media3 only knows this name. The event and the credential stay in the paired client.
private const val ClipUri = "https://event.invalid/video.mp4"

/** Reads the clip through the paired client. Media3 reopens at a byte position to seek
 * and after a dropped connection. */
@androidx.annotation.OptIn(UnstableApi::class)
private class ClipSource(private val clip: EventClip, private val refused: (EventError) -> Unit) : BaseDataSource(true) {
    private var part: EventClip.Part? = null
    private var remaining = 0L
    private var uri: Uri? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val found = try {
            clip.open(dataSpec.position, dataSpec.length)
        } catch (e: EventError) {
            // A refusal will not change on a retry. Tell the screen now.
            refused(e)
            throw e
        }
        part = found
        remaining = found.length
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = checkNotNull(part).read(buffer, offset, minOf(length.toLong(), remaining).toInt())
        // The server ends a transfer early when access is withdrawn. The reopen is then refused.
        if (count < 0) throw EOFException()
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri() = uri

    override fun close() {
        uri = null
        part?.close()
        part = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

/** No disk cache, analytics, recording or public HTTP data source. The clip has no sound. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class Media3EventPlayer(
    context: Context, private val clip: EventClip, start: Long, play: Boolean,
    private val failure: (EventError) -> Unit,
) : EventPlayer {
    private val main = Handler(Looper.getMainLooper())
    // A 3840 pixel clip is large. Hold at most this much of it in memory.
    private val player = ExoPlayer.Builder(context).setUsePlatformDiagnostics(false)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 20_000, 500, 1_500)
            .setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false).build())
        .build()
    private var texture: TextureView? = null
    private var failed = false
    override var ready by mutableStateOf(false)
        private set
    override var buffering by mutableStateOf(true)
        private set
    override var playing by mutableStateOf(play)
        private set
    override var ended by mutableStateOf(false)
        private set
    override var duration by mutableLongStateOf(0L)
        private set
    override var ratio by mutableFloatStateOf(0f)
        private set
    override val position get() = player.currentPosition.coerceAtLeast(0)

    init {
        player.volume = 0f
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onRenderedFirstFrame() {
                ready = true
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!tracks.isEmpty && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)) fail(EventError(415))
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = update()

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) duration = player.duration.coerceAtLeast(0)
                update()
            }

            override fun onPlayerError(error: PlaybackException) {
                var cause: Throwable? = error
                while (cause != null && cause !is EventError) cause = cause.cause
                // Reading problems are in the 2000s. Anything else is the container or the decoder.
                fail(cause as? EventError ?: EventError(if (error.errorCode in 2000..2999) 0 else 415))
            }
        })
        val data = DataSource.Factory { ClipSource(clip) { e -> main.post { fail(e) } } }
        player.setMediaSource(ProgressiveMediaSource.Factory(data).createMediaSource(MediaItem.fromUri(ClipUri)), start)
        player.playWhenReady = play
        player.prepare()
    }

    private fun update() {
        val state = player.playbackState
        ended = state == Player.STATE_ENDED
        buffering = state == Player.STATE_BUFFERING
        playing = player.playWhenReady && !ended
    }

    private fun fail(error: EventError) {
        if (failed) return
        failed = true
        failure(error)
    }

    override fun play() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.play()
    }

    override fun pause() = player.pause()

    override fun seek(position: Long) {
        player.seekTo(position.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE))
    }

    /** Once for every screen refresh while the picture moves. A paused clip is only watched for a seek.
     * The position is the player's own clock, so it is right at any playback speed. */
    override suspend fun follow(report: (Long) -> Unit) {
        while (true) {
            report(position)
            if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) withFrameNanos { } else delay(50)
        }
    }

    @Composable
    override fun Output(zoom: EventZoom, modifier: Modifier) {
        AndroidView(factory = {
            TextureView(it).also { view ->
                texture = view
                player.setVideoTextureView(view)
            }
        }, modifier = modifier, update = { view ->
            // The view fills the viewport and stretches the picture over itself. Place it instead.
            val frame = zoom.frame()
            val size = zoom.viewport
            if (size.width > 0 && size.height > 0) view.setTransform(Matrix().apply {
                setScale(frame.width / size.width, frame.height / size.height)
                postTranslate(frame.left, frame.top)
            })
            view.keepScreenOn = playing
        }, onRelease = { view ->
            if (texture === view) {
                player.clearVideoTextureView(view)
                texture = null
            }
        })
    }

    override fun close() {
        failed = true
        main.removeCallbacksAndMessages(null)
        texture?.visibility = View.INVISIBLE
        texture = null
        player.clearVideoSurface()
        player.release()
        clip.close()
    }
}
