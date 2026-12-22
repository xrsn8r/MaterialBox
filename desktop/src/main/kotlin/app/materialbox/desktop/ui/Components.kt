package app.materialbox.desktop.ui

import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.FilterQuality
import app.materialbox.data.HiResArt

/** Space at the sides of every page. */
val PageMargin = 40.dp

/** The title at the top of every page, with a back button on pages you went into. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) =
    Row(modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(text, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** A choice as a pill: quiet until selected. */
@Composable
fun Pill(selected: Boolean, label: String, onClick: () -> Unit) = FilterChip(
    selected = selected, onClick = onClick, label = { Text(label, Modifier.padding(vertical = 8.dp)) }, shape = CircleShape, border = null,
    colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
)

/** The filled pill used for searching. */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) = TextField(
    value, onChange, modifier,
    placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    leadingIcon = { Icon(Icons.Rounded.Search, null) },
    trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear") } },
    singleLine = true, shape = CircleShape,
    colors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    ),
)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier)

/** A row of cards that scrolls sideways; arrow buttons for a mouse without a sideways wheel. */
@Composable
fun <T> ScrollRow(
    title: String,
    items: List<T>,
    key: (T) -> Any,
    contentPadding: Dp = PageMargin,
    onTitle: (() -> Unit)? = null,
    card: @Composable (T) -> Unit,
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = contentPadding), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f)) {
                Row(if (onTitle == null) Modifier else Modifier.clip(CircleShape).clickable(onClickLabel = "See more", onClick = onTitle).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(title)
                    if (onTitle != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ArrowButton(left = true, enabled = state.canScrollBackward) { scope.launch { state.page(-1) } }
            Spacer(Modifier.width(8.dp))
            ArrowButton(left = false, enabled = state.canScrollForward) { scope.launch { state.page(1) } }
        }
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = contentPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = key) { card(it) }
        }
    }
}

private suspend fun LazyListState.page(direction: Int) {
    val visible = layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
    animateScrollToItem((firstVisibleItemIndex + direction * (visible - 1).coerceAtLeast(1)).coerceAtLeast(0))
}

@Composable
private fun ArrowButton(left: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(34.dp)) {
        Icon(if (left) Icons.AutoMirrored.Rounded.KeyboardArrowLeft else Icons.AutoMirrored.Rounded.KeyboardArrowRight, if (left) "Back" else "More")
    }
}

/** Grows slightly under the mouse. */
@Composable
fun Modifier.hoverGrow(interaction: MutableInteractionSource): Modifier {
    val hovered by interaction.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.04f else 1f)
    return this.hoverable(interaction).scale(scale)
}

@Composable
fun PosterCard(item: MediaItem, width: Dp = 200.dp, subtitle: String? = item.year, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(width).hoverGrow(interaction).clickable(interaction, indication = null, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            AsyncImage(item.poster, item.title, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (item.poster == null) Text(item.title, Modifier.align(Alignment.Center).padding(12.dp), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
    }
}

/** A landscape card with a progress bar, for Continue watching. */
@Composable
fun ProgressCard(title: String, subtitle: String, image: String?, progress: Float, width: Dp = 300.dp, onClick: () -> Unit, extra: @Composable () -> Unit = {}) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(width).hoverGrow(interaction).clickable(interaction, indication = null, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            AsyncImage(image, title, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
            LinearProgressIndicator(
                progress = { progress }, drawStopIndicator = {},
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp).height(5.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary, trackColor = Color.White.copy(alpha = 0.3f), gapSize = 0.dp,
            )
            Box(Modifier.align(Alignment.TopEnd)) { extra() }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Big artwork faded into the page. */
@Composable
fun Backdrop(url: String?, height: Dp, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxWidth().height(height)) {
        AsyncImage(HiResArt.backdrop(url), null, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to bg.copy(alpha = 0.35f), 0.3f to Color.Transparent, 0.65f to bg.copy(alpha = 0.6f), 1f to bg)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to bg.copy(alpha = 0.9f), 0.55f to Color.Transparent)))
    }
}
