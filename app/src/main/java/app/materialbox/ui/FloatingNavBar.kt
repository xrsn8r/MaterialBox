package app.materialbox.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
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
        Row(
            Modifier
                .weight(1f)
                .height(NavBarControlHeight)
                .glass(hazeState)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val bg by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "tab",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(bg)
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .semantics { contentDescription = item.label; this.selected = selected },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (selected) item.selectedIcon else item.icon,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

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
