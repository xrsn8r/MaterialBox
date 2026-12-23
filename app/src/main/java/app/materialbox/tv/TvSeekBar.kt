package app.materialbox.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.materialbox.data.SkipSegment
import kotlin.math.abs

/** A jump being chosen with the remote: where it started and where it's going. */
data class TvSeek(val from: Long, val to: Long, val committed: Boolean = false) {
    /** "+2:30" */
    val distance get() = (if (to < from) "−" else "+") + formatTime(abs(to - from))

    companion object {
        /** One more press: 10 seconds, growing to a minute the longer the button is held ([repeat]). */
        fun step(current: TvSeek?, position: Long, duration: Long, forward: Boolean, repeat: Int): TvSeek {
            val step = 10_000L * (1 + repeat / 4).coerceAtMost(6)
            // A press right after a jump starts a new one from there.
            val at = current?.to ?: position
            val from = if (current == null || current.committed) at else current.from
            return TvSeek(from, (at + if (forward) step else -step).coerceIn(0, (duration - 1_000).coerceAtLeast(0)))
        }
    }
}

/** What a segment is called on its own: "Opening". */
internal val SkipSegment.Kind.title get() = name.lowercase().replaceFirstChar { it.uppercase() }

/** The timeline. While seeking, the new time is large above it, with how far it is from where you were. */
@Composable
internal fun SeekBar(position: Long, duration: Long, seek: TvSeek?, segments: List<SkipSegment>, modifier: Modifier = Modifier, focused: Boolean) {
    val at = seek?.to ?: position
    fun part(ms: Long) = if (duration > 0) (ms.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column(modifier.fillMaxWidth()) {
        if (seek != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatTime(seek.to), style = MaterialTheme.typography.displayMedium, color = Color.White, modifier = Modifier.alignByBaseline())
                Spacer(Modifier.width(16.dp))
                val inside = segments.firstOrNull { seek.to in it.startMs until it.endMs }?.kind?.title
                Text(listOfNotNull(seek.distance, inside).joinToString(" · "), style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.alignByBaseline())
            }
            Spacer(Modifier.height(10.dp))
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(if (focused || seek != null) 10.dp else 6.dp)
                .then(if (focused) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.25f)),
        ) {
            val width = maxWidth
            Box(Modifier.fillMaxWidth(part(at)).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            // Openings and endings are lighter stretches.
            for (s in segments) if (duration > 0) Box(Modifier.offset(x = width * part(s.startMs)).width(width * (part(s.endMs) - part(s.startMs))).fillMaxHeight().background(Color.White.copy(alpha = 0.45f)))
            // Where you were.
            if (seek != null) Box(Modifier.offset(x = (width * part(seek.from) - 2.dp).coerceIn(0.dp, width - 4.dp)).width(4.dp).fillMaxHeight().background(Color.White))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime(at), color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.weight(1f))
            Text("−" + formatTime((duration - at).coerceAtLeast(0)), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
        }
    }
}

internal fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
