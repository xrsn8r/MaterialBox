package app.materialbox.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.material3.BottomSheetDefaults
import app.materialbox.common.windowGlass
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.GlassSheetFrame
import app.materialbox.common.LocalPowerSave
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * A bottom sheet of the same frosted glass as the navigation bar. Solid before Android 16, in Battery
 * Saver and on the TV. Over video it blurs a [LocalStill] instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val still = LocalStill.current
    if (LocalLiquidGlass.current && still == null) return GlassSheetFrame(onDismissRequest, modifier, sheetState, Color.Transparent, blurs = false, Modifier.windowGlass(BottomSheetDefaults.ExpandedShape, inside = true), content)
    val tint = glassTint()
    val behind = if (still != null && !LocalPowerSave.current) Modifier.over(still, tint.copy(alpha = 0.76f), without = tint) else Modifier.background(tint)
    GlassSheetFrame(onDismissRequest, modifier, sheetState, tint, still == null && Build.VERSION.SDK_INT >= 36 && !LocalPowerSave.current, behind, content = content)
}
