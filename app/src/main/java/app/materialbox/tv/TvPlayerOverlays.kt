package app.materialbox.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SubtitleStyle
import app.materialbox.data.model.MediaKind
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.LanguageOptions
import app.materialbox.player.PlaybackRequest
import app.materialbox.player.TrackMatcher
import app.materialbox.player.TrackType
import app.materialbox.player.VideoController
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Shown over a stream that can't be played. [first] is on the button to try before the others. */
@Composable
internal fun TvPlaybackError(message: String, otherEngine: PlayerEngine, first: FocusRequester, modifier: Modifier, /** Null when there are no other streams. */ onStreams: (() -> Unit)?, onRetry: () -> Unit, onSwitchEngine: () -> Unit) = Column(
    modifier.background(Color.Black.copy(alpha = 0.7f), MaterialTheme.shapes.large).padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text("Playback failed", style = MaterialTheme.typography.titleLarge, color = Color.White)
    Text(message, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 3)
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onStreams != null) TvButton("Switch stream", Icons.Rounded.Layers, primary = true, modifier = Modifier.focusRequester(first), onClick = onStreams)
        TvButton("Try again", Icons.Rounded.Refresh, onClick = onRetry)
        TvButton("Use ${otherEngine.label}", Icons.Rounded.SwapHoriz, modifier = if (onStreams != null) Modifier else Modifier.focusRequester(first), onClick = onSwitchEngine)
    }
}

/** Skips an opening, or goes on to the [next] episode. */
@Composable
internal fun TvCornerButton(label: String, next: Boolean, focus: FocusRequester, modifier: Modifier, /** Hides the button for the rest of what it skips. */ onDismiss: (() -> Unit)?, onClick: () -> Unit) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onDismiss != null) Box(
            Modifier.size(48.dp).tvFocus(shape = CircleShape, onClick = onDismiss).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = Color.White) }
        TvButton(label, if (next) Icons.Rounded.SkipNext else Icons.AutoMirrored.Rounded.ArrowForward, primary = true, modifier = Modifier.focusRequester(focus), onClick = onClick)
    }

/** Audio and subtitles. */
@Composable
internal fun TvTracks(controller: VideoController, request: PlaybackRequest, style: SubtitleStyle, delayMs: Long, onSize: (Int) -> Unit, onDelay: (Long) -> Unit) {
    val container = LocalAppContainer.current
    // Changes show in the list as soon as the player has made them.
    var tracks by remember { mutableStateOf(TrackType.entries.associateWith { controller.tracks(it) }) }
    LaunchedEffect(controller) { while (true) { delay(400); tracks = TrackType.entries.associateWith { controller.tracks(it) } } }
    val languages by container.settings.defaultLanguages.collectAsStateWithLifecycle(initialValue = DefaultLanguages())
    val anime = request.item.kind == MediaKind.ANIME
    TvTrackMenu(
        audio = TrackMatcher.arrange(tracks[TrackType.AUDIO].orEmpty(), LanguageOptions.choice(languages.audio(anime))?.language),
        subtitles = TrackMatcher.arrange(tracks[TrackType.SUBTITLE].orEmpty(), LanguageOptions.choice(languages.subs(anime))?.language),
        sizePercent = style.sizePercent,
        delayMs = delayMs,
        onPick = { type, track ->
            controller.selectTrack(type, track?.id)
            container.appScope.launch { container.settings.rememberTrack(request.item.id, type, TrackMatcher.choiceFor(track)) }
        },
        onSize = onSize,
        onDelay = onDelay,
    )
}
