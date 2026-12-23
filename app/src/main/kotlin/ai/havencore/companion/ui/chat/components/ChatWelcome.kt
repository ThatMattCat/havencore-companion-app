package ai.havencore.companion.ui.chat.components

import ai.havencore.companion.R
import ai.havencore.companion.ui.components.LakeBackdrop
import ai.havencore.companion.ui.theme.*
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign

@Composable
internal fun ChatWelcome(draft: Boolean, starters: Boolean, onDraft: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val showStarters = starters && !draft
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Leave room for the prompts and let the content scroll independently of the input.
        val artHeight = minOf(maxWidth * .95f, maxHeight * (if (showStarters) .55f else .68f) / scale)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(artHeight), contentAlignment = BiasAlignment(0f, -.4f)) {
                LakeBackdrop(Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to colors.background.copy(.22f), .28f to Color.Transparent,
                    .76f to Color.Transparent, 1f to colors.background,
                )))
                Selene(Modifier.size(minOf(Hero.Disc, artHeight * .46f)))
            }
            Column(Modifier.padding(horizontal = Space.xl, vertical = Space.md),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.chat_empty), style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center)
                val hint = when {
                    draft -> R.string.chat_draft_hint
                    showStarters -> R.string.chat_starters
                    else -> R.string.chat_hint
                }
                Text(stringResource(hint), Modifier.padding(top = Space.sm),
                    style = MaterialTheme.typography.bodyMedium, color = colors.secondary, textAlign = TextAlign.Center)
                if (showStarters) {
                    Spacer(Modifier.height(Space.xl))
                    Starter(Icons.Rounded.CalendarToday, colors.primary, stringResource(R.string.chat_plan), onDraft)
                    HorizontalDivider()
                    Starter(Icons.Rounded.Restaurant, colors.tertiary, stringResource(R.string.chat_meal), onDraft)
                    HorizontalDivider()
                    Starter(Icons.Rounded.Edit, colors.mint, stringResource(R.string.chat_write), onDraft)
                }
            }
        }
    }
}

@Composable
private fun Starter(icon: ImageVector, tint: Color, text: String, onDraft: (String) -> Unit) {
    Row(Modifier.fillMaxWidth()
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.chat_add_draft)) { onDraft(text) }
        .heightIn(min = HavenTokens.Layout.TouchTarget).padding(horizontal = Space.sm, vertical = Space.lg),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Icon(icon, null, Modifier.size(Space.xl), tint = tint)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(Icons.AutoMirrored.Rounded.CallMade, null, Modifier.size(Space.xl), tint = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun Selene(modifier: Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * .255f
        with(SeleneArt) {
            drawCircle(Brush.radialGradient(listOf(lilac.copy(.6f), lilac.copy(0f))))
            drawCircle(pearl.copy(.36f), r * 1.34f, style = Stroke(HavenTokens.Layout.Border.toPx()))
            drawCircle(pearl, r * .055f, center + Offset(-.8f * r, -1.07f * r))
            drawCircle(Brush.linearGradient(.1f to ice, .35f to lilac, .62f to violet, 1f to rose,
                start = center - Offset(r, r), end = center + Offset(r, r)), r)
            drawCircle(Brush.radialGradient(listOf(shadow, shadow.copy(0f)),
                center + Offset(.22f * r, .28f * r), 1.1f * r), r)
            drawCircle(Brush.radialGradient(0f to highlight, .18f to pearl, 1f to pearl.copy(0f),
                center = center - Offset(.48f * r, .58f * r), radius = .85f * r), r)
        }
    }
}
