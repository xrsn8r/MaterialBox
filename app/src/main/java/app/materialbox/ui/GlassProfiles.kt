package app.materialbox.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.common.LiquidUnder
import app.materialbox.common.clearGlass
import app.materialbox.common.profileLight
import app.materialbox.common.rememberDrift
import app.materialbox.data.sync.SyncProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// "Who's watching?" in the Liquid glass style.

/** Everyone in pairs, each a drop of glass over a slow blob of their colour. On its side they stand in a row. */
@Composable
internal fun GlassProfiles(profiles: List<SyncProfile>, switching: String?, onPick: (SyncProfile) -> Unit) {
    var page by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val drops = remember { mutableStateMapOf<String, Offset>() }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { page = it }) {
        val wide = maxWidth > maxHeight
        val across = if (wide) profiles.size.coerceIn(2, 4) else 2
        val drop = when { wide -> minOf(136.dp, maxHeight * 0.34f); profiles.size > 4 || maxHeight < 720.dp -> 132.dp; else -> 154.dp }
        LiquidUnder(Modifier.fillMaxSize(), clear = true, behind = {
            Blobs(profiles.mapIndexedNotNull { i, p -> drops[p.id]?.let { Blob(it, Color(profileLight(p.color, p.avatar)), side = if (i % across < across / 2) -1f else 1f) } }, drop)
        }) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val room = maxHeight; val title = if (wide) 72.dp else 128.dp
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.heightIn(min = title), Alignment.BottomCenter) { Text("Who's watching?", style = MaterialTheme.typography.headlineLarge) }
                    Column(
                        Modifier.heightIn(min = (room - title).coerceAtLeast(0.dp)).padding(top = 24.dp, bottom = if (wide) 24.dp else title),
                        Arrangement.spacedBy(if (wide) 20.dp else 38.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                    ) {
                        for (few in profiles.chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 34.dp else 24.dp)) {
                            for (p in few) {
                                val shown by animateFloatAsState(if (switching == null || switching == p.id) 1f else 0.4f, label = "others")
                                Column(
                                    Modifier.graphicsLayer { alpha = shown }.clickable(null, null, enabled = switching == null, role = Role.Button) { onPick(p) }
                                        .semantics(mergeDescendants = true) { contentDescription = p.name + if (p.locked) ", locked" else "" },
                                    Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
                                ) {
                                    GlassDrop(p, drop, Modifier.onGloballyPositioned { at -> page?.takeIf { it.isAttached }?.let { drops[p.id] = it.localPositionOf(at, Offset(at.size.width / 2f, at.size.height / 2f)) } }, busy = switching == p.id)
                                    Row(Modifier.widthIn(max = drop + 16.dp).clearAndSetSemantics {}, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                                        if (p.locked) Icon(Icons.Rounded.Lock, null, Modifier.size(15.dp), tint = Color.White.copy(alpha = 0.7f))
                                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What's behind the PIN page's glass: the blobs of one person, around their picture and the keys. */
@Composable
internal fun GlassPinBackdrop(profile: SyncProfile, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val color = Color(profileLight(profile.color, profile.avatar)); val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
    val places = if (w > h) listOf(0.24f to 0.34f, 0.62f to 0.3f, 0.82f to 0.74f) else listOf(0.5f to 0.2f, 0.26f to 0.56f, 0.76f to 0.76f)
    LiquidUnder(Modifier.fillMaxSize(), clear = true, behind = {
        Blobs(places.mapIndexed { i, (x, y) -> Blob(Offset(x * w, y * h), if (i == 1) lerp(color, Color.White, 0.12f) else color, if (i % 2 == 0) -1f else 1f) }, 170.dp)
    }) { content() }
}

/** A profile's picture set in a ring of glass, which swells under a finger. */
@Composable
internal fun GlassDrop(p: SyncProfile, size: Dp, modifier: Modifier = Modifier, busy: Boolean = false) = Box(modifier.size(size).clearGlass(CircleShape), Alignment.Center) {
    Box(Modifier.clip(CircleShape)) { ProfileAvatar(p, size - size * 0.12f, busy = busy) }
}

/** [side]: which way it leans, to the left or the right. */
private class Blob(val at: Offset, val color: Color, val side: Float)

/** Soft light on black that wanders around its place, so slowly that you notice it only when you look again. */
@Composable
private fun Blobs(blobs: List<Blob>, drop: Dp) {
    val at = rememberDrift(true, WRAP)
    Box(Modifier.fillMaxSize().background(Color.Black).drawBehind {
        val d = drop.toPx(); val t = at.value * 2 * PI.toFloat() / WRAP
        blobs.forEachIndexed { i, b ->
            // Every pace fits the wrap a whole number of times, so nothing jumps.
            val a = t * (70 + 11 * i) + i * 1.9f
            val center = b.at + Offset(d * (0.2f * b.side + 0.2f * sin(a)), d * (0.1f + 0.2f * cos(a + i)))
            val r = d * (1.02f + 0.08f * sin(a * 2)); val c = b.color
            drawCircle(Brush.radialGradient(0f to c.copy(alpha = 0.95f), 0.35f to c.copy(alpha = 0.82f), 0.6f to c.copy(alpha = 0.46f), 0.82f to c.copy(alpha = 0.13f), 1f to c.copy(alpha = 0f), center = center, radius = r), r, center)
        }
    })
}

private const val WRAP = 3_600f
