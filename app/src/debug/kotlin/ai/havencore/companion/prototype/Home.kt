package ai.havencore.companion.prototype

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak

@Composable
internal fun Home(feed: Feed, pinned: Boolean, open: (Int) -> Unit, retry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val stale = feed == Feed.Stale
    Column(Modifier.padding(horizontal = Space.lg)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Heading(S.demo_brand) {
                IconButton(onClick = { open(S.demo_settings) }) {
                    Icon(Icons.Rounded.Settings, label(S.demo_settings))
                }
            }
            when (feed) {
                Feed.Loading -> Banner(BannerSeverity.Progress, label(S.demo_loading))
                Feed.Failed -> ErrorState(label(S.demo_error), label(S.demo_error_body), retry,
                    retryLabel = label(S.demo_retry))
                else -> {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = Space.md),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        Text(label(S.demo_date), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        Text(label(if (stale) S.demo_stale else S.demo_updated),
                            style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                    }
                    if (stale) {
                        Banner(BannerSeverity.Warning, label(S.demo_offline),
                            actionLabel = label(S.demo_retry), onAction = retry)
                        Spacer(Modifier.height(Space.md))
                    }
                    Spotlight(feed, open)
                    Row(
                        Modifier.fillMaxWidth().padding(top = Space.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label(S.demo_schedule), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { open(S.demo_routines) }) { Text(label(S.demo_routines)) }
                    }
                    when (feed) {
                        Feed.Empty -> Text(label(S.demo_none), color = colors.secondary)
                        Feed.Partial -> Banner(BannerSeverity.Error, label(S.demo_partial),
                            actionLabel = label(S.demo_retry), onAction = retry)
                        else -> {
                            Event(S.demo_time_one, S.demo_reminder, Icons.Rounded.NotificationsNone)
                            Event(S.demo_time_two, S.demo_scene, Icons.Rounded.Lightbulb)
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = Space.md), color = colors.outlineVariant)
                    if (pinned) {
                        Text(label(S.demo_pinned), style = MaterialTheme.typography.titleMedium)
                        Destination(S.demo_studio, Icons.Rounded.GraphicEq, open)
                    }
                    Text(label(S.demo_explore), Modifier.padding(top = Space.xl, bottom = Space.sm),
                        style = MaterialTheme.typography.titleMedium)
                    if (feed != Feed.Empty) {
                        Destination(S.demo_recent, Icons.Rounded.ChatBubbleOutline, open, S.demo_resume)
                    }
                    Destination(S.demo_rooms, Icons.Rounded.Devices, open, S.demo_room_summary)
                    Destination(S.demo_memory, Icons.Rounded.Layers, open)
                    Destination(S.demo_tools, Icons.Rounded.Build, open)
                    Destination(S.demo_system, Icons.Rounded.MonitorHeart, open,
                        if (stale) S.demo_stale else S.demo_services)
                    Destination(S.demo_metrics, Icons.Rounded.Insights, open)
                }
            }
        }
        Surface(
            shape = HavenTokens.Radius.pill, color = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer, modifier = Modifier.padding(vertical = Space.sm),
        ) {
            Row(Modifier.padding(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable { open(S.demo_recent) }.minimumInteractiveComponentSize()
                        .padding(horizontal = Space.lg),
                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ChatBubbleOutline, null)
                    Text(label(S.demo_ask))
                }
                VoiceButton { open(S.demo_mic) }
            }
        }
    }
}

@Composable
private fun Spotlight(feed: Feed, open: (Int) -> Unit) {
    val quiet = feed == Feed.Empty
    val stale = feed == Feed.Stale
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer.copy(alpha = .50f),
        contentColor = colors.onBackground) {
        Box(Modifier.fillMaxWidth()) {
            // A protected point of light. The rings fade before the text column.
            Canvas(Modifier.size(HavenTokens.Hero.Disc).align(Alignment.TopEnd)) {
                val point = Offset(size.width * .64f, size.height * .36f)
                val radius = size.minDimension
                drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = .24f),
                    colors.primary.copy(alpha = 0f)), point, radius * .8f), radius, point)
                repeat(6) { i ->
                    drawCircle(colors.primary.copy(alpha = .42f - i * .065f),
                        radius * (.12f + i * .098f), point, style = Stroke(radius * .01f))
                }
                drawCircle(if (quiet) colors.primary else colors.tertiary, radius * .067f, point)
            }
            Column(Modifier.padding(Space.xl), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                Row(
                    Modifier.fillMaxWidth(.74f),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(label(when {
                        stale -> S.demo_previous
                        quiet -> S.demo_quiet
                        else -> S.demo_pending
                    }), if (quiet || stale) colors.secondaryContainer else colors.tertiaryContainer,
                        if (quiet || stale) colors.onSecondaryContainer else colors.onTertiaryContainer)
                    if (!quiet && !stale) Text(label(S.demo_expiry), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                }
                Text(label(if (quiet) S.demo_recent else S.demo_question), Modifier.fillMaxWidth(.88f),
                    style = MaterialTheme.typography.headlineLarge.copy(lineBreak = LineBreak.Heading),
                    fontWeight = FontWeight.SemiBold)
                Text(label(if (quiet) S.demo_quiet_detail else S.demo_evidence),
                    style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading))
                Button(onClick = { open(if (quiet) S.demo_recent else S.demo_run) }) {
                    Text(label(if (quiet) S.demo_resume else S.demo_review))
                    Spacer(Modifier.width(Space.sm))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(ButtonDefaults.IconSize))
                }
            }
        }
    }
}

@Composable
private fun Event(time: Int, title: Int, icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        Text(label(time), style = MaterialTheme.typography.labelLarge, color = colors.secondary)
        AccentDisc(icon, colors.secondaryContainer, colors.onSecondaryContainer)
        Text(label(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}
