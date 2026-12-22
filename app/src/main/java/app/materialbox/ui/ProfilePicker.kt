package app.materialbox.ui

import java.time.LocalTime
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.State
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp

/**
 * "Who's watching?" shown once when the app starts, if the account has more than one profile.
 * Picking the current profile just closes it; another one saves this profile and switches.
 * Profiles with a PIN (set on the web page) ask for it first.
 */
/** Lets other screens open the profile picker on demand. */
object ProfilePickerTrigger {
    var requests by mutableIntStateOf(0)
        private set
    fun request() { requests++ }
}

@Composable
fun ProfilePickerAtLaunch() {
    val sync = LocalAppContainer.current.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val profiles by sync.cachedProfiles.collectAsStateWithLifecycle(initialValue = emptyList())
    val ask by sync.askAtLaunch.collectAsStateWithLifecycle(initialValue = false)
    // Survives rotation, not a fresh start of the app.
    var done by rememberSaveable { mutableStateOf(false) }
    var switching by rememberSaveable { mutableStateOf<String?>(null) }
    var pinFor by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Refresh the list in the background (profiles may have been added on the web page).
    LaunchedEffect(state.signedIn) { if (state.signedIn) runCatching { sync.profiles() } }

    val burst = remember { Animatable(0f) }
    // Asked for from Settings (TV's "Switch profile"): show it again, even with the launch prompt off.
    var forced by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ProfilePickerTrigger.requests) {
        if (ProfilePickerTrigger.requests > 0) { forced = true; done = false; pinFor = null; burst.snapTo(0f) }
    }
    val current = profiles.firstOrNull { it.id == state.profileId }
    // A locked current profile can't be skipped with back.
    val show = !done && state.signedIn && profiles.isNotEmpty() &&
        (forced || (ask && (profiles.size > 1 || current?.locked == true)))

    // The PIN page (if there was one) stays up while the other profile loads, then its colour washes over.
    fun open(p: SyncProfile) {
        if (switching != null) return
        switching = p.id
        scope.launch {
            if (p.id != state.profileId) runCatching { sync.switchTo(p) }
            burst.animateTo(1f, tween(280))
            done = true
            switching = null
        }
    }

    AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut(tween(350)) + scaleOut(tween(350), targetScale = 1.06f)) {
        BackHandler {
            when {
                switching != null -> Unit
                pinFor != null -> pinFor = null
                current?.locked != true -> done = true
            }
        }
        // Keeps remote (D-pad) focus inside the picker on TVs, so it can't wander to the page behind.
        Box(Modifier.fillMaxSize().clickable(enabled = false) {}.focusProperties { onExit = { cancelFocusChange() } }.focusGroup()) {
          CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            GradientGrainBackground(profiles.map { Color(it.color) })
            val pinProfile = profiles.firstOrNull { it.id == pinFor }
            // On a TV the page follows the profile the remote is on.
            var highlighted by remember { mutableStateOf<String?>(null) }
            val shown = pinProfile ?: profiles.firstOrNull { it.id == (switching ?: highlighted ?: state.profileId) } ?: profiles.firstOrNull()
            val tone = shown?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary
            DriftingShapes(tone)
            val biometricOn by LocalAppContainer.current.settings.biometricUnlock.collectAsStateWithLifecycle(initialValue = false)
            AnimatedContent(
                pinProfile,
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(150)) },
                label = "picker",
                modifier = Modifier.fillMaxSize(),
            ) { target ->
                if (target == null) {
                    ProfileGrid(profiles, state.profileId, switching, onHighlight = { highlighted = it.id }) { p ->
                        if (p.locked) pinFor = p.id else open(p)
                    }
                } else {
                    PinEntry(
                        profile = target,
                        isCurrent = target.id == state.profileId,
                        check = { pin -> sync.checkPin(target.id, pin) },
                        onUnlocked = { open(target) },
                        onCancel = { pinFor = null },
                        biometric = biometricOn,
                    )
                }
            }
            ColorBurst({ burst.value }, tone)
          }
        }
    }
}

