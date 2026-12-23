package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.ui.studio.*
import ai.havencore.companion.ui.theme.*
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp

@Composable
internal fun Create(open: (Destination) -> Unit, studio: StudioViewModel,
                    image: ImageViewModel, vision: VisionViewModel) {
    CheckServices(studio.speech, studio.recognition, image.health, vision.health)
    SpeakerControls(studio.speakers)
    val ink = HavenDarkColors
    val covers = listOf(
        Cover(Destination.Speech, R.drawable.studio_wave, ink.primary, studio.speech,
            studio.speech.value?.capabilities?.provider),
        Cover(Destination.Transcribe, R.drawable.studio_quill, ink.mint, studio.recognition),
        Cover(Destination.Image, R.drawable.studio_bloom, SeleneArt.rose, image.health),
        Cover(Destination.Vision, R.drawable.studio_lens, ink.blue, vision.health),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth / LocalDensity.current.fontScale < HavenTokens.Layout.StatPairMin
        val artHeight = minOf((maxWidth - Space.md) * .45f, HavenTokens.Layout.DetailHeight)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.md)) {
            for (pair in covers.chunked(if (stacked) 1 else 2)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    for (cover in pair) StudioCover(cover, stacked, artHeight,
                        Modifier.weight(1f).fillMaxHeight()) { open(cover.destination) }
                }
            }
            Text(stringResource(R.string.home_share), Modifier.padding(vertical = Space.sm),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class Cover(
    val destination: Destination,
    @DrawableRes val art: Int,
    val accent: Color,
    val service: HomeSource<*>,
    val provider: String? = null,
)

@Composable
private fun StudioCover(cover: Cover, stacked: Boolean, artHeight: Dp, modifier: Modifier, open: () -> Unit) {
    val ink = HavenDarkColors
    val type = MaterialTheme.typography
    val paper = ink.surface
    val service = cover.service
    val status = when {
        service.refreshing -> ink.secondary
        service.failed -> ink.tertiary
        service.value != null -> ink.mint
        else -> ink.secondary
    }
    Surface(onClick = open, modifier = modifier, color = paper, contentColor = ink.onSurface,
        shape = MaterialTheme.shapes.large, border = BorderStroke(HavenTokens.Layout.Border, cover.accent.copy(.28f))) {
        Box {
            val photo = if (stacked) Modifier.matchParentSize().wrapContentSize(Alignment.CenterEnd)
                .fillMaxWidth(.5f).fillMaxHeight() else Modifier.fillMaxWidth().height(artHeight)
            Box(photo) {
                Image(painterResource(cover.art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(if (stacked) {
                    Brush.horizontalGradient(0f to paper, .36f to paper.copy(.78f), .9f to Color.Transparent)
                } else {
                    Brush.verticalGradient(.60f to Color.Transparent, 1f to paper)
                }))
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                listOf(Color.Transparent, cover.accent.copy(.09f)))))
            val width = if (stacked) .7f else 1f
            Column(Modifier.fillMaxWidth(width).fillMaxHeight()
                .padding(top = if (stacked) Space.lg else artHeight - Space.xs, bottom = Space.lg)
                .padding(horizontal = Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(stringResource(cover.destination.title), Modifier.weight(1f), style = type.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Box(Modifier.size(Space.sm).background(status, HavenTokens.Radius.pill))
                    Text(serviceLabel(service, cover.provider), style = type.labelMedium, color = ink.inverseSurface)
                }
            }
        }
    }
}
