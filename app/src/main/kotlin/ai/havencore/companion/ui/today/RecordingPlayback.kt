package ai.havencore.companion.ui.today

import ai.havencore.companion.pairing.*
import androidx.compose.runtime.*

internal data class RecordingMode(
    val boxes: Boolean = false, val labels: Boolean = false, val overview: Boolean = false,
) {
    val annotated get() = boxes || labels || overview
}

internal class RecordingPlayback(
    val index: RecordingIndex, val mode: RecordingMode, val paths: List<MemberPath>,
    val path: MemberPath?, val target: Int, val clip: VisitMedia.Clip?, play: Boolean,
) {
    val part = index.partAt(target)
    val interval = part?.let { index.parts[it] }
    val offset = interval?.let { target - it[0] }
    var playing by mutableStateOf(play && clip != null)
    var frame by mutableStateOf<Int?>(null)
        private set

    fun picture(ptsUs: Long) {
        val range = interval ?: return
        val elapsed = ptsUs / 1000
        frame = if (ptsUs >= 0 && elapsed < range[1] - range[0]) range[0] + elapsed.toInt() else null
    }

    fun changed(fresh: RecordingIndex, options: RecordingMode, overview: List<MemberPath>): Boolean =
        index.parts != fresh.parts || index.gaps != fresh.gaps ||
            mode.annotated && options.annotated && mode.labels == options.labels && index.strokes != fresh.strokes ||
            mode.overview && options.overview && paths != overview
}
