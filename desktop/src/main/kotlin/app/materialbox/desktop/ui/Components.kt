package app.materialbox.desktop.ui

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import app.materialbox.data.WatchEntry
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.shine
import app.materialbox.ui.veil
import kotlinx.coroutines.delay
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.FilterQuality

/** Space at the sides of every page. */
val PageMargin = 28.dp

/** What the side bar takes at the left; pages start after it. */
val RailWidth = 84.dp

/** The card under the mouse, if any: Home's banner waits while you're on one. */
internal object CardUnderMouse { var key by mutableStateOf<Any?>(null) }

/** The title at the top of every page, with a back button on pages you went into. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) =
    Row(modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
        Text(text, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** A choice as a pill: a veil over the page, white when selected (black in light mode). */
@Composable
fun Pill(selected: Boolean, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn()
    Text(
        label,
        Modifier.clip(CircleShape)
            .background(if (selected) cs.onSurface else veil(if (on) 0.26f else 0.13f))
            .selectable(selected, interaction, null, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        color = if (selected) cs.surface else cs.onSurface,
        style = MaterialTheme.typography.titleSmall, maxLines = 1,
    )
}

/** A button on the page: filled when [primary], else a veil. It inverts under the mouse, like the TV's. */
@Composable
internal fun PageButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn() && enabled
    val ink = when { on -> cs.surface; primary -> cs.onPrimary; else -> cs.onSurface }
    Row(
        modifier.alpha(if (enabled) 1f else 0.5f).clip(CircleShape)
            .background(when { on -> cs.onSurface; primary -> cs.primary; else -> veil() })
            .clickable(interaction, null, enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
        Text(text, color = ink, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/** A round button that's only an icon. */
@Composable
internal fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 40.dp, enabled: Boolean = true, fill: Color = veil(), onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn() && enabled
    Box(
        modifier.size(size).alpha(if (enabled) 1f else 0.35f).clip(CircleShape).background(if (on) cs.onSurface else fill)
            .clickable(interaction, null, enabled, role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Icon(icon, label, Modifier.size(size / 2), tint = if (on) cs.surface else cs.onSurface) }
}

/** Under the mouse, or reached with the keyboard. */
@Composable
internal fun InteractionSource.isOn(): Boolean {
    val hovered by collectIsHoveredAsState()
    val focused by collectIsFocusedAsState()
    return hovered || focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
}

/** The filled pill used for searching. */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) = TextField(
    value, onChange, modifier,
    placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    leadingIcon = { Icon(Icons.Rounded.Search, null) },
    trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear") } },
    singleLine = true, shape = CircleShape,
    colors = TextFieldDefaults.colors(
        focusedContainerColor = veil(0.18f), unfocusedContainerColor = veil(),
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    ),
)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier)

/** A row of cards that scrolls sideways; arrow buttons for a mouse without a sideways wheel. [tools] stands before them. */
@Composable
fun <T> ScrollRow(
    title: String,
    items: List<T>,
    key: (T) -> Any,
    contentPadding: Dp = PageMargin,
    onTitle: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    spacing: Dp = 14.dp,
    tools: (@Composable () -> Unit)? = null,
    card: @Composable (T) -> Unit,
) {
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = contentPadding), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (tools != null) tools()
                else Row(if (onTitle == null) Modifier else Modifier.clip(CircleShape).clickable(onClickLabel = "See more", onClick = onTitle).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(title)
                    if (onTitle != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.canScrollBackward || state.canScrollForward) {
                RoundButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", Modifier.padding(start = 12.dp), 32.dp, state.canScrollBackward) { scope.launch { state.page(-1) } }
                RoundButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "More", Modifier.padding(start = 8.dp), 32.dp, state.canScrollForward) { scope.launch { state.page(1) } }
            }
        }
        // Room above and below for the glow of the card under the mouse.
        // Once scrolled, cards fade out before the side menu.
        val fade = if (!state.canScrollBackward) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = contentPadding.toPx()), blendMode = BlendMode.DstIn)
        }
        LazyRow(fade, state, contentPadding = PaddingValues(horizontal = contentPadding, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(spacing)) {
            items(items.distinctBy(key), key = key) { card(it) }
        }
    }
}

