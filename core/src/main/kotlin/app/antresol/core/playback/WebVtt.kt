package app.antresol.core.playback

import java.util.Locale

/**
 * WebVTT helpers for side-loaded subtitles. The server's cue times are file times; when an HLS
 * session starts at `startSec` the cues must move by `-startSec` to line up with player time.
 */
object WebVtt {
    private val TIMING = Regex("""^(\s*)(\S+)(\s+-->\s+)(\S+)(.*)$""")

    /**
     * Shifts every cue by [offsetMs] (negative moves cues earlier). Cues that end before 0 are
     * dropped and cues that straddle 0 start at 0. Headers, styles and notes are kept as they are.
     */
    fun shift(vtt: String, offsetMs: Long): String {
        if (offsetMs == 0L) return vtt
        val blocks = vtt.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n{2,}"))
        val out = ArrayList<String>(blocks.size)
        for (block in blocks) {
            val lines = block.split('\n')
            val timingLine = lines.indexOfFirst { it.contains("-->") }
            val match = if (timingLine >= 0) TIMING.find(lines[timingLine]) else null
            if (match == null) {
                out += block
                continue
            }
            val (lead, startText, arrow, endText, settings) = match.destructured
            val start = parseTimestamp(startText)
            val end = parseTimestamp(endText)
            if (start == null || end == null) {
                out += block
                continue
            }
            val newEnd = end + offsetMs
            if (newEnd <= 0) continue
            val newStart = (start + offsetMs).coerceAtLeast(0)
            val shifted = lead + formatTimestamp(newStart) + arrow + formatTimestamp(newEnd) + settings
            out += lines.toMutableList().also { it[timingLine] = shifted }.joinToString("\n")
        }
        return out.joinToString("\n\n")
    }

    /** Whether a cue of [vtt] is on screen at some moment of [fromMs, toMs] (file times). */
    fun hasCue(vtt: String, fromMs: Long, toMs: Long): Boolean {
        for (line in vtt.lineSequence()) {
            val match = TIMING.find(line) ?: continue
            val start = parseTimestamp(match.groupValues[2]) ?: continue
            val end = parseTimestamp(match.groupValues[4]) ?: continue
            if (start <= toMs && end >= fromMs) return true
        }
        return false
    }

    /** How far behind and ahead of the playhead a text the player holds should have cues. */
    const val NEAR_BEHIND_MS = 5_000L
    const val NEAR_AHEAD_MS = 60_000L

    /** Where the player's text should still have cues ahead: from this far to [NEAR_AHEAD_MS] (a reload takes seconds). */
    const val HORIZON_MS = 20_000L

    /**
     * Whether giving a player that holds [loaded] (the text it was last given, null for none) the
     * [fresh] text of a track the server delivers in parts brings it cues it lacks around [atMs] (file
     * time). Loading restarts the stream, so it is done only when it helps: the text the player holds
     * has no cue in the stretch ahead of the playhead ([HORIZON_MS] to [NEAR_AHEAD_MS], before it runs
     * out under the viewer) or none near it at all (after a seek), and the fresh one has. (The text
     * asked for last time is not the one the player holds: it may be ahead of it.)
     */
    fun reloadHelps(loaded: String?, fresh: String, atMs: Long): Boolean {
        val held = loaded.orEmpty()
        fun lacks(from: Long, to: Long) = !hasCue(held, atMs + from, atMs + to) && hasCue(fresh, atMs + from, atMs + to)
        return lacks(-NEAR_BEHIND_MS, NEAR_AHEAD_MS) || lacks(HORIZON_MS, NEAR_AHEAD_MS)
    }

    /** Parses `hh:mm:ss.ttt` or `mm:ss.ttt` into milliseconds. */
    fun parseTimestamp(text: String): Long? {
        val parts = text.trim().split(':')
        if (parts.size !in 2..3) return null
        val secParts = parts.last().split('.', ',')
        val seconds = secParts[0].toLongOrNull() ?: return null
        val millis = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
        val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
        val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0L
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis
    }

    fun formatTimestamp(ms: Long): String {
        val total = ms.coerceAtLeast(0)
        return String.format(
            Locale.ROOT, "%02d:%02d:%02d.%03d",
            total / 3_600_000, (total / 60_000) % 60, (total / 1000) % 60, total % 1000,
        )
    }
}
