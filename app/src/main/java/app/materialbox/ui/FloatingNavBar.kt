package app.materialbox.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

data class NavBarItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** Height of the bar's controls; screens pad their content by this plus margins. */
val NavBarControlHeight = 64.dp

/**
 * Duet-style floating navigation: a pill of icon tabs and a separate round search button,
 * both frosted with Haze blur on Android 16+ (a translucent surface on older versions).
 */
@Composable
fun FloatingNavBar(
    items: List<NavBarItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    searchSelected: Boolean,
    onSearch: () -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwipeablePill(items, selectedIndex, onSelect, hazeState, Modifier.weight(1f))

        val searchBg by animateColorAsState(
            if (searchSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "search",
        )
        Box(
            Modifier
                .size(NavBarControlHeight)
                .glass(hazeState)
                .padding(6.dp)
                .clip(CircleShape)
                .background(searchBg)
                .clickable(role = Role.Tab, onClick = onSearch)
                .semantics { contentDescription = "Search"; selected = searchSelected },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (searchSelected) Icons.Rounded.Search else Icons.Outlined.Search,
                contentDescription = null,
                tint = if (searchSelected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The tab pill. One highlight slides between tabs; dragging along the pill moves it under the
 * finger (with a tick at each tab) and opens the tab where the finger lifts.
 */
@Composable
private fun SwipeablePill(
    items: List<NavBarItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    val shown = dragIndex ?: selectedIndex
    val count = items.size

    BoxWithConstraints(
        modifier
            .height(NavBarControlHeight)
            .glass(hazeState)
            .padding(6.dp)
            .pointerInput(count) {
                fun indexAt(x: Float) = (x / size.width * count).toInt().coerceIn(0, count - 1)
                fun moveTo(i: Int) {
                    if (i != dragIndex) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    dragIndex = i
                }
                detectHorizontalDragGestures(
                    onDragStart = { moveTo(indexAt(it.x)) },
                    onDragEnd = {
                        dragIndex?.let { if (it != selectedIndex) onSelect(it) }
                        dragIndex = null
                    },
                    onDragCancel = { dragIndex = null },
                ) { change, _ ->
                    change.consume()
                    moveTo(indexAt(change.position.x))
                }
            },
    ) {
        val tabWidth = maxWidth / count
        val offset by animateDpAsState(
            tabWidth * shown.coerceAtLeast(0),
            MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "indicator",
        )
        val indicatorAlpha by animateFloatAsState(if (shown >= 0) 1f else 0f, label = "indicatorAlpha")
        Box(
            Modifier
                .offset(x = offset)
                .width(tabWidth)
                .fillMaxHeight()
                .graphicsLayer { alpha = indicatorAlpha }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
        )
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { index, item ->
                val active = index == shown
                val tint by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "tint",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .semantics { contentDescription = item.label; this.selected = index == selectedIndex },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (active) item.selectedIcon else item.icon, contentDescription = null, tint = tint)
                }
            }
        }
    }
}

/** Frosted capsule: Haze blur on Android 16+ (API 36), translucent surface elsewhere. */
@Composable
private fun Modifier.glass(hazeState: HazeState): Modifier {
    val outline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val base = this.clip(CircleShape)
    val filled = if (Build.VERSION.SDK_INT >= 36) {
        base.hazeBlur(HazeInput.Sources(hazeState), HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainer))
    } else {
        base.background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f))
    }
    return filled.border(1.dp, outline, CircleShape)
}