private suspend fun LazyListState.page(direction: Int) {
    val visible = layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
    animateScrollToItem((firstVisibleItemIndex + direction * (visible - 1).coerceAtLeast(1)).coerceAtLeast(0))
}

/**
 * A picture you can choose. Under the mouse it grows, gets an outline and shines in the page's colour, as on TV.
 * [onRest] is called when the mouse stays on it.
 */
@Composable
internal fun Modifier.card(shape: Shape = MaterialTheme.shapes.large, scale: Float = 1.06f, onRest: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn()
    val at by animateFloatAsState(if (on) 1f else 0f)
    val light = LocalPageLight.current
    val outline = MaterialTheme.colorScheme.onSurface; val plain = MaterialTheme.colorScheme.primary
    val rest by rememberUpdatedState(onRest)
    DisposableEffect(on) {
        if (on) CardUnderMouse.key = interaction
        onDispose { if (CardUnderMouse.key === interaction) CardUnderMouse.key = null }
    }
    // Not for every card the mouse passes over on its way.
    if (onRest != null) LaunchedEffect(on) { if (on) { delay(REST_MS); rest?.invoke() } }
    return this
        .zIndex(if (on) 1f else 0f)
        .graphicsLayer { val s = 1f + (scale - 1f) * at; scaleX = s; scaleY = s }
        .drawBehind { if (at > 0f) shine(shape, light?.now?.glow ?: plain, at) }
        .drawWithContent {
            drawContent()
            if (at > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), outline, alpha = at, style = Stroke(2.5.dp.toPx()))
        }
        .clip(shape)
        .clickable(interaction, null, role = Role.Button, onClick = onClick)
}

private const val REST_MS = 110L

/** Grows slightly under the mouse. */
@Composable
fun Modifier.hoverGrow(interaction: MutableInteractionSource): Modifier {
    val hovered by interaction.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.04f else 1f)
    return this.hoverable(interaction).scale(scale)
}

/** A poster. [caption] is a second line under the title; without [titled] there's only the poster, where a banner names it. */
@Composable
fun PosterCard(item: MediaItem, width: Dp? = 148.dp, titled: Boolean = true, caption: String? = item.year, onRest: () -> Unit = lightUp(item), onClick: () -> Unit) {
    ReadyColour(item)
    Column(if (width == null) Modifier.fillMaxWidth() else Modifier.width(width)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).card(onRest = onRest, onClick = onClick).background(veil())) {
            AsyncImage(item.poster, item.title, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (item.poster == null) Text(item.title, Modifier.align(Alignment.Center).padding(12.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        }
        if (!titled) return@Column
        Spacer(Modifier.height(10.dp))
        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Puts the page in [item]'s colour. */
@Composable
internal fun lightUp(item: MediaItem): () -> Unit {
    val light = LocalPageLight.current
    return { light?.item = item }
}

/** Something you're in the middle of: its picture with the title, episode and how far you are on it. */
@Composable
fun ContinueCard(entry: WatchEntry, onRest: () -> Unit = lightUp(entry.item), onRemove: () -> Unit, onClick: () -> Unit) {
    ReadyColour(entry.item)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(Modifier.width(264.dp).aspectRatio(16f / 9f).hoverable(interaction).card(onRest = onRest, onClick = onClick).background(veil())) {
        AsyncImage(entry.item.background ?: entry.item.poster, entry.item.title, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(entry.item.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.episodeLabel, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Spacer(Modifier.height(7.dp))
            ProgressLine(entry.progress, Modifier.fillMaxWidth())
        }
        if (hovered) IconButton(onRemove, Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp), colors = IconButtonDefaults.iconButtonColors(Color.Black.copy(alpha = 0.55f), Color.White)) {
            Icon(Icons.Rounded.Close, "Remove from Continue watching", Modifier.size(18.dp))
        }
    }
}

/** How far you are, in the page's colour. */
@Composable
internal fun ProgressLine(progress: Float, modifier: Modifier = Modifier) {
    val light = LocalPageLight.current; val plain = MaterialTheme.colorScheme.primary
    Box(modifier.height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).drawBehind { drawRect(light?.now?.glow ?: plain) })
    }
}
