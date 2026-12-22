package app.materialbox.tv

import app.materialbox.data.ai.Pick
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage
import kotlin.math.abs

/** Overscan-safe margins for TV screens (Android TV guidelines: 5% sides, about 27 dp top/bottom). */
val TvSideMargin = 32.dp
val TvTopMargin = 27.dp

/**
 * Focus look for anything selectable with the remote: grows slightly and gains a light outline.
 * Cheap on purpose (a scale and a border, no blur or shadows) for the onn's small GPU.
 */
@Composable
private fun focusModifier(shape: Shape, scale: Float, onFocus: (Boolean) -> Unit, onClick: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, tween(120), label = "focus")
    val outline = MaterialTheme.colorScheme.onSurface
    val source = remember { MutableInteractionSource() }
    return Modifier
        .graphicsLayer { scaleX = s; scaleY = s }
        .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
        .then(if (focused) Modifier.border(3.dp, outline, shape) else Modifier)
        .clip(shape)
        // OK / Enter on the remote. Handled here, above the focus node, so the press always arrives.
        .onKeyEvent { ev ->
            val select = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
            if (select && ev.type == KeyEventType.KeyUp) onClick()
            select
        }
        // One accessibility node per item, holding its text, focus and click.
        .semantics(mergeDescendants = true) { role = Role.Button; onClick(label = null) { onClick(); true } }
        // Always focusable (not only in non-touch mode), so air mice and touch-capable boxes keep D-pad focus.
        .focusable(interactionSource = source)
        // Taps (touch screens, air mice). A single focus target, so the D-pad never stops twice per item.
        .pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) }
}

@Composable
fun Modifier.tvFocus(
    shape: Shape = MaterialTheme.shapes.large,
    scale: Float = 1.06f,
    onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit,
): Modifier = this.then(focusModifier(shape, scale, onFocus, onClick))

/** A pill button for the remote: filled when [primary], softer when [selected] (a choice); inverts when focused. */
@Composable
fun TvButton(
    text: String,
    icon: ImageVector? = null,
    primary: Boolean = false,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val bg = when {
        focused -> cs.onSurface
        primary -> cs.primary
        selected -> cs.secondaryContainer
        else -> cs.surfaceContainerHighest
    }
    val fg = when {
        focused -> cs.surface
        primary -> cs.onPrimary
        selected -> cs.onSecondaryContainer
        else -> cs.onSurface
    }
    Row(
        modifier
            .tvFocus(CircleShape, scale = 1.05f, onFocus = { focused = it }, onClick = onClick)
            .background(bg, CircleShape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(text, color = fg, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/** Poster card (2:3). Reports focus so Home can show the title in its hero. */
@Composable
fun TvPosterCard(item: MediaItem, onFocus: () -> Unit, onClick: () -> Unit, width: Dp = 116.dp) {
    Column(Modifier.width(width)) {
        Box(
            Modifier
                .width(width)
                .height(width * 1.5f)
                .tvFocus(onFocus = { if (it) onFocus() }, onClick = onClick)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (item.poster != null) {
                AsyncImage(item.poster, item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(item.title, Modifier.align(Alignment.Center).padding(8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 3)
            }
        }
    }
}

/** Landscape card for Continue watching: artwork, episode, and a progress bar. */
@Composable
fun TvContinueCard(entry: WatchEntry, onFocus: () -> Unit, onClick: () -> Unit) {
    val art = entry.item.background ?: entry.item.poster
    Column(Modifier.width(216.dp)) {
        Box(
            Modifier
                .width(216.dp)
                .height(122.dp)
                .tvFocus(onFocus = { if (it) onFocus() }, onClick = onClick)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (art != null) AsyncImage(art, entry.item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                Text(entry.item.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(entry.episodeLabel, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                ProgressLine(entry.progress, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(modifier.height(height).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(height).background(MaterialTheme.colorScheme.primary))
    }
}

/** A titled horizontal row that remembers which item had focus when you come back to it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> TvRow(
    title: String,
    items: List<T>,
    key: (T) -> Any,
    modifier: Modifier = Modifier,
    onRowFocus: () -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    Column(modifier.onFocusChanged { if (it.hasFocus) onRowFocus() }) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = TvSideMargin, bottom = 8.dp),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides MinimalScroll) {
            LazyRow(
                Modifier.focusRestorer(),
                contentPadding = PaddingValues(horizontal = TvSideMargin, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(items, key = key) { content(it) }
            }
        }
    }
}

/** Standard "scroll just enough to show it" behaviour, for rows inside a list that ignores focus nudges. */
@OptIn(ExperimentalFoundationApi::class)
private val MinimalScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailing = offset + size
        return when {
            offset >= 0 && trailing <= containerSize -> 0f
            offset < 0 && trailing > containerSize -> 0f
            abs(offset) < abs(trailing - containerSize) -> offset
            else -> trailing - containerSize
        }
    }
}

@Composable
fun TvMessage(title: String, body: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (body != null) {
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** An AI suggestion as a card for the remote: poster, title and the reason for it. */
@Composable
fun TvPickCard(pick: Pick, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .tvFocus(scale = 1.02f, onFocus = { focused = it }, onClick = onClick)
            .background(if (focused) cs.surfaceContainerHighest else cs.surfaceContainerHigh)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AsyncImage(
            pick.item.poster, null, contentScale = ContentScale.Crop,
            modifier = Modifier.width(56.dp).height(84.dp).clip(MaterialTheme.shapes.medium).background(cs.surfaceContainerHighest),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(listOfNotNull(pick.item.title, pick.item.year).joinToString("  ·  "), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (pick.reason.isNotBlank()) Text(pick.reason, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