@Composable
internal fun ProfileGrid(
    profiles: List<SyncProfile>,
    currentId: String?,
    switching: String?,
    onHighlight: (SyncProfile) -> Unit = {},
    onPick: (SyncProfile) -> Unit,
) {
    // Fewer profiles get bigger pictures.
    val avatar = when {
        profiles.size <= 2 -> 116.dp
        profiles.size <= 6 -> 96.dp
        else -> 78.dp
    }
    val spin = rememberSpin()
    var arrived by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(greeting(LocalTime.now().hour), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Who's watching?", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val start = remember { FocusRequester() }
                val startId = profiles.firstOrNull { it.id == currentId }?.id ?: profiles.firstOrNull()?.id
                profiles.forEachIndexed { i, p ->
                    // They pop in one after another.
                    val shown by animateFloatAsState(if (arrived) 1f else 0f, tween(420, delayMillis = i * 80, easing = EaseOutBack), label = "arrive")
                    ProfileChoice(
                        p, i, avatar, spin, current = p.id == currentId, busy = switching == p.id, enabled = switching == null,
                        onHighlight = { onHighlight(p) },
                        modifier = Modifier.graphicsLayer { alpha = shown.coerceIn(0f, 1f); scaleX = 0.5f + 0.5f * shown; scaleY = scaleX }
                            .then(if (p.id == startId) Modifier.focusRequester(start) else Modifier),
                    ) { onPick(p) }
                }
                // With a remote, start on the current profile.
                LaunchedEffect(Unit) { arrived = true; runCatching { start.requestFocus() } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileChoice(
    p: SyncProfile,
    index: Int,
    avatar: Dp,
    spin: State<Float>?,
    current: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onHighlight: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (focused) 1.1f else 1f, label = "focus")
    // The profile in use has its halos part open; touching or focusing one opens them all the way.
    val open by animateFloatAsState(if (down || focused || busy) 1f else if (current) 0.5f else 0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "open")
    val color = Color(p.color)
    Column(
        modifier.width(avatar * 1.45f)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onHighlight() }
            .graphicsLayer { scaleX = grow; scaleY = grow }
            // No ripple: the picture itself answers by changing shape.
            .clickable(press, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = p.name + if (p.locked) ", locked" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(avatar * 1.45f), contentAlignment = Alignment.Center) {
            Halos(color, avatar * 0.92f, { open }, spin, Modifier.matchParentSize())
            Box {
                ProfileAvatar(p, avatar, ring = focused, busy = busy, shape = rememberMorphShape(press, PeopleShapes.of(index), PeopleShapes.of(index + 1)))
                if (p.locked) Box(
                    Modifier.align(Alignment.BottomEnd).size(34.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialShapes.Cookie9Sided.toShape()),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface) }
            }
        }
        Text(
            p.name,
            style = if (avatar < 90.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = if (current || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileAvatar(p: SyncProfile, size: Dp, ring: Boolean = false, busy: Boolean = false, shape: Shape = MaterialShapes.Cookie9Sided.toShape()) {
    val base = Color(p.color)
    Box(
        Modifier.size(size)
            // A glow in the profile's colour. (A real shadow is very slow to draw for a shape like this.)
            .drawBehind {
                val r = this.size.minDimension * 0.58f
                drawCircle(Brush.radialGradient(0.75f to base.copy(alpha = 0.45f), 1f to Color.Transparent, center = center, radius = r), radius = r)
            }
            .clip(shape)
            // A soft top-left highlight gives the flat colour some depth.
            .background(Brush.linearGradient(listOf(lerpColor(base, Color.White, 0.22f), base, lerpColor(base, Color.Black, 0.18f))))
            .then(if (ring) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(size * 0.4f))
        else Text(p.name.take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * A slowly drifting mesh of soft colour blobs (from the profiles' colours) with film grain on top.
 */
@Composable
internal fun GradientGrainBackground(colors: List<Color>) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val palette = (colors.distinct() + primary + tertiary).take(4)
    // Read only while drawing, so the drift never recomposes the picker; it holds still in Battery Saver.
    val drift = if (LocalPowerSave.current) null else rememberInfiniteTransition(label = "mesh").animateFloat(
        0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart),
        label = "t",
    )
    val grain = remember { grainBrush() }
    Canvas(Modifier.fillMaxSize()) {
        val t = drift?.value ?: 0f
        drawRect(bg)
        val w = size.width; val h = size.height
        // Blobs small enough that their colours stay distinct instead of mixing to grey.
        val r = maxOf(w, h) * 0.42f
        // Each blob circles its own anchor at a different speed and phase.
        val anchors = listOf(Offset(0.05f, 0.12f), Offset(0.98f, 0.34f), Offset(0.1f, 0.78f), Offset(0.92f, 1.02f))
        palette.forEachIndexed { i, c ->
            val a = anchors[i % anchors.size]
            val speed = 1f + i * 0.35f
            val center = Offset(
                w * (a.x + 0.12f * cos(t * speed + i * 1.7f)),
                h * (a.y + 0.08f * sin(t * speed + i * 2.3f)),
            )
            val alpha = if (dark) 0.34f else 0.32f
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = alpha), c.copy(alpha = 0f)), center, r), r, center)
        }
        // A gentle vignette keeps the edges calm and the text readable.
        drawRect(Brush.radialGradient(listOf(Color.Transparent, bg.copy(alpha = if (dark) 0.9f else 0.5f)), Offset(w / 2, h / 2), maxOf(w, h) * 0.7f))
        // Overlay keeps blacks black: the grain only textures the colour, it doesn't grey it out.
        drawRect(grain, alpha = if (dark) 0.12f else 0.08f, blendMode = BlendMode.Overlay)
    }
}

/** A small tile of random noise, repeated across the screen. */
private fun grainBrush(): ShaderBrush {
    val n = 160
    val rnd = Random(7)
    val pixels = IntArray(n * n) {
        val v = rnd.nextInt(256)
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    val bitmap = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    return ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
}

/** "Kids' PIN", "Alex's PIN". */
internal fun possessive(name: String) = if (name.endsWith('s', ignoreCase = true)) "$name'" else "$name's"

private fun lerpColor(a: Color, b: Color, f: Float) = lerp(a, b, f)
