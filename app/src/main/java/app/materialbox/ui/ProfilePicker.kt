package app.materialbox.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.foundation.LocalIndication
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.animation.core.animateFloatAsState
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.sync.SyncManager.PinResult
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import android.view.KeyEvent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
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

    // Asked for from Settings (TV's "Switch profile"): show it again, even with the launch prompt off.
    var forced by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ProfilePickerTrigger.requests) {
        if (ProfilePickerTrigger.requests > 0) { forced = true; done = false }
    }
    val current = profiles.firstOrNull { it.id == state.profileId }
    // A locked current profile can't be skipped with back.
    val show = !done && state.signedIn && profiles.isNotEmpty() &&
        (forced || (ask && (profiles.size > 1 || current?.locked == true)))

    fun open(p: SyncProfile) {
        if (p.id == state.profileId) { done = true; return }
        switching = p.id
        scope.launch {
            runCatching { sync.switchTo(p) }
            switching = null
            done = true
        }
    }

    AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut(tween(350)) + scaleOut(tween(350), targetScale = 1.06f)) {
        BackHandler {
            when {
                pinFor != null -> pinFor = null
                current?.locked != true -> done = true
            }
        }
        // Keeps remote (D-pad) focus inside the picker on TVs, so it can't wander to the page behind.
        Box(Modifier.fillMaxSize().clickable(enabled = false) {}.focusProperties { onExit = { cancelFocusChange() } }.focusGroup()) {
          CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            GradientGrainBackground(profiles.map { Color(it.color) })
            val pinProfile = profiles.firstOrNull { it.id == pinFor }
            val biometricOn by LocalAppContainer.current.settings.biometricUnlock.collectAsStateWithLifecycle(initialValue = false)
            AnimatedContent(
                pinProfile,
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(150)) },
                label = "picker",
                modifier = Modifier.fillMaxSize(),
            ) { target ->
                if (target == null) {
                    ProfileGrid(profiles, state.profileId, switching) { p ->
                        if (p.locked) pinFor = p.id else open(p)
                    }
                } else {
                    PinEntry(
                        profile = target,
                        isCurrent = target.id == state.profileId,
                        check = { pin -> sync.checkPin(target.id, pin) },
                        onUnlocked = { pinFor = null; open(target) },
                        onCancel = { pinFor = null },
                        biometric = biometricOn,
                    )
                }
            }
          }
        }
    }
}

