package ai.havencore.companion.ui.settings

import ai.havencore.companion.R
import ai.havencore.companion.data.ServerConfig
import ai.havencore.companion.pairing.PairingController
import ai.havencore.companion.pairing.httpsOrigin
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.HavenOutlinedButton
import ai.havencore.companion.ui.components.ReceiverSettings
import ai.havencore.companion.ui.components.LocalReceiver
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.theme.HavenTokens
import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PairingCard(controller: PairingController, config: ServerConfig) {
    val state by controller.state.collectAsState()
    var invite by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf(false) }
    SettingsCard(Icons.Default.PhonelinkLock, stringResource(R.string.pair_title), expandable = false) {
        state.id?.let {
            Text(stringResource(R.string.pair_saved, state.label.orEmpty()))
            Text(state.origin.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.pair_id, it), style = MaterialTheme.typography.bodySmall)
        }
        state.message?.let {
            val info = it == R.string.pair_verified || it == R.string.pair_removed
            Banner(if (info) BannerSeverity.Info else BannerSeverity.Error, stringResource(it))
        }
        if (state.busy) {
            Banner(BannerSeverity.Progress, stringResource(R.string.pair_pending))
        } else if (invite) {
            InvitationForm(config, { invite = false }) { origin, label, code ->
                invite = false
                controller.enroll(origin, label, code)
            }
        } else if (state.id == null && !state.unreadable) {
            Text(stringResource(R.string.pair_intro), style = MaterialTheme.typography.bodyMedium)
            HavenOutlinedButton(onClick = { invite = true }) { Text(stringResource(R.string.pair_start)) }
        } else {
            val id = state.id
            if (id != null && state.origin == httpsOrigin(config.baseUrl)) {
                DisplayManagementButton(controller, checkNotNull(state.origin), id)
                ReceiverSettings(state.audio) { controller.setReceiver(id, it) }
                if (state.audio.enabled) {
                    val status = LocalReceiver.current?.status ?: R.string.audio_paused
                    Banner(BannerSeverity.Info, stringResource(status))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(HavenTokens.Spacing.sm)) {
                if (!state.unreadable) {
                    HavenOutlinedButton(onClick = controller::verify) { Text(stringResource(R.string.pair_check)) }
                }
                TextButton(onClick = { forget = true }) {
                    Text(stringResource(R.string.pair_forget), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (forget) AlertDialog(
        onDismissRequest = { forget = false },
        title = { Text(stringResource(R.string.pair_question)) },
        text = { Text(stringResource(R.string.pair_local)) },
        dismissButton = { TextButton(onClick = { forget = false }) { Text(stringResource(R.string.pair_cancel)) } },
        confirmButton = {
            TextButton(onClick = { forget = false; controller.forget() }) {
                Text(stringResource(R.string.pair_forget), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InvitationForm(config: ServerConfig, cancel: () -> Unit, submit: (String, String, String) -> Unit) {
    var address by remember { mutableStateOf(httpsOrigin(config.baseUrl).orEmpty()) }
    var label by remember { mutableStateOf(config.deviceName) }
    // Never put an invitation in saved instance state.
    var code by remember { mutableStateOf("") }
    val origin = httpsOrigin(address)
    val validLabel = label.trim().length in 1..120 && label.none { it.isISOControl() }
    BackHandler(onBack = cancel)
    val window = (LocalContext.current as Activity).window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val alreadySecure = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose { if (!alreadySecure) window.clearFlags(flag) }
    }
    Text(stringResource(R.string.pair_scope), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.pair_identity), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(R.string.pair_reminders), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.pair_origin)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        isError = address.isNotBlank() && origin == null,
    )
    if (origin == null) Text(stringResource(R.string.pair_hint), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.pair_label)) }, singleLine = true,
        isError = !validLabel,
    )
    OutlinedTextField(code, { code = it.trim() }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.pair_code)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
    if (origin != null) {
        Banner(BannerSeverity.Info, stringResource(R.string.pair_destination, origin), icon = Icons.Default.PhonelinkLock)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HavenTokens.Spacing.sm)) {
        HavenButton(
            enabled = origin != null && validLabel && code.isNotEmpty() && code.all { it in '!'..'~' },
            onClick = { origin?.let { submit(it, label.trim(), code) } },
        ) { Text(stringResource(R.string.pair_confirm)) }
        TextButton(onClick = cancel) { Text(stringResource(R.string.pair_cancel)) }
    }
}
