package ai.havencore.companion.ui.chat.components

import ai.havencore.companion.R
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.ui.theme.SeleneArt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign

@Composable
internal fun ChatWelcome(draft: Boolean) {
    Column(Modifier.fillMaxSize().padding(horizontal = Space.lg), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        val glow = MaterialTheme.colorScheme.primary
        Canvas(Modifier.size(Hero.Disc)) {
            val r = Hero.InnerDisc.toPx() / 2
            with(SeleneArt) {
                drawCircle(Brush.radialGradient(listOf(glow.copy(.32f), glow.copy(0f))))
                drawCircle(Brush.linearGradient(.1f to ice, .35f to lilac, .62f to violet, 1f to rose,
                    start = center - Offset(r, r), end = center + Offset(r, r)), r)
                drawCircle(Brush.radialGradient(listOf(shadow, shadow.copy(0f)),
                    center + Offset(.22f * r, .28f * r), 1.1f * r), r)
                drawCircle(Brush.radialGradient(0f to highlight, .18f to pearl, 1f to pearl.copy(0f),
                    center = center - Offset(.48f * r, .58f * r), radius = .85f * r), r)
            }
        }
        Text(stringResource(R.string.chat_empty), style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center)
        Text(stringResource(if (draft) R.string.chat_draft_hint else R.string.chat_hint),
            Modifier.padding(top = Space.sm), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
    }
}
