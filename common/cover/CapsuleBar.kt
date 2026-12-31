package app.materialbox.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/** The line of the Apple Music style, for the place and the volume: no handle, and thicker under the finger. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CapsuleBar(value: Float, label: String, state: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (Float) -> Unit) {
    val touch = remember { MutableInteractionSource() }; val held by touch.collectIsDraggedAsState()
    val grown by animateFloatAsState(if (held) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "held")
    val slider = remember { SliderState() }; slider.value = value.coerceIn(0f, 1f)
    Slider(
        slider, onChange, modifier.height(32.dp).semantics { contentDescription = label; stateDescription = state }, onValueChangeFinished = onDone, interactionSource = touch,
        thumb = { Spacer(Modifier.height(32.dp)) },
        track = { s ->
            Canvas(Modifier.fillMaxWidth().height(32.dp)) {
                val thick = (7f + 5f * grown).coerceAtLeast(1f).dp.toPx(); val y = (size.height - thick) / 2; val round = CornerRadius(thick / 2)
                drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(0f, y), Size(size.width, thick), round)
                // It fills with a straight edge, inside its round ends.
                clipPath(Path().apply { addRoundRect(RoundRect(0f, y, size.width, y + thick, round)) }) { drawRect(Color.White.copy(alpha = 0.85f), Offset(0f, y), Size(s.value * size.width, thick)) }
            }
        },
    )
}
