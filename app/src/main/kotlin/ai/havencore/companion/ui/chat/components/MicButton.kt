package ai.havencore.companion.ui.chat.components

import ai.havencore.companion.R
import ai.havencore.companion.ui.chat.VoiceUi
import ai.havencore.companion.ui.components.VoiceHalo
import ai.havencore.companion.ui.theme.DashboardIcons
import ai.havencore.companion.ui.theme.HavenTokens
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.flow.StateFlow

private const val AMPLITUDE_REFERENCE: Float = 18000f

@Composable
fun MicButton(
    voice: VoiceUi,
    enabled: Boolean,
    amplitudeFlow: StateFlow<Int>,
    onTap: () -> Unit,
    secondary: Boolean,
) {
    val recording = voice == VoiceUi.Recording
    Box(
        modifier = Modifier.size(if (recording) HavenTokens.Layout.VoiceControl else HavenTokens.Layout.TouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        if (recording) {
            val amplitude by amplitudeFlow.collectAsState()
            VoiceHalo(Modifier.matchParentSize(), amplitude / AMPLITUDE_REFERENCE)
        }
        FilledIconButton(onClick = onTap, enabled = enabled, modifier = Modifier.size(HavenTokens.Layout.TouchTarget),
            shape = if (recording) HavenTokens.Radius.pill else MaterialTheme.shapes.small,
            colors = when {
                recording -> IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                )
                secondary -> IconButtonDefaults.filledTonalIconButtonColors()
                else -> IconButtonDefaults.filledIconButtonColors()
            }) {
            Icon(if (recording) Icons.Filled.Stop else DashboardIcons.Mic, stringResource(when (voice) {
                VoiceUi.Recording -> R.string.chat_stop
                VoiceUi.Speaking -> R.string.chat_interrupt
                else -> R.string.chat_mic
            }))
        }
    }
}
