package ai.havencore.companion.ui.today

import ai.havencore.companion.pairing.AutomationPage
import ai.havencore.companion.net.AgendaItem
import ai.havencore.companion.net.AutonomyRun
import ai.havencore.companion.net.TodaySnapshot
import java.time.Instant
import java.time.format.DateTimeParseException

internal fun String?.asInstant(): Instant? = try {
    this?.let { Instant.parse(it) }
} catch (_: DateTimeParseException) {
    null
}

internal data class Upcoming(val item: AgendaItem, val due: Instant)

internal class TodayFeed(
    val snapshot: TodaySnapshot, val baseUrl: String,
    val page: AutomationPage? = null, val issue: Int? = null,
) {
    private val runs = snapshot.recent.orEmpty()
        .filterNot { it.kind == "warmup" }
        .distinctBy { it.id }
        .sortedByDescending { it.triggeredAt.asInstant() }

    // The awaiting list includes older decisions outside the recent window.
    // A completed row can race a pending snapshot. Never show it as pending.
    private val settled = runs.filterNot { it.status == "awaiting_confirmation" }
    val pending: List<AutonomyRun> = (snapshot.awaiting ?: runs)
        .filter { it.status == "awaiting_confirmation" }
        .filterNot { run -> settled.any { it.id == run.id } }
        .distinctBy { it.id }
        .sortedByDescending { it.triggeredAt.asInstant() }

    // Mirror the engine timeout sweep only for a known item. The server
    // remains authoritative even after this estimated deadline passes.
    fun deadline(run: AutonomyRun): Instant? {
        run.deadline.asInstant()?.let { return it }
        val item = snapshot.items?.find { it.id == run.itemId } ?: return null
        val seconds = item.config?.timeoutSeconds ?: 300
        return run.triggeredAt.asInstant()?.plusSeconds(seconds.toLong())
    }

    val upcoming = snapshot.items.orEmpty()
        .filter { it.enabled && it.kind != "warmup" }
        .mapNotNull { item -> item.nextFireAt.asInstant()?.let { Upcoming(item, it) } }
        .sortedBy { it.due }
        .take(5)

    val recent = settled.take(10)
    val proposals = snapshot.proposals.orEmpty().distinctBy { it.id }
    val suggestionCount = snapshot.pendingCount ?: proposals.size
    val empty = pending.isEmpty() && upcoming.isEmpty() && recent.isEmpty() && suggestionCount == 0
}
