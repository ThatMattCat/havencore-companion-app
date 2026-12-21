package ai.havencore.companion.prototype

import ai.havencore.companion.R.string as S
import ai.havencore.companion.ui.chat.components.UserBubble
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight

@Composable
internal fun VoiceButton(onClick: () -> Unit) {
    FilledIconButton(onClick, Modifier.size(Space.xxl + Space.lg)) {
        Icon(Icons.Rounded.Mic, label(S.demo_mic))
    }
}

@Composable
internal fun Chat(voice: Boolean, denied: Boolean, setVoice: (Boolean) -> Unit, open: (Int) -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(listOf<String>()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val sample = label(S.demo_user)

    Column(Modifier.padding(horizontal = Space.lg)) {
        Heading(S.demo_agent) {
            IconButton(onClick = { open(S.demo_history) }) {
                Icon(Icons.Rounded.History, label(S.demo_history))
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            Text(label(S.demo_chat_time), Modifier.align(Alignment.CenterHorizontally),
                style = MaterialTheme.typography.labelMedium, color = colors.secondary)
            UserBubble(sample)
            Column {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(Space.xs)) {
                    Icon(Icons.Rounded.Schedule, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(Space.sm))
                    Text(label(S.demo_check))
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
                if (expanded) {
                    Text(label(S.demo_reminder), style = MaterialTheme.typography.bodyMedium)
                    Text(label(S.demo_scene), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(Space.md))
                }
                Text(label(S.demo_answer))
            }
            UserBubble(label(S.demo_followup))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Halo()
                Text(label(S.demo_agent), style = MaterialTheme.typography.titleMedium)
            }
            Text(label(S.demo_script), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            FilledTonalButton(onClick = { open(S.demo_studio) }) {
                Icon(Icons.Rounded.GraphicEq, null)
                Spacer(Modifier.width(Space.sm))
                Text(label(S.demo_to_studio))
            }
            sent.forEach { UserBubble(it) }
            if (sent.isNotEmpty()) {
                Text(label(S.demo_local), style = MaterialTheme.typography.bodySmall, color = colors.secondary)
                LaunchedEffect(sent.size) { scroll.scrollTo(scroll.maxValue) }
            }
        }
        if (voice && !denied) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm)) {
                Column(Modifier.padding(Space.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                    Halo()
                    Text(label(S.demo_listening), style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton(onClick = { setVoice(false) }) { Text(label(S.demo_cancel)) }
                        Button(onClick = {
                            draft = listOf(draft, sample).filter { it.isNotBlank() }.joinToString(" ")
                            setVoice(false)
                        }) { Text(label(S.demo_insert)) }
                    }
                }
            }
        } else {
            if (voice) Banner(BannerSeverity.Error, label(S.demo_denied),
                actionLabel = label(S.demo_dismiss), onAction = { setVoice(false) })
            Row(
                Modifier.fillMaxWidth().padding(vertical = Space.sm),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), maxLines = 3,
                    shape = MaterialTheme.shapes.extraLarge, placeholder = { Text(label(S.demo_ask)) })
                if (draft.isBlank()) {
                    VoiceButton { setVoice(true) }
                } else {
                    FilledIconButton(onClick = {
                        sent = sent + draft.trim()
                        draft = ""
                    }) { Icon(Icons.Rounded.ArrowUpward, label(S.demo_send)) }
                }
            }
        }
    }
}
