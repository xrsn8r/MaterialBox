@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.materialbox.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon

/** Part way between two Material shapes. */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        val b = path.getBounds()
        val m = Matrix()
        m.scale(size.width / b.width, size.height / b.height)
        m.translate(-b.left, -b.top)
        path.transform(m)
        return Outline.Generic(path)
    }
}

/** [rest], turning into [pressed] while it's held down. */
@Composable
fun rememberMorphShape(interactions: InteractionSource, rest: RoundedPolygon, pressed: RoundedPolygon): Shape {
    val down by interactions.collectIsPressedAsState()
    val morph = remember(rest, pressed) { Morph(rest, pressed) }
    val progress by animateFloatAsState(if (down) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "shape")
    return remember(morph, progress) { MorphShape(morph, progress.coerceIn(0f, 1f)) }
}

/** [rest] on its way to [to]: 0 is the first, 1 the second. */
@Composable
fun rememberMorphShape(rest: RoundedPolygon, to: RoundedPolygon, progress: Float): Shape {
    val morph = remember(rest, to) { Morph(rest, to) }
    return remember(morph, progress) { MorphShape(morph, progress.coerceIn(0f, 1f)) }
}

/** The shape at [step], morphing over from the last one each time it changes. */
@Composable
fun rememberSteppingShape(shapes: List<RoundedPolygon>, step: Int): Shape {
    val at by animateFloatAsState(step.coerceIn(shapes.indices).toFloat(), MaterialTheme.motionScheme.slowSpatialSpec(), label = "step")
    val i = at.toInt().coerceIn(0, shapes.size - 2)
    return rememberMorphShape(shapes[i], shapes[i + 1], at - i)
}

/** The shapes people are shown in, dealt out in turn so a row has some variety. */
object PeopleShapes {
    private val all = listOf(
        MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Cookie6Sided,
        MaterialShapes.Sunny, MaterialShapes.Cookie4Sided, MaterialShapes.Clover8Leaf,
    )
    fun of(index: Int): RoundedPolygon = all[Math.floorMod(index, all.size)]
}
