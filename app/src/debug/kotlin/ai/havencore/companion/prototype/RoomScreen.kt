package ai.havencore.companion.prototype

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens.Hero
import ai.havencore.companion.ui.theme.HavenTokens.Layout
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import ai.havencore.companion.voice.MicLevelHero
import ai.havencore.companion.voice.SpeakingBars
import ai.havencore.companion.voice.ThinkingDots
import ai.havencore.companion.ui.kiosk.Hills
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
internal fun RoomScreen(
    panel: Panel, garden: Boolean, microphone: Boolean, audio: Boolean, show: (Panel) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val room = label(if (garden) S.kiosk_garden else S.kiosk_kitchen)
    var first by remember { mutableStateOf(true) }
    var second by remember { mutableStateOf(false) }
    if (panel == Panel.Idle) {
        Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = label(S.kiosk_wake)) {
            show(Panel.Home)
        }) {
            ClockLandscape(idle = true)
        }
        return
    }
    if (panel != Panel.Home) {
        VoiceSample(panel, room, show)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val wide = maxWidth >= Layout.ReadingWidth * 1.4f && LocalDensity.current.fontScale <= 1.35f
        val gutter = if (wide) Space.xxl else Space.lg
        val columnHeight = maxOf(Hero.Disc * 4, maxHeight - Layout.VoiceControl - gutter * 3)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(gutter),
            verticalArrangement = Arrangement.spacedBy(gutter),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = Layout.VoiceControl),
                horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                HavenMark()
                Text(room, Modifier.weight(1f).semantics { heading() },
                    style = if (wide) type.headlineLarge else type.titleLarge, fontWeight = FontWeight.SemiBold)
                IconButton({ show(Panel.Idle) }, Modifier.size(Layout.TouchTarget)) { Icon(Icons.Rounded.Bedtime, label(S.kiosk_idle)) }
                IconButton({ show(Panel.Pin) }, Modifier.size(Layout.TouchTarget)) { Icon(Icons.Rounded.Lock, label(S.kiosk_settings)) }
            }
            val controls: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Icon(Icons.Rounded.Thermostat, null, Modifier.size(Hero.Icon), tint = colors.primary)
                    Text(label(S.kiosk_reading), style = type.headlineLarge, fontWeight = FontWeight.Medium)
                    Text(label(S.kiosk_humidity), style = type.titleMedium, color = colors.secondary)
                }
                Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surface,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.xl)) {
                        Text(label(S.kiosk_lighting), Modifier.semantics { heading() },
                            style = type.titleMedium, color = colors.secondary)
                        Light(if (garden) S.kiosk_ceiling else S.kiosk_counter, Icons.Rounded.Lightbulb, first) { first = it }
                        HorizontalDivider(color = colors.outlineVariant)
                        Light(if (garden) S.kiosk_lamp else S.kiosk_table, Icons.Rounded.Light, second) { second = it }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Icon(Icons.Rounded.Speaker, null, tint = colors.secondary)
                    Text(label(if (audio) S.kiosk_playback else S.kiosk_silent),
                        style = type.titleMedium, color = colors.secondary)
                }
                Button({ show(Panel.Listen) }, Modifier.fillMaxWidth().heightIn(min = Hero.InnerDisc),
                    enabled = microphone, shape = MaterialTheme.shapes.extraLarge,
                    colors = ButtonDefaults.buttonColors(
                        disabledContainerColor = colors.surfaceVariant,
                        disabledContentColor = colors.onSurfaceVariant,
                    )) {
                    Icon(if (microphone) Icons.Rounded.Mic else Icons.Rounded.MicOff, null)
                    Spacer(Modifier.width(Space.md))
                    Text(label(if (microphone) S.demo_ask else S.kiosk_disabled), style = type.titleLarge)
                }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.xxl)) {
                    Surface(Modifier.weight(1f).heightIn(min = columnHeight), shape = MaterialTheme.shapes.extraLarge,
                        color = colors.primaryContainer) { ClockLandscape(idle = false) }
                    Column(Modifier.weight(1f).heightIn(min = columnHeight),
                        verticalArrangement = Arrangement.SpaceBetween) {
                        controls()
                    }
                }
            } else {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                    color = colors.primaryContainer) { ClockLandscape(idle = false) }
                controls()
            }
        }
    }
}

