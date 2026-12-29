package app.materialbox.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** A tab in the bar at the bottom. */
data class NavBarItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** Height of the bar's controls; screens pad their content by this plus margins. */
val NavBarControlHeight = 64.dp

/**
 * The tab pill. One highlight slides between tabs. Dragging along the pill makes the highlight
 * follow the finger continuously (with a tick at each tab); on release it snaps to the nearest
 * tab and opens it. Taps work as usual.
 */
@Composable
fun TabPill(
    items: List<NavBarItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    /** What the pill is made of. */
    glass: Modifier,
    /** Behind the open tab, and its icon when it isn't. */
    picked: Color,
    resting: Color,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val count = items.size
    // The gesture handler outlives recompositions, so it must read the latest values.
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    var dragging by remember { mutableStateOf(false) }
    var hoverIndex by remember { mutableIntStateOf(selectedIndex) }
    val indicatorX = remember { Animatable(0f) }
    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

    // Follow the selected tab when not dragging (tab changes, first layout).
    LaunchedEffect(selectedIndex, tabWidthPx) {
        if (!dragging && tabWidthPx > 0f && selectedIndex >= 0) {
            hoverIndex = selectedIndex
            if (indicatorX.value == 0f && selectedIndex > 0) indicatorX.snapTo(selectedIndex * tabWidthPx)
            else indicatorX.animateTo(selectedIndex * tabWidthPx, spatial)
        }
    }

    val shown = if (dragging) hoverIndex else selectedIndex
    val indicatorAlpha by animateFloatAsState(if (shown >= 0) 1f else 0f, label = "indicatorAlpha")

    BoxWithConstraints(
        modifier
            .height(NavBarControlHeight)
            .then(glass)
            .padding(6.dp)
            .pointerInput(count) {
                val tabW = size.width.toFloat() / count
                fun indexAt(x: Float) = (x / tabW).toInt().coerceIn(0, count - 1)
                fun follow(x: Float) {
                    val i = indexAt(x)
                    if (i != hoverIndex) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    hoverIndex = i
                    scope.launch { indicatorX.snapTo((x - tabW / 2).coerceIn(0f, tabW * (count - 1))) }
                }
                fun release() {
                    dragging = false
                    val target = hoverIndex
                    scope.launch { indicatorX.animateTo(target * tabW, spatial) }
                    if (target != currentSelected) currentOnSelect(target)
                }
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; follow(it.x) },
                    onDragEnd = { release() },
                    onDragCancel = { release() },
                ) { change, _ ->
                    change.consume()
                    follow(change.position.x)
                }
            },
    ) {
        val tabWidth = maxWidth / count
        val density = LocalDensity.current
        SideEffect { tabWidthPx = with(density) { tabWidth.toPx() } }
        Box(
            Modifier
                .offset { IntOffset(indicatorX.value.roundToInt(), 0) }
                .width(tabWidth)
                .fillMaxHeight()
                .graphicsLayer { alpha = indicatorAlpha }
                .clip(CircleShape)
                .background(picked)
        )
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { index, item ->
                val active = index == shown
                val tint by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.onSurface else resting,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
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
