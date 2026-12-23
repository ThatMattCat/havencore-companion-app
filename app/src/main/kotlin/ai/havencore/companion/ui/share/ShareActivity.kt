package ai.havencore.companion.ui.share

import ai.havencore.companion.HavenCoreApp
import ai.havencore.companion.MainActivity
import ai.havencore.companion.R
import ai.havencore.companion.data.ThemeMode
import ai.havencore.companion.ui.components.Banner
import ai.havencore.companion.ui.components.BannerSeverity
import ai.havencore.companion.ui.components.CompanionScreen
import ai.havencore.companion.ui.components.ErrorState
import ai.havencore.companion.ui.components.HavenButton
import ai.havencore.companion.ui.components.LoadingState
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenCoreTheme
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.resolveDarkTheme
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Isolate incoming SEND intents from MainActivity's push and microphone extras. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = (application as HavenCoreApp).container
        if (app.display.active.value) {
            finish()
            return
        }
        lifecycleScope.launch {
            app.display.active.first { it }
            finish()
        }
        val factory = viewModelFactory {
            initializer { ShareViewModel(app, intent, getString(R.string.share_prompt)) }
        }
        setContent {
            val theme by app.settings.themeModeFlow.collectAsStateWithLifecycle(ThemeMode.System)
            val dynamic by app.settings.dynamicColorFlow.collectAsStateWithLifecycle(false)
            val vm: ShareViewModel = viewModel(factory = factory)
            HavenCoreTheme(darkTheme = resolveDarkTheme(theme), dynamicColor = dynamic) {
                ShareReview(vm, cancel = { finish() }) {
                    val id = app.reviewedDrafts.prepare(vm.draft)
                    startActivity(Intent(this, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(MainActivity.EXTRA_DRAFT_ID, id)
                    })
                    finish()
                }
            }
        }
    }
}

@Composable
private fun ShareReview(vm: ShareViewModel, cancel: () -> Unit, openDraft: () -> Unit) {
    CompanionScreen(stringResource(R.string.share_title), cancel, stringResource(R.string.share_cancel), close = true) {
        when (vm.phase) {
            ShareViewModel.Phase.Loading -> LoadingState()
            ShareViewModel.Phase.Invalid -> ErrorState(
                stringResource(R.string.share_invalid), stringResource(R.string.share_supported),
            )
            ShareViewModel.Phase.Unconfigured -> ErrorState(
                stringResource(R.string.share_setup), stringResource(R.string.share_setup_body),
            )
            else -> ShareEditor(vm, openDraft)
        }
    }
}

@Composable
private fun ShareEditor(vm: ShareViewModel, openDraft: () -> Unit) {
    val draft = vm.phase == ShareViewModel.Phase.Draft
    val busy = vm.phase == ShareViewModel.Phase.Analyzing
    val colors = MaterialTheme.colorScheme
    val action = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(HavenTokens.Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(HavenTokens.Spacing.lg)) {
        StatusPill(stringResource(when {
            draft -> R.string.share_ready
            busy -> R.string.share_sent
            else -> R.string.share_local
        }), colors.primaryContainer, colors.onPrimaryContainer)
        vm.photo?.let { photo ->
            Image(
                bitmap = photo.bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.share_preview),
                modifier = Modifier.fillMaxWidth().heightIn(max = HavenTokens.Hero.Disc * 2)
                    .clip(MaterialTheme.shapes.large),
            )
        }
        if (draft) {
            Text(stringResource(R.string.share_review), style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(vm.draft, { vm.draft = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.share_draft)) },
                minLines = 5, maxLines = 12, shape = MaterialTheme.shapes.large)
            HavenButton(onClick = openDraft, enabled = vm.draft.isNotBlank(), modifier = action) {
                Text(stringResource(R.string.share_open_chat))
                Spacer(Modifier.width(HavenTokens.Spacing.sm))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
            }
        } else {
            OutlinedTextField(vm.question, { vm.question = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.share_question)) }, readOnly = busy,
                minLines = 2, maxLines = 6, shape = MaterialTheme.shapes.large)
            // Keep the destination and consent action together even when the keyboard is up.
            if (busy) {
                Banner(BannerSeverity.Progress, stringResource(R.string.share_analyzing))
            } else {
                if (vm.failed) Banner(BannerSeverity.Error, stringResource(R.string.share_failed))
                Banner(BannerSeverity.Info, stringResource(R.string.share_privacy, vm.destination),
                    icon = Icons.Rounded.Info)
                HavenButton(onClick = vm::analyze, enabled = vm.question.isNotBlank(), modifier = action) {
                    Icon(Icons.Rounded.ImageSearch, null)
                    Spacer(Modifier.width(HavenTokens.Spacing.sm))
                    Text(stringResource(R.string.share_analyze))
                }
            }
        }
    }
}
