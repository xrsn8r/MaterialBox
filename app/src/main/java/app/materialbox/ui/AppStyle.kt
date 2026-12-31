package app.materialbox.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.materialbox.common.GlassSwitch
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.glassColors
import app.materialbox.data.AppStyle

/** The green of the app's icon, for what's switched on or chosen. */
internal val GlassGreen = Color(0xFF32D17C)
internal val GlassScheme = glassColors(GlassGreen, Color.Black, Color(0xFF0E3A24), Color(0xFFC4F7DB))

/** A switch that fits the style. The row around it takes the taps, unless there's an [onChange]. */
@Composable
internal fun AppSwitch(on: Boolean, onChange: ((Boolean) -> Unit)? = null, modifier: Modifier = Modifier) {
    if (!LocalLiquidGlass.current || onChange != null) return Switch(on, onChange, modifier)
    GlassSwitch(on, modifier)
}

/** A small drawing of the app in each style to choose from. */
@Composable
internal fun AppStylePicker(chosen: AppStyle?, onChoose: (AppStyle) -> Unit) = Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(12.dp)) {
    val scheme = MaterialTheme.colorScheme
    AppStyle.entries.forEach { s ->
        val on = s == chosen; val shape = RoundedCornerShape(28.dp)
        Column(Modifier.weight(1f).clip(shape).selectable(on, role = Role.RadioButton) { onChoose(s) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(0.9f).border(if (on) 3.dp else 1.dp, if (on) scheme.onSurface else scheme.outlineVariant, shape).clip(shape)) { if (s == AppStyle.GLASS) glass() else material() }
            Text(s.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 10.dp))
        }
    }
}

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, color: Color, corner: Float = 0.5f) =
    drawRoundRect(color, Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), CornerRadius(corner * minOf(w * size.width, h * size.height)))

private fun DrawScope.material() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF3F7F8C), Color(0xFF17323A), Color(0xFF10191D))))
    box(0.08f, 0.34f, 0.5f, 0.07f, Color.White, 0.3f); box(0.08f, 0.44f, 0.36f, 0.035f, Color.White.copy(alpha = 0.6f))
    box(0.08f, 0.53f, 0.52f, 0.24f, Color(0xFF6FA7B3), 0.16f); box(0.64f, 0.53f, 0.5f, 0.24f, Color.White.copy(alpha = 0.2f), 0.16f)
    box(0.14f, 0.83f, 0.72f, 0.12f, Color(0xFF2A4A53)); box(0.17f, 0.85f, 0.17f, 0.08f, Color.White.copy(alpha = 0.3f))
}

private fun DrawScope.glass() {
    drawRect(Color.Black)
    drawRect(Brush.verticalGradient(0f to Color(0xFFCB6A45), 0.35f to Color(0xFF7A3550), 0.58f to Color.Black, endY = size.height))
    box(0.27f, 0.33f, 0.46f, 0.07f, Color.White, 0.3f); box(0.22f, 0.44f, 0.42f, 0.085f, Color.White)
    listOf(0.08f to Color(0xFF4F86C6), 0.38f to Color(0xFF8E5BD0), 0.68f to Color(0xFF3E9E7A)).forEach { (x, c) -> box(x, 0.59f, 0.27f, 0.3f, c, 0.1f) }
    fun pane(x: Float, y: Float, w: Float, h: Float) {
        box(x, y, w, h, Color(0xFF1C1C1F).copy(alpha = 0.8f))
        drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), CornerRadius(h * size.height / 2), Stroke(1.dp.toPx()))
    }
    pane(0.68f, 0.44f, 0.1f, 0.085f)
    pane(0.06f, 0.83f, 0.68f, 0.12f); pane(0.79f, 0.83f, 0.14f, 0.12f); box(0.08f, 0.845f, 0.22f, 0.09f, Color.White.copy(alpha = 0.22f))
}
