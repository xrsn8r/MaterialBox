package app.materialbox.ui.components

import app.materialbox.common.clearGlass
import app.materialbox.common.LocalLiquidGlass
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.ui.veil
import coil3.compose.AsyncImage

/** The one thing to do on a page: a white pill (dark in light mode), as on the TV. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 56.dp,
) {
    Button(
        onClick, ButtonDefaults.shapes(CircleShape, RoundedCornerShape(20.dp)), modifier.heightIn(min = height), enabled,
        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(start = if (icon != null) 20.dp else 26.dp, end = 26.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(28.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Everything beside it: a round button, a veil over the page. White when it's [on]. */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    size: Dp = 56.dp,
    enabled: Boolean = true,
) {
    val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else veil(), label = "fill")
    val ink by animateColorAsState(if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface, label = "ink")
    Box(
        modifier.size(size).then(if (LocalLiquidGlass.current && !on) Modifier.clearGlass().clip(CircleShape) else Modifier.clip(CircleShape).background(fill)).clickable(enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(24.dp), tint = ink.copy(alpha = if (enabled) 1f else 0.4f)) }
}

/** The same with a few words, for what leads away from the page. */
@Composable
fun SmallButton(icon: ImageVector, text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(44.dp).then(if (LocalLiquidGlass.current) Modifier.clearGlass().clip(CircleShape) else Modifier.clip(CircleShape).background(veil())).clickable(role = Role.Button, onClick = onClick).padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/**
 * A ring around whatever a remote or keyboard is on. A filled choice is as light as the usual highlight, which
 * can't be seen on it. Goes before the clip.
 */
@Composable
fun Modifier.focusRing(corner: Dp): Modifier {
    var focused by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    return onFocusChanged { focused = it.isFocused }.drawWithContent {
        drawContent()
        if (!focused) return@drawWithContent
        val gap = 4.dp.toPx(); val r = minOf(corner.toPx(), size.minDimension / 2) + gap
        drawRoundRect(ink, Offset(-gap, -gap), Size(size.width + 2 * gap, size.height + 2 * gap), CornerRadius(r), Stroke(2.5.dp.toPx()))
    }
}

/** One of a few to choose from: white when it's the one. */
@Composable
fun Pick(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else veil(0.1f), label = "fill")
    val ink by animateColorAsState(if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface, label = "ink")
    Row(
        modifier
            .focusRing(100.dp)
            .heightIn(min = 42.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { selected = on }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(20.dp), tint = ink)
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
    }
}

/** A title as one line of a list: a wide picture, its name and what there is to say about it. */
@Composable
fun MediaLine(
    picture: String?,
    title: String,
    under: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    /** Lit up, as the one you're on. */
    on: Boolean = false,
    /** Done with. */
    dim: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    description: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    val quiet = if (dim) 0.55f else 1f
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (on) veil() else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
            )
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(130.dp, 74.dp).clip(RoundedCornerShape(16.dp)).background(veil(0.08f))) {
            AsyncImage(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = quiet)
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(9.dp), Color.White)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = LocalContentColor.current.copy(alpha = if (dim) 0.65f else 1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!under.isNullOrBlank()) Text(
                under, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (dim) 0.7f else 1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (trailing != null) CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) { trailing() }
    }
}
