package app.materialbox.common

import kotlin.math.roundToInt
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.hazeSource

/** What sheets blur: the app behind them, captured only while a sheet is open. */
@Stable
class SheetBackdrop {
    internal val haze = HazeState()
    internal var sheets by mutableIntStateOf(0)
    /** Sheets and menus are in windows of their own, so the page they belong to is behind them too. */
    internal val all = HazeInput.Sources(haze, HazeSourceSelection.All)
}

val LocalSheetBackdrop = staticCompositionLocalOf<SheetBackdrop?> { null }

/** Marks the app's content as what shows through open sheets and menus. A higher [layer] is in front of a lower one. */
@Composable
fun Modifier.sheetBackdrop(layer: Float = 0f, always: Boolean = false): Modifier {
    val backdrop = LocalSheetBackdrop.current ?: return this
    return if (always || backdrop.sheets > 0) hazeSource(backdrop.haze, layer) else this
}

/**
 * A bottom sheet of the same frosted glass as the navigation bar: only the sheet itself blurs what's
 * behind it, and the rest of the app stays sharp. Where it can't blur ([blurs]), or there is no
 * [LocalSheetBackdrop], it's drawn as [instead]. List rows inside need see-through colours.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheetFrame(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    tint: Color,
    blurs: Boolean,
    instead: @Composable (Shape) -> Modifier = { Modifier.background(tint) },
    /** What's in it runs on under the navigation bar, and leaves room for that at its own end. */
    under: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = LocalSheetBackdrop.current?.takeIf { blurs }
    if (backdrop != null) DisposableEffect(backdrop) {
        backdrop.sheets++
        onDispose { backdrop.sheets-- }
    }
    // Its corners become square as it reaches the top, so it fills the screen.
    val most = with(LocalDensity.current) { 28.dp.toPx() }
    val corner by remember(sheetState, most) { derivedStateOf { runCatching { sheetState.requireOffset() }.getOrDefault(most).coerceIn(0f, most) } }
    val shape = RoundedCornerShape(topStart = corner, topEnd = corner, bottomStart = 0f, bottomEnd = 0f)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = shape,
        // The glass, handle and insets are drawn below, so the glass reaches every edge.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Box {
            Box(
                Modifier.matchParentSize().beyond { 1f - corner / most }
                    .then(
                        if (backdrop != null) Modifier.hazeBlur(backdrop.all, HazeMaterials.regular(tint))
                        else instead(shape),
                    )
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape),
            )
            Column(Modifier.fillMaxWidth().windowInsetsPadding(BottomSheetDefaults.modalWindowInsets.let { if (under) it.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top) else it })) {
                BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                content()
            }
        }
    }
}

/**
 * Runs on past the bottom edge, which opening sheets lift for a moment as they settle, and a little past the sides, so there's no rim
 * along them. The one at the top goes as well once the sheet is [up] there.
 */
private fun Modifier.beyond(up: () -> Float) = layout { measurable, constraints ->
    val below = 64.dp.roundToPx(); val rim = 2.dp.roundToPx(); val above = (rim * up()).roundToInt()
    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth + 2 * rim, constraints.maxHeight + below + above))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-rim, -above) }
}
