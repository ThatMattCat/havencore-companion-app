package ai.havencore.companion.ui.kiosk

import ai.havencore.companion.R
import ai.havencore.companion.R.string as S
import ai.havencore.companion.pairing.AlertKind
import ai.havencore.companion.pairing.RoomAlert
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import java.time.Instant
import java.util.Date

@Composable
internal fun AlertPanel(
    room: String, event: RoomAlert, waiting: Int, camera: Boolean, hills: Boolean,
    caption: String?, stop: () -> Unit, fetch: suspend () -> Bitmap, dismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val security = event.kind == AlertKind.Security
    val (icon, title) = when (event.kind) {
        AlertKind.Doorbell -> Icons.Rounded.Doorbell to S.alert_door
        AlertKind.Camera -> Icons.Rounded.Videocam to S.camera_alert_room
        AlertKind.Security -> Icons.Rounded.Shield to S.alert_security
        AlertKind.Reminder -> Icons.Rounded.Notifications to S.alert_reminder
    }
    val time = DateFormat.getTimeFormat(LocalContext.current).format(Date.from(event.start))
    var viewing by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val open = camera && viewing
    if (open) LifecycleResumeEffect(event.id) {
        val job = scope.launch {
            try {
                while (isActive && Instant.now() < event.end) {
                    val image = fetch()
                    ensureActive()
                    if (Instant.now() >= event.end) break
                    frame = image
                    delay(2_000)
                }
            } catch (e: Exception) {
                ensureActive()
                frame = null
                failed = true
                viewing = false
            }
        }
        onPauseOrDispose {
            job.cancel()
            frame = null
            viewing = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            val tablet = maxWidth >= Layout.ReadingWidth && maxHeight >= Hero.Disc * 4
            val wide = tablet && maxWidth >= Layout.ReadingWidth + Hero.Disc * 2
            val pad = if (wide) Space.xxl else Space.lg
            if (hills && !open) Hills(Modifier.matchParentSize(), colors.background.luminance() < .5f, low = true)
            val view: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier, contentAlignment = Alignment.Center) {
                    val image = frame
                    if (image == null) {
                        Surface(Modifier.aspectRatio(1.6f), shape = MaterialTheme.shapes.extraLarge,
                            color = colors.secondaryContainer) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Space.md, Alignment.CenterVertically)) {
                                LoadingState(Modifier.size(Layout.TouchTarget))
                                Text(label(S.alert_loading), style = type.titleLarge, textAlign = TextAlign.Center)
                            }
                        }
                    } else {
                        Image(image.asImageBitmap(), label(S.alert_image, event.message),
                            Modifier.aspectRatio(image.width.toFloat() / image.height).clip(MaterialTheme.shapes.extraLarge))
                    }
                }
            }
            Row(Modifier.fillMaxSize().padding(pad), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xxl, Alignment.CenterHorizontally)) {
                if (open && wide) view(Modifier.weight(1.5f).fillMaxHeight())
                Column(if (open && wide) Modifier.weight(1f).fillMaxHeight()
                    else Modifier.widthIn(max = Layout.ReadingWidth).fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.lg, Alignment.CenterVertically)) {
                        Text(label(S.room_metadata, room, time), style = type.titleLarge,
                            color = colors.secondary, textAlign = TextAlign.Center)
                        if (!open) {
                            val (disc, ink) = when (event.kind) {
                                AlertKind.Camera -> colors.primaryContainer to colors.onPrimaryContainer
                                AlertKind.Security -> colors.errorContainer to colors.onErrorContainer
                                AlertKind.Doorbell -> colors.tertiaryContainer to colors.onTertiaryContainer
                                AlertKind.Reminder -> colors.secondaryContainer to colors.onSecondaryContainer
                            }
                            if (tablet) Box(contentAlignment = Alignment.Center) {
                                VoiceHalo(Modifier.size(Hero.Disc))
                                HeroDisc(icon, disc, ink)
                            } else AccentDisc(icon, disc, ink, size = Hero.InnerDisc, iconSize = Hero.Icon)
                        }
                        Column(Modifier.semantics(mergeDescendants = true) {
                            heading()
                            liveRegion = if (security) LiveRegionMode.Assertive else LiveRegionMode.Polite
                        }, horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            Text(label(title), color = if (security) colors.error else colors.primary,
                                style = type.headlineSmall, textAlign = TextAlign.Center)
                            val headline = when {
                                !tablet -> type.headlineLarge
                                open -> type.displaySmall
                                else -> type.displayMedium
                            }
                            Text(event.message, style = headline.copy(lineBreak = LineBreak.Heading),
                                textAlign = TextAlign.Center)
                        }
                        if (open && !wide) view(Modifier.fillMaxWidth().aspectRatio(1.6f))
                        if (open && frame != null) Text(label(S.alert_updates), style = type.titleMedium,
                            textAlign = TextAlign.Center, color = colors.secondary)
                        if (failed) Banner(BannerSeverity.Warning, label(S.alert_failed))
                        if (waiting > 0) StatusPill(pluralStringResource(R.plurals.alert_waiting, waiting, waiting),
                            colors.secondaryContainer, colors.onSecondaryContainer)
                        if (caption != null) {
                            HorizontalDivider()
                            Text(label(S.alert_reply, caption), style = type.titleLarge, textAlign = TextAlign.Center)
                        }
                    }
                    val button = Modifier.widthIn(max = Hero.Disc * 3).fillMaxWidth().heightIn(min = Layout.VoiceControl)
                    if (caption != null) HavenTonalButton(stop, button) {
                        Icon(Icons.Rounded.Stop, null)
                        Spacer(Modifier.width(Space.sm))
                        Text(label(S.alert_stop), style = type.titleMedium)
                    }
                    if (camera) HavenTonalButton({
                        failed = false
                        viewing = !viewing
                    }, button) {
                        Icon(if (open) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam, null)
                        Spacer(Modifier.width(Space.sm))
                        Text(label(if (open) S.alert_hide else S.alert_view), style = type.titleMedium)
                    }
                    HavenButton(dismiss, button) {
                        Icon(Icons.Rounded.Close, null)
                        Spacer(Modifier.width(Space.sm))
                        Text(label(S.alert_dismiss), style = type.titleLarge)
                    }
                }
            }
        }
    }
}
