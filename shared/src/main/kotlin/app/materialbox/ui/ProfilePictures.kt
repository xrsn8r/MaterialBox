package app.materialbox.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours a profile can have; the web page offers the same ones. */
val PROFILE_COLORS = listOf(0xFF6B45E0, 0xFF0B8A6B, 0xFFC2410C, 0xFF2563EB, 0xFFBE185D, 0xFF7C6F00)

/** A profile's picture: its character, or the first letter of its name, on its colour. */
@Composable
fun ProfilePicture(
    name: String, color: Long, avatar: String?, size: Dp, shape: Shape,
    modifier: Modifier = Modifier, ring: Boolean = false, busy: Boolean = false,
) {
    val base = Color(color)
    Box(
        modifier.size(size)
            .clip(shape)
            // A soft top-left highlight gives the flat colour some depth.
            .background(Brush.linearGradient(listOf(lerp(base, Color.White, 0.22f), base, lerp(base, Color.Black, 0.18f))))
            .then(if (ring) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val character = ProfileCharacters.byId(avatar)
        when {
            busy -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(size * 0.4f))
            character != null -> CharacterArt(character, base, Modifier.fillMaxSize())
            else -> Text(name.trim().take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CharacterArt(character: ProfileCharacters.Character, color: Color, modifier: Modifier) {
    val paths = remember(character) { character.shapes.map { PathParser().parsePathString(it.path).toPath() } }
    Canvas(modifier) {
        // Drawn in a 100 by 100 box, a little smaller than the picture so ears stay clear of its edge.
        withTransform({
            scale(size.width / BOX, size.height / BOX, Offset.Zero)
            translate(-LEFT, -TOP)
        }) {
            character.shapes.forEachIndexed { i, s ->
                val tone = when (s.tone) { 'l' -> Color.White; 'd' -> lerp(color, Color.Black, 0.72f); else -> lerp(color, Color.White, 0.55f) }
                drawPath(paths[i], tone, style = if (s.width > 0) Stroke(s.width, cap = StrokeCap.Round, join = StrokeJoin.Round) else Fill)
            }
        }
    }
}

private const val BOX = 113.6f
private const val LEFT = -6.8f
private const val TOP = -14.2f

/** Every character, the name's first letter, and the colours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileLookPicker(
    name: String, color: Long, avatar: String?, shape: Shape,
    onAvatar: (String?) -> Unit, onColor: (Long) -> Unit, modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val chosen = ProfileCharacters.byId(avatar)
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp), maxItemsInEachRow = 5) {
            for (c in listOf(null) + ProfileCharacters.all) Choice(chosen == c, c?.name ?: "First letter", shape, { onAvatar(c?.id) }) {
                ProfilePicture(name.ifBlank { "A" }, color, c?.id, 48.dp, shape, Modifier.clearAndSetSemantics {})
            }
        }
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.SpaceBetween) {
            PROFILE_COLORS.forEachIndexed { i, c ->
                Choice(c == color, "Colour ${i + 1}", CircleShape, { onColor(c) }) { Box(Modifier.size(36.dp).background(Color(c), CircleShape)) }
            }
        }
    }
}

@Composable
private fun Choice(selected: Boolean, label: String, shape: Shape, onClick: () -> Unit, content: @Composable () -> Unit) = Box(
    Modifier.border(2.dp, if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, shape)
        .clip(shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = label }
        .padding(5.dp),
) { content() }
