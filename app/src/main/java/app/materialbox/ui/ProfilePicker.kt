package app.materialbox.ui

import app.materialbox.data.attempt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.EaseOutBack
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.materialbox.data.ThemeMode
import app.materialbox.data.featuredItems
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    LaunchedEffect(state.signedIn) { if (state.signedIn) attempt { sync.profiles() } }

    // Asked for from Settings (TV's "Switch profile"): show it again, even with the launch prompt off.
    var forced by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ProfilePickerTrigger.requests) {
        if (ProfilePickerTrigger.requests > 0) { forced = true; done = false; pinFor = null }
    }
    val current = profiles.firstOrNull { it.id == state.profileId }
    // A locked current profile can't be skipped with back.
    val show = !done && state.signedIn && profiles.isNotEmpty() &&
        (forced || (ask && (profiles.size > 1 || current?.locked == true)))

    // The PIN page (if there was one) stays up while the other profile loads, then the haze lifts.
    fun open(p: SyncProfile) {
        if (switching != null) return
        switching = p.id
        scope.launch {
            if (p.id != state.profileId) attempt { sync.switchTo(p) }
            done = true
            switching = null
        }
    }

    if (show) DarkSystemBars()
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
          // Always dark, whatever the app's theme.
          MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            val pinProfile = profiles.firstOrNull { it.id == pinFor }
            // On a TV the page follows the profile the remote is on.
            var highlighted by remember { mutableStateOf<String?>(null) }
            val shown = pinProfile ?: profiles.firstOrNull { it.id == (switching ?: highlighted ?: state.profileId) } ?: profiles.firstOrNull()
            val tone = shown?.let { Color(it.color) } ?: MaterialTheme.colorScheme.primary
            ProfileBackground(tone, rememberHomeArtwork())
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
          } }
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
    var arrived by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Who's watching?", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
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
                        p, avatar, current = p.id == currentId, busy = switching == p.id, enabled = switching == null,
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
    avatar: Dp,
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
    // The profile in use has a slim edge around it; touching or focusing one makes it grow.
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
            Halo(color, avatar, { open }, Modifier.matchParentSize())
            Box {
                ProfileAvatar(p, avatar, ring = focused, busy = busy, shape = rememberMorphShape(press, PersonShape, MaterialShapes.Circle))
                if (p.locked) Box(
                    Modifier.align(Alignment.BottomEnd).size(34.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface) }
            }
        }
        Text(
            p.name,
            style = if (avatar < 90.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = if (current || focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileAvatar(p: SyncProfile, size: Dp, ring: Boolean = false, busy: Boolean = false, shape: Shape = PersonShape.toShape()) {
    val base = Color(p.color)
    Box(
        Modifier.size(size)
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
 * Near-black with something from Home blurred into a haze behind it. Without artwork (first launch, or a TV,
 * where blur costs too much) the haze has the profile's colour. Never what a locked profile has been watching.
 */
@Composable
internal fun ProfileBackground(color: Color, artwork: Painter? = null) {
    val now by animateColorAsState(color, tween(500), label = "tone")
    val art by animateFloatAsState(if (artwork != null) 1f else 0f, tween(900), label = "artwork")
    val grain = remember { grainBrush() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            fun haze(at: Offset, strength: Float) = drawRect(
                Brush.radialGradient(
                    0f to now.copy(alpha = strength), 0.5f to now.copy(alpha = strength * 0.4f), 1f to now.copy(alpha = 0f),
                    center = at, radius = size.maxDimension * 0.6f,
                ),
                alpha = 1f - art,
            )
            haze(Offset(size.width * 0.15f, size.height * 0.05f), 0.3f)
            haze(Offset(size.width, size.height * 0.75f), 0.16f)
        }
        if (artwork != null) Image(
            artwork, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = art * 0.62f; scaleX = 1.2f; scaleY = 1.2f }.blur(56.dp, BlurredEdgeTreatment.Rectangle),
        )
        Canvas(Modifier.fillMaxSize()) {
            // Darker towards the keys, and enough grain to stop the haze from showing bands.
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.85f)))
            drawRect(grain, alpha = 0.06f, blendMode = BlendMode.Overlay)
        }
    }
}

/** A backdrop from the Home rows saved on this device, small since it's only ever seen blurred. Null until it's loaded. */
@Composable
private fun rememberHomeArtwork(): Painter? {
    val container = LocalAppContainer.current
    if (container.isTv) return null
    val context = LocalContext.current
    val url by produceState<String?>(null) {
        val addons = container.addons.addons.first().map { it.manifestUrl }
        value = container.homeCache.read(addons)?.let(::featuredItems)?.firstNotNullOfOrNull { it.background }
    }
    val painter = rememberAsyncImagePainter(remember(url) { ImageRequest.Builder(context).data(url).size(320).build() })
    val state by painter.state.collectAsState()
    return painter.takeIf { state is AsyncImagePainter.State.Success }
}

/** Light clock and icons while the page is up, also when the app is in light mode. */
@Composable
private fun DarkSystemBars() {
    if (LocalDarkTheme.current) return
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false; bars.isAppearanceLightNavigationBars = false
        onDispose { bars.isAppearanceLightStatusBars = before.first; bars.isAppearanceLightNavigationBars = before.second }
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
