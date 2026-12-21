package ai.havencore.companion.ui.chat.components

import ai.havencore.companion.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@Composable
fun AutoSpeakToggle(autoSpeak: Boolean, onToggle: () -> Unit) {
    IconToggleButton(checked = autoSpeak, onCheckedChange = { onToggle() }) {
        Icon(if (autoSpeak) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
            stringResource(R.string.chat_auto))
    }
}
