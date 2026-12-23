package ai.havencore.companion.ui.components

import ai.havencore.companion.R
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight

/** Same reading width and inset ownership as Home, including when embedded in its Chat tab. */
@Composable
internal fun CompanionScreen(
    title: String,
    onBack: (() -> Unit)?,
    backLabel: String = stringResource(R.string.home_back),
    close: Boolean = false,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = HavenTokens.Layout.ReadingWidth).fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = Space.sm, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(if (close) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack, backLabel)
                        }
                    } else {
                        HavenMark(Modifier.padding(horizontal = Space.sm))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, Modifier.semantics { heading() },
                            style = if (LocalDensity.current.fontScale > 1.15f) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary)
                    }
                    actions()
                }
                HorizontalDivider()
                content()
            }
        }
    }
}

@Composable
internal fun HavenMark(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.ic_haven_mark), contentDescription = null,
        modifier = modifier.size(HavenTokens.Hero.Icon))
}
