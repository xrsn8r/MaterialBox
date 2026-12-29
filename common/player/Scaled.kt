package app.materialbox.common

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/** While [active], keeps the content laid out at [width] x [height] and scales it to fit the space. */
@Composable
internal fun Modifier.scaledInsteadOfResized(active: Boolean, width: Dp, height: Dp): Modifier {
    val density = LocalDensity.current
    val frozenW = with(density) { width.roundToPx() }
    val frozenH = with(density) { height.roundToPx() }
    return layout { measurable, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        if (!active || frozenW <= 0 || frozenH <= 0) {
            val placeable = measurable.measure(Constraints.fixed(w, h))
            layout(w, h) { placeable.place(0, 0) }
        } else {
            val placeable = measurable.measure(Constraints.fixed(frozenW, frozenH))
            val scale = minOf(w.toFloat() / frozenW, h.toFloat() / frozenH)
            layout(w, h) {
                placeable.placeWithLayer(((w - frozenW * scale) / 2f).toInt(), ((h - frozenH * scale) / 2f).toInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }
}