@Composable
private fun Light(name: Int, icon: ImageVector, on: Boolean, change: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change)
        .heightIn(min = Hero.InnerDisc).padding(vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
        AccentDisc(icon, if (on) colors.primaryContainer else colors.secondaryContainer,
            if (on) colors.onPrimaryContainer else colors.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(label(name), style = MaterialTheme.typography.titleLarge)
            Text(label(if (on) S.kiosk_on else S.kiosk_off), style = MaterialTheme.typography.bodyLarge,
                color = colors.secondary)
        }
        Switch(on, null)
    }
}

@Composable
private fun ClockLandscape(idle: Boolean) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val ink = if (idle) colors.primary else colors.onPrimaryContainer
    val night = colors.background.luminance() < .5f
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Hills(Modifier.matchParentSize(), night)
        Column(
            (if (idle) Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()) else Modifier).padding(Space.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(label(S.kiosk_calendar), textAlign = TextAlign.Center,
                style = if (idle) type.headlineMedium else type.titleLarge)
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                // Keep all four digits on one line even with a large system font.
                val target = type.displayLarge.fontSize * (if (idle) 3f else 2f)
                val limit = with(LocalDensity.current) { (maxWidth / 2.6f).toSp() }
                val size = if (target < limit) target else limit
                Text(label(S.kiosk_clock), color = ink, fontWeight = FontWeight.Medium,
                    style = type.displayLarge.copy(fontSize = size, lineHeight = size * 1.1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Icon(if (night) Icons.Rounded.NightsStay else Icons.Rounded.WbSunny, null)
                Text(label(S.kiosk_weather), style = type.titleLarge)
            }
            if (idle) Text(label(S.kiosk_wake), Modifier.padding(top = Space.xl),
                style = type.titleMedium, color = colors.secondary)
            Spacer(Modifier.height(if (idle) Hero.Disc else Hero.InnerDisc))
        }
    }
}

@Composable
private fun VoiceSample(phase: Panel, room: String, show: (Panel) -> Unit) {
    LaunchedEffect(phase) {
        when (phase) {
            Panel.Think -> {
                delay(1400)
                show(Panel.Reply)
            }
            Panel.Reply -> {
                delay(4500)
                show(Panel.Home)
            }
            else -> Unit
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Hills(Modifier.matchParentSize(), MaterialTheme.colorScheme.background.luminance() < .5f, low = true)
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Space.xxl),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xl)) {
            Text(room, style = MaterialTheme.typography.titleLarge)
            AnimatedSwap(phase, label = "room voice") { state ->
                val speaking = state == Panel.Reply
                val colors = MaterialTheme.colorScheme
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.lg),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    val (name, phrase) = when (state) {
                        Panel.Listen -> {
                            MicLevelHero(remember { MutableStateFlow(3700) })
                            S.kiosk_listening to S.kiosk_prompt
                        }
                        Panel.Think -> {
                            ThinkingDots()
                            S.kiosk_thinking to S.kiosk_question
                        }
                        else -> {
                            SpeakingBars(active = true)
                            S.kiosk_replying to S.kiosk_response
                        }
                    }
                    StatusPill(label(name), if (speaking) colors.tertiaryContainer else colors.primaryContainer,
                        if (speaking) colors.onTertiaryContainer else colors.onPrimaryContainer)
                    Text(label(phrase), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge)
                }
            }
            if (phase == Panel.Listen) {
                Button({ show(Panel.Think) }, Modifier.heightIn(min = Layout.VoiceControl)) {
                    Text(label(S.kiosk_sample))
                }
            }
            FilledTonalButton({ show(Panel.Home) }, Modifier.heightIn(min = Layout.VoiceControl)) {
                Icon(if (phase == Panel.Reply) Icons.Rounded.Stop else Icons.Rounded.Close, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(if (phase == Panel.Reply) S.kiosk_stop else S.demo_cancel))
            }
        }
    }
}
