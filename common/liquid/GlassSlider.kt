package app.materialbox.common

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** A slider that fits the style: Material's own, or a thin line with a white knob that grows under the finger. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSlider(
    value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null, colors: SliderColors = SliderDefaults.colors(),
) {
    if (!LocalLiquidGlass.current) return Slider(value, onValueChange, modifier, valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished, colors = colors)
    val touches = remember { MutableInteractionSource() }
    val dragged by touches.collectIsDraggedAsState(); val pressed by touches.collectIsPressedAsState()
    val grown by animateFloatAsState(if (dragged || pressed) 1.18f else 1f, label = "knob")
    val state = remember(steps, valueRange) { SliderState(value, steps, trackRange = valueRange) }
    if (state.value != value) SideEffect { state.value = value }
    Slider(
        state = state, onValueChange = onValueChange, modifier = modifier, onValueChangeFinished = onValueChangeFinished, interactionSource = touches, colors = colors,
        thumb = { Box(Modifier.graphicsLayer { scaleX = grown; scaleY = grown }.shadow(4.dp, CircleShape).size(38.dp, 24.dp).background(Color.White, CircleShape)) },
        track = { _ ->
            val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
            Box(Modifier.fillMaxWidth().height(6.dp).drawBehind {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = 0.2f), cornerRadius = r)
                drawRoundRect(Color.White, size = Size(size.width * ((value - valueRange.start) / span).coerceIn(0f, 1f), size.height), cornerRadius = r)
            })
        },
    )
}
