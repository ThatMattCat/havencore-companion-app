package ai.havencore.companion.ui.chat.components

import ai.havencore.companion.R
import ai.havencore.companion.net.ChatEvent
import ai.havencore.companion.ui.components.StatusPill
import ai.havencore.companion.ui.theme.HavenTokens
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

@Composable
fun MetricChips(metric: ChatEvent.Metric) {
    Column(verticalArrangement = Arrangement.spacedBy(HavenTokens.Spacing.xs)) {
        Text(stringResource(R.string.chat_metrics, metric.total_ms, metric.llm_ms, metric.tool_ms_total),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        metric.tool_calls.forEach {
            Text(stringResource(R.string.chat_tool_time, it.name, it.ms), style = MaterialTheme.typography.bodySmall)
        }
        metric.cache_read_tokens?.takeIf { it > 0 }?.let {
            StatusPill(pluralStringResource(R.plurals.chat_cache, it, it), MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}