@Composable
internal fun ProfileGrid(profiles: List<SyncProfile>, currentId: String?, switching: String?, onPick: (SyncProfile) -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Text("Who's watching?", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                val start = remember { FocusRequester() }
                val startId = profiles.firstOrNull { it.id == currentId }?.id ?: profiles.firstOrNull()?.id
                profiles.forEach { p ->
                    ProfileChoice(
                        p, current = p.id == currentId, busy = switching == p.id, enabled = switching == null,
                        modifier = if (p.id == startId) Modifier.focusRequester(start) else Modifier,
                    ) { onPick(p) }
                }
                // With a remote, start on the current profile.
                LaunchedEffect(Unit) { runCatching { start.requestFocus() } }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileChoice(p: SyncProfile, current: Boolean, busy: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (focused) 1.12f else 1f, label = "focus")
    Column(
        modifier.width(120.dp)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer { scaleX = grow; scaleY = grow }
            .clip(MaterialTheme.shapes.extraLarge)
            .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, MaterialTheme.shapes.extraLarge) else Modifier)
            .clickable(press, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick).padding(8.dp)
            .semantics { contentDescription = p.name + if (p.locked) ", locked" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box {
            ProfileAvatar(p, 96.dp, ring = current, busy = busy, shape = rememberMorphShape(press, MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf))
            if (p.locked) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 2.dp).size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileAvatar(p: SyncProfile, size: Dp, ring: Boolean = false, busy: Boolean = false, shape: Shape = MaterialShapes.Cookie9Sided.toShape()) {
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
            .then(if (ring) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(size * 0.4f))
        else Text(p.name.take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun PinEntry(
    profile: SyncProfile,
    isCurrent: Boolean,
    check: suspend (String) -> PinResult,
    onUnlocked: () -> Unit,
    onCancel: () -> Unit,
    /** Offer fingerprint unlock (the device-only setting is on). */
    biometric: Boolean = false,
) {
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val useBiometric = biometric && remember { Biometrics.available(context) }
    fun askBiometric() {
        Biometrics.prompt(
            context,
            title = "Unlock ${possessive(profile.name)} profile",
            onFailed = { err -> if (err != null) message = err },
        ) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onUnlocked() }
    }
    LaunchedEffect(useBiometric) { if (useBiometric) askBiometric() }

    fun press(d: String) {
        if (checking || pin.length >= 4) return
        pin += d
        message = null
        if (pin.length == 4) {
            checking = true
            scope.launch {
                when (check(pin)) {
                    PinResult.OK -> { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onUnlocked() }
                    PinResult.OFFLINE -> {
                        // The phone was already using this profile, so it stays usable offline.
                        if (isCurrent) onUnlocked() else message = "Can't check the PIN without a connection"
                    }
                    PinResult.TOO_MANY -> message = "Too many tries. Wait a minute."
                    PinResult.WRONG -> {
                        message = "Wrong PIN"
                        haptics.performHapticFeedback(HapticFeedbackType.Reject)
                        for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, spring(stiffness = 2500f))
                    }
                }
                pin = ""
                checking = false
            }
        }
    }

    // Short screens (TVs are 540 dp tall) get a compact pad so all the keys fit.
    val compact = LocalConfiguration.current.screenHeightDp < 640
    val keySize = if (compact) 52.dp else 76.dp
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            // Number buttons on a TV remote type straight into the PIN.
            val digit = (ev.key.nativeKeyCode - KeyEvent.KEYCODE_0).takeIf { it in 0..9 }
            if (digit != null && ev.type == KeyEventType.KeyDown) { press(digit.toString()); true } else false
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.safeDrawingPadding().padding(if (compact) 12.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ProfileAvatar(profile, if (compact) 52.dp else 80.dp)
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            Text("Enter ${possessive(profile.name)} PIN", style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
            Row(
                Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }
                    .semantics { contentDescription = "${pin.length} of 4 digits entered" },
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                repeat(4) { i ->
                    val filled = i < pin.length
                    Box(
                        Modifier.size(16.dp).clip(CircleShape)
                            .background(if (filled) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                            .border(2.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = if (filled) 1f else 0.5f), CircleShape),
                    )
                }
            }
            Box(Modifier.height(if (compact) 28.dp else 40.dp), contentAlignment = Alignment.Center) {
                if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"))
            val firstKey = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { firstKey.requestFocus() } }
            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp)) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 22.dp)) {
                        row.forEach { key ->
                            when (key) {
                                "" -> if (useBiometric) Box(
                                    Modifier.size(keySize).clip(CircleShape).clickable(role = Role.Button) { askBiometric() },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Fingerprint, "Unlock with fingerprint") } else Spacer(Modifier.size(keySize))
                                "⌫" -> Box(
                                    Modifier.size(keySize).clip(CircleShape)
                                        .clickable(role = Role.Button) { if (pin.isNotEmpty() && !checking) pin = pin.dropLast(1) },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete") }
                                else -> {
                                  val source = remember { MutableInteractionSource() }
                                  val keyFocused by source.collectIsFocusedAsState()
                                  Surface(
                                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); press(key) },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                                    // A clear outline for the remote's focus on TVs.
                                    border = if (keyFocused) BorderStroke(3.dp, MaterialTheme.colorScheme.onBackground) else null,
                                    interactionSource = source,
                                    modifier = Modifier.size(keySize).then(if (key == "1") Modifier.focusRequester(firstKey) else Modifier),
                                  ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(key, style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                                    }
                                }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onCancel) { Text("Choose another profile") }
        }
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
