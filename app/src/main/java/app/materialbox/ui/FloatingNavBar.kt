package app.materialbox.ui

import app.materialbox.common.NavBarControlHeight
import app.materialbox.common.NavBarItem
import app.materialbox.common.TabPill
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState

/** Side margin of the bar, and the gap between its pieces. */
val NavBarSideMargin = 16.dp
val NavBarGap = 12.dp

/**
 * Space a mini-player gets beside the compact bar (Apple Music style): from the left edge past
 * the single tab button, and from the right edge past the search button.
 */
val NavBarCompactInset = NavBarSideMargin + NavBarControlHeight + NavBarGap

/** Where Search sits in the pill. */
const val SEARCH_TAB = 1

private val TabWidth = 62.dp

/**
 * The floating navigation: one glass pill of icon tabs, tinted with the page's colour. Scrolled down
 * ([compact]) it shrinks to one button for the current tab and one for Search, with room between them.
 * [items] has Search at [SEARCH_TAB].
 */
@Composable
fun FloatingNavBar(
    items: List<NavBarItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    tint: Color = glassTint(),
    compact: Boolean = false,
    onExpand: () -> Unit = {},
    /** The tab open before Search. The compact button leads back to it, as Search has its own button. */
    lastIndex: Int = 0,
) {
    val p by animateFloatAsState(if (compact) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "compact")
    val glass by animateColorAsState(tint, MaterialTheme.motionScheme.slowEffectsSpec(), label = "glass")
    val onSearch = selectedIndex == SEARCH_TAB
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = NavBarSideMargin, vertical = 12.dp)) {
        val full = (TabWidth * items.size + 12.dp).coerceAtMost(maxWidth)
        val by = p.coerceIn(0f, 1f)
        Box(Modifier.padding(start = (maxWidth - full) / 2 * (1f - by)).width(full + (NavBarControlHeight - full) * by)) {
            if (p < 1f) TabPill(items, selectedIndex, onSelect, Modifier.frosted(hazeState, tint = glass), picked(), resting(), Modifier.fillMaxWidth().graphicsLayer { alpha = (1f - p * 2f).coerceIn(0f, 1f) })
            if (p > 0f) {
                val current = items.getOrNull(selectedIndex)?.takeIf { !onSearch }
                val last = items[lastIndex]
                RoundTab(
                    current ?: last, current != null, if (current != null) "Show tabs" else last.label, hazeState, glass,
                    Modifier.fillMaxWidth().graphicsLayer { alpha = (p * 2f - 1f).coerceIn(0f, 1f) },
                ) { if (current != null) onExpand() else onSelect(lastIndex) }
            }
        }
        if (p > 0.5f) RoundTab(
            items[SEARCH_TAB], onSearch, items[SEARCH_TAB].label, hazeState, glass,
            Modifier.align(Alignment.CenterEnd).width(NavBarControlHeight).graphicsLayer { alpha = (p * 2f - 1f).coerceIn(0f, 1f) },
        ) { onSelect(SEARCH_TAB) }
    }
}

/** One tab on its own, for the compact bar. */
@Composable
private fun RoundTab(item: NavBarItem, on: Boolean, label: String, hazeState: HazeState, glass: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(NavBarControlHeight)
            .frosted(hazeState, tint = glass)
            .padding(6.dp)
            .clip(CircleShape)
            .background(if (on) picked() else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label; selected = on },
        contentAlignment = Alignment.Center,
    ) { Icon(if (on) item.selectedIcon else item.icon, null, tint = if (on) MaterialTheme.colorScheme.onSurface else resting()) }
}

@Composable private fun picked() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.17f)
@Composable private fun resting() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.66f)

