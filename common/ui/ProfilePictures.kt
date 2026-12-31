package app.materialbox.common

import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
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

/**
 * A profile's picture: a circle with a face from a show, or in its colour with its character or the first letter of its name.
 * [outline] (0 to 1) is how clearly the thin ring around it shows; it's drawn just outside [size].
 */
@Composable
fun ProfilePicture(
    name: String, color: Long, avatar: String?, size: Dp,
    modifier: Modifier = Modifier, outline: () -> Float = { 0f }, busy: Boolean = false,
) {
    val portrait = ProfilePortraits.byId(avatar)
    val base = Color(profileLight(color, avatar))
    // Offline, before it was ever shown.
    var missing by remember(portrait) { mutableStateOf(false) }
    Box(
        modifier.size(size)
            .drawBehind {
                val shown = outline()
                if (shown > 0f) drawCircle(Color.White.copy(alpha = shown.coerceAtMost(1f)), this.size.minDimension / 2 + 6.dp.toPx(), style = Stroke(2.dp.toPx()))
            }
            .clip(CircleShape)
            // A soft top-left highlight gives the flat colour some depth.
            .background(Brush.linearGradient(listOf(lerp(base, Color.White, 0.22f), base, lerp(base, Color.Black, 0.18f)))),
        contentAlignment = Alignment.Center,
    ) {
        val character = ProfileCharacters.byId(avatar)
        when {
            portrait != null && !missing -> {
                // The whole picture, so large and so far to a side that the face fills the circle.
                val wide = size / (2 * portrait.r); val tall = wide / portrait.aspect
                AsyncImage(
                    portrait.url, null, Modifier.requiredSize(wide, tall).offset(wide * (0.5f - portrait.x), tall * (0.5f - portrait.y)),
                    contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High, onError = { missing = true },
                )
                if (busy) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), Alignment.Center) { CircularProgressIndicator(color = Color.White, modifier = Modifier.size(size * 0.4f)) }
            }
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

/** Faces from anime and shows, then the original characters and the name's first letter, which come in any of the colours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileLookPicker(
    name: String, color: Long, avatar: String?,
    onAvatar: (String?) -> Unit, onColor: (Long) -> Unit, modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val portrait = ProfilePortraits.byId(avatar); val chosen = ProfileCharacters.byId(avatar)
        for ((title, some) in ProfilePortraits.all.groupBy { it.anime }.map { (anime, some) -> (if (anime) "Anime" else "Shows") to some }) Looks(title, portrait?.takeIf { it in some }?.let { if (it.name == it.from) it.name else "${it.name}, ${it.from}" }) {
            for (p in some) Choice(portrait == p, "${p.name}, ${p.from}", { onAvatar(p.id) }) { ProfilePicture(name, color, p.id, 48.dp, Modifier.clearAndSetSemantics {}) }
        }
        Text("Pictures from AniList, TVmaze and Metahub", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Looks("Originals", null) {
            for (c in listOf(null) + ProfileCharacters.all) Choice(portrait == null && chosen == c, c?.name ?: "First letter", { onAvatar(c?.id) }) {
                ProfilePicture(name.ifBlank { "A" }, color, c?.id, 48.dp, Modifier.clearAndSetSemantics {})
            }
        }
        // Portraits bring their own.
        if (portrait == null) FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.SpaceBetween) {
            PROFILE_COLORS.forEachIndexed { i, c ->
                Choice(c == color, "Colour ${i + 1}", { onColor(c) }) { Box(Modifier.size(36.dp).background(Color(c), CircleShape)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Looks(title: String, chosen: String?, pictures: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (chosen != null) Text(chosen, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp), maxItemsInEachRow = if (title == "Originals") 5 else 6) { pictures() }
}

@Composable
private fun Choice(selected: Boolean, label: String, onClick: () -> Unit, content: @Composable () -> Unit) = Box(
    Modifier.border(2.dp, if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
        .clip(CircleShape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = label }
        .padding(5.dp),
) { content() }

/** Near-black with a soft light from each of [colors] melting into the next: every profile's on "Who's watching?", one's own on its PIN page. */
@Composable
fun ProfileHaze(colors: List<Color>, modifier: Modifier = Modifier) {
    if (colors.isEmpty()) return
    // Always as many lights as there can be profiles, so they only change colour when the page does.
    val lights = List(LIGHTS) { animateColorAsState(colors[it * colors.size / LIGHTS], tween(700)) }
    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        // On an oval around the middle, going round from the lower left, so two people get a side each.
        lights.forEachIndexed { i, light ->
            val a = (i + 0.5) / LIGHTS * 2 * PI + PI * 0.6
            val at = Offset(size.width * (0.5f + 0.55f * cos(a).toFloat()), size.height * (0.45f + 0.45f * sin(a).toFloat()))
            val c = light.value
            drawRect(Brush.radialGradient(0f to c.copy(alpha = 0.3f), 0.5f to c.copy(alpha = 0.12f), 1f to c.copy(alpha = 0f), center = at, radius = size.maxDimension * 0.52f))
        }
        // Darker towards the bottom, where the names and keys are.
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.1f), 1f to Color.Black.copy(alpha = 0.6f)))
    }
}

private const val LIGHTS = 8
