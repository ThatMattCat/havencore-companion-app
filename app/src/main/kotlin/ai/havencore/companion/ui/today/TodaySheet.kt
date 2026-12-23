package ai.havencore.companion.ui.today

import ai.havencore.companion.R
import ai.havencore.companion.net.AutonomyRun
import ai.havencore.companion.ui.components.*
import ai.havencore.companion.ui.theme.HavenTokens
import ai.havencore.companion.ui.theme.HavenTokens.Spacing as Space
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

internal sealed interface TodayDetail {
    data class Run(val run: AutonomyRun) : TodayDetail
    data object Memories : TodayDetail
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodaySheet(detail: TodayDetail, feed: TodayFeed, stale: Boolean, dismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = HavenTokens.Radius.sheetTop,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = HavenTokens.Elevation.Level2,
        sheetMaxWidth = HavenTokens.Layout.ReadingWidth,
        dragHandle = { DragHandle() },
    ) {
        LazyColumn(
            contentPadding = PaddingValues(HavenTokens.Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(HavenTokens.Spacing.md),
        ) {
            if (stale) item {
                Banner(BannerSeverity.Warning, stringResource(R.string.home_stale, stringResource(R.string.today_title),
                    localTime(feed.snapshot.fetchedAt)))
            }
            when (detail) {
                TodayDetail.Memories -> {
                    item {
                        ReviewHeading(stringResource(R.string.today_review), proposalCount(feed), false)
                        Text(stringResource(R.string.today_review_body), Modifier.padding(top = Space.sm),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                    }
                    items(feed.proposals, key = { it.id }) { memory ->
                        Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            HorizontalDivider(Modifier.padding(bottom = Space.sm))
                            Text(memory.text, style = MaterialTheme.typography.titleMedium)
                            memory.rationale?.takeIf(String::isNotBlank)?.let { Text(it) }
                            memory.proposedAt.asInstant()?.let {
                                Text(localTime(it), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
                is TodayDetail.Run -> {
                    val run = detail.run
                    item {
                        val kind = stringResource(kindLabel(run.kind))
                        ReviewHeading(run.summary?.takeIf(String::isNotBlank) ?: kind,
                            stringResource(statusLabel(run.status)), run.status == "awaiting_confirmation")
                        Text(stringResource(R.string.today_run_metadata, kind, localTime(run.triggeredAt.asInstant())),
                            Modifier.padding(top = Space.sm), color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    run.error?.takeIf(String::isNotBlank)?.let {
                        item { Banner(BannerSeverity.Error, it) }
                    }
                    run.scheduledFor.asInstant()?.let {
                        item { Text(stringResource(R.string.today_scheduled_for, localTime(it))) }
                    }
                    run.completedAt.asInstant()?.let {
                        item { Text(stringResource(R.string.today_finished, localTime(it))) }
                    }
                    if (!run.steps.isNullOrEmpty()) {
                        item { Text(stringResource(R.string.today_steps), style = MaterialTheme.typography.titleMedium) }
                        items(run.steps) { step ->
                            HorizontalDivider(Modifier.padding(bottom = Space.sm))
                            Text(
                                stringResource(
                                    R.string.today_run_metadata,
                                    step.tool ?: stringResource(R.string.today_action),
                                    stringResource(statusLabel(step.outcome)),
                                ),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            step.rationale?.takeIf(String::isNotBlank)?.let { Text(it, Modifier.padding(top = Space.xs)) }
                            step.args?.takeIf { it.isNotEmpty() }?.forEach { (name, value) ->
                                Text(stringResource(R.string.today_run_metadata, name, value.toString()),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                    if (run.status == "awaiting_confirmation") {
                        item { Banner(BannerSeverity.Info, stringResource(R.string.today_decision_body), icon = Icons.Rounded.Info) }
                    }
                }
            }
            item {
                val path = if (detail == TodayDetail.Memories) "memory" else "autonomy"
                val browser = dashboardLink(feed.baseUrl)
                HavenButton(modifier = Modifier.fillMaxWidth().heightIn(min = HavenTokens.Layout.TouchTarget),
                    onClick = { browser(path) }) {
                    Text(stringResource(R.string.today_dashboard))
                    Spacer(Modifier.width(Space.sm))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.home_dashboard))
                }
                TextButton(modifier = Modifier.fillMaxWidth(), onClick = dismiss) {
                    Text(stringResource(R.string.home_close))
                }
            }
        }
    }
}

@Composable
private fun ReviewHeading(title: String, status: String, pending: Boolean) {
    val colors = MaterialTheme.colorScheme
    StatusPill(status, if (pending) colors.tertiaryContainer else colors.primaryContainer,
        if (pending) colors.onTertiaryContainer else colors.onPrimaryContainer)
    Text(title, Modifier.padding(top = Space.md).semantics { heading() },
        style = MaterialTheme.typography.headlineSmall)
}

@StringRes
internal fun kindLabel(kind: String) = when (kind) {
    "briefing" -> R.string.today_briefing
    "reminder" -> R.string.today_reminder
    "watch" -> R.string.today_watch
    "watch_llm" -> R.string.auto_watch_llm
    "warmup" -> R.string.auto_warmup
    "routine" -> R.string.today_routine
    "act" -> R.string.today_action
    "anomaly_sweep" -> R.string.today_sweep
    "memory_review" -> R.string.today_memory_review
    else -> R.string.today_automation
}

@StringRes
internal fun statusLabel(status: String?) = when (status) {
    "ok", "executed" -> R.string.today_done
    "notified" -> R.string.today_notified
    "error", "malformed" -> R.string.today_failed
    "awaiting_confirmation", "pending" -> R.string.today_waiting
    "confirmation_timeout" -> R.string.today_expired
    "confirmation_denied" -> R.string.today_denied
    "scheduled", "coalesced_into_pending_defer" -> R.string.today_scheduled
    "confirming", "in_flight" -> R.string.today_pending
    "skipped_quiet_hours" -> R.string.today_quiet
    "rate_limited", "skipped_rate_limit" -> R.string.today_limited
    "skipped_not_allowed", "skipped_denied", "skipped_trigger_mismatch",
    "skipped_cooldown", "skipped" -> R.string.today_skipped
    else -> R.string.today_unknown
}
