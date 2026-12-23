package ai.havencore.companion.ui.components

import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.action
import ai.havencore.companion.ui.theme.onAction
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/** Dashboard actions keep Material's touch targets, disabled colors, focus and ripple. */
@Composable
internal fun HavenButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.small,
    colors: ButtonColors? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Button(onClick, modifier, enabled, shape,
        colors = colors ?: ButtonDefaults.buttonColors(scheme.action, scheme.onAction),
        contentPadding = contentPadding, content = content)
}

@Composable
internal fun HavenOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.small,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedButton(onClick, modifier, enabled, shape,
        border = BorderStroke(HavenTokens.Layout.Border, scheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(scheme.surface, scheme.primary),
        contentPadding = contentPadding, content = content)
}

@Composable
internal fun HavenTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.small,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(onClick, modifier, enabled, shape, contentPadding = contentPadding, content = content)
}
