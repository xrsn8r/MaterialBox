@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.materialbox.ui

import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInput
import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import app.materialbox.data.sync.SyncManager.PinResult
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.math.max
import kotlin.math.roundToInt

private const val PIN_LENGTH = 4

/** What each digit turns into, and the shapes the profile picture steps through as they're typed. */
private val DigitShapes = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Flower)
private val AvatarShapes = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Cookie6Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Clover8Leaf, MaterialShapes.SoftBurst)

/** Asks for a locked profile's PIN, dressed in that profile's colour. */
@Composable
internal fun PinEntry(
    profile: SyncProfile,
    isCurrent: Boolean,
    check: suspend (String) -> PinResult,
    onUnlocked: () -> Unit,
    onCancel: () -> Unit,
    /** Offer fingerprint unlock (the device-only setting is on). */
    biometric: Boolean = false,
    /** The page's background, for the keys to frost. Without it (TV, older Android, Battery Saver) they're see-through. */
    haze: HazeState? = null,
) {
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var unlocked by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val useBiometric = biometric && remember { Biometrics.available(context) }

    fun unlock() {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        message = null
        unlocked = true
        onUnlocked()
    }
    fun askBiometric() {
        Biometrics.prompt(
            context,
            title = "Unlock ${possessive(profile.name)} profile",
            onFailed = { err -> if (err != null) message = err },
        ) { unlock() }
    }
    LaunchedEffect(useBiometric) { if (useBiometric) askBiometric() }

    fun press(d: String) {
        if (checking || unlocked || pin.length >= PIN_LENGTH) return
        pin += d
        message = null
        if (pin.length == PIN_LENGTH) {
            checking = true
            scope.launch {
                when (check(pin)) {
                    PinResult.OK -> { unlock(); return@launch }
                    PinResult.OFFLINE -> {
                        // The phone was already using this profile, so it stays usable offline.
                        if (isCurrent) { unlock(); return@launch }
                        message = "Can't check the PIN without a connection"
                    }
                    PinResult.TOO_MANY -> message = "Too many tries. Wait a minute."
                    PinResult.WRONG -> {
                        message = "Wrong PIN"
                        wrong = true
                        haptics.performHapticFeedback(HapticFeedbackType.Reject)
                        for (x in listOf(22f, -18f, 13f, -8f, 0f)) shake.animateTo(x, spring(stiffness = 2500f))
                    }
                }
                pin = ""
                wrong = false
                checking = false
            }
        }
    }

    val screen = LocalConfiguration.current
    // Sideways and on TVs the picture and the keys sit next to each other.
    val wide = screen.screenWidthDp > screen.screenHeightDp
    val keySize = when {
        screen.screenHeightDp < 480 -> 60.dp
        wide -> 72.dp
        screen.screenHeightDp < 760 -> 66.dp
        else -> 80.dp
    }
    val color = Color(profile.color)
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            // Number buttons on a TV remote type straight into the PIN.
            val digit = (ev.key.nativeKeyCode - KeyEvent.KEYCODE_0).takeIf { it in 0..9 }
            if (digit != null && ev.type == KeyEventType.KeyDown) { press(digit.toString()); true } else false
        },
        contentAlignment = Alignment.Center,
    ) {
        val header = @Composable {
            Header(profile, color, digits = pin.length, message = message, unlocked = unlocked, size = if (wide || keySize < 80.dp) 88.dp else 104.dp)
            Spacer(Modifier.height(20.dp))
            PinSlots(pin.length, wrong, color, Modifier.offset { IntOffset(shake.value.roundToInt(), 0) })
        }
        val keys = @Composable {
            Keypad(
                keySize, color, haze,
                onDigit = { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); press(it) },
                onDelete = { if (pin.isNotEmpty() && !checking) { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); pin = pin.dropLast(1) } },
                onFingerprint = if (useBiometric) ::askBiometric else null,
            )
        }
        val other = @Composable { TextButton(onClick = onCancel) { Text("Choose another profile", color = MaterialTheme.colorScheme.onBackground) } }

        if (wide) Row(
            Modifier.safeDrawingPadding().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(72.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { header(); Spacer(Modifier.height(12.dp)); other() }
            keys()
        } else Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            header()
            Spacer(Modifier.height(28.dp))
            keys()
            Spacer(Modifier.height(12.dp))
            other()
        }
    }
}

/** The profile's colour washing over the page as it opens. */
@Composable
internal fun ColorBurst(progress: () -> Float, color: Color) = Canvas(Modifier.fillMaxSize()) {
    val b = progress()
    if (b > 0f) shape(BurstPath, center, max(size.width, size.height) * 2.2f * b, b * 40f, color.copy(alpha = 0.85f * (1f - b * 0.4f)))
}

private val BurstPath by lazy { MaterialShapes.Cookie9Sided.asPath() }

/** A soft edge around a profile picture [size] wide. Invisible at rest; [open] (0 to 1) grows it. */
@Composable
internal fun Halo(color: Color, size: Dp, open: () -> Float, modifier: Modifier = Modifier) {
    val path = remember { MaterialShapes.Cookie9Sided.asPath() }
    Canvas(modifier) {
        val o = open()
        if (o > 0.01f) shape(path, center, size.toPx() * (1f + 0.28f * o), o * 40f, color.copy(alpha = (0.28f * o).coerceIn(0f, 1f)))
    }
}

/** The picture, who it is, and what to do (or what went wrong). */
@Composable
private fun Header(profile: SyncProfile, color: Color, digits: Int, message: String?, unlocked: Boolean, size: Dp) {
    // Each digit makes the edge around the picture grow a little.
    val open by animateFloatAsState(digits / PIN_LENGTH.toFloat(), spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "open")
    Box(Modifier.size(size * 1.4f), contentAlignment = Alignment.Center) {
        Halo(color, size, { open }, Modifier.matchParentSize())
        ProfileAvatar(profile, size, shape = rememberSteppingShape(AvatarShapes, digits))
    }
    Text(greeting(LocalTime.now().hour), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(profile.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    AnimatedContent(message, label = "message", modifier = Modifier.padding(top = 4.dp)) { m ->
        Text(
            m ?: if (unlocked) "Welcome back" else "Enter your PIN",
            style = MaterialTheme.typography.bodyLarge,
            color = if (m != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

internal fun greeting(hour: Int) = when (hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

/** Four rings; each digit pops in as its own shape. */
@Composable
private fun PinSlots(filled: Int, wrong: Boolean, color: Color, modifier: Modifier) {
    val onBackground = MaterialTheme.colorScheme.onBackground
    val fill by animateColorAsState(if (wrong) MaterialTheme.colorScheme.error else lerp(color, onBackground, 0.35f), label = "slot")
    Row(
        modifier.semantics { contentDescription = "$filled of $PIN_LENGTH digits entered" },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(PIN_LENGTH) { i ->
            val on by animateFloatAsState(if (i < filled) 1f else 0f, spring(0.45f, Spring.StiffnessMediumLow), label = "digit")
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(16.dp).graphicsLayer { alpha = (1f - on).coerceIn(0f, 1f) }.border(2.dp, onBackground.copy(alpha = 0.5f), CircleShape))
                Box(
                    Modifier.size(32.dp)
                        .graphicsLayer { scaleX = on.coerceAtLeast(0f); scaleY = scaleX; rotationZ = (1f - on) * -120f }
                        .background(fill, DigitShapes[i].toShape()),
                )
            }
        }
    }
}

@Composable
private fun Keypad(keySize: Dp, color: Color, haze: HazeState?, onDigit: (String) -> Unit, onDelete: () -> Unit, onFingerprint: (() -> Unit)?) {
    val first = remember { FocusRequester() }
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { arrived = true; runCatching { first.requestFocus() } }
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"))
    Column(verticalArrangement = Arrangement.spacedBy(keySize * 0.16f)) {
        rows.forEachIndexed { y, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(keySize * 0.24f)) {
                row.forEachIndexed { x, key ->
                    // The keys ripple in from the top left.
                    val shown by animateFloatAsState(if (arrived) 1f else 0f, tween(380, delayMillis = (x + y) * 45, easing = EaseOutBack), label = "arrive")
                    val place = Modifier.size(keySize).graphicsLayer { alpha = shown.coerceIn(0f, 1f); scaleX = 0.5f + 0.5f * shown; scaleY = scaleX }
                    when (key) {
                        "" -> if (onFingerprint != null) PinKey(color, haze, PeopleShapes.of(0), place, onClick = onFingerprint) {
                            Icon(Icons.Rounded.Fingerprint, "Unlock with fingerprint", Modifier.size(keySize * 0.42f))
                        } else Spacer(place)
                        "⌫" -> PinKey(color, haze, PeopleShapes.of(2), place, onClick = onDelete) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete") }
                        else -> PinKey(
                            color, haze, PeopleShapes.of(key.toInt()),
                            if (key == "1") place.focusRequester(first) else place,
                            onClick = { onDigit(key) },
                        ) { Text(key, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

/** A key of the same frosted glass as the navigation bar. It lights up in [color] and turns into [pressed] when it's tapped. */
@Composable
private fun PinKey(color: Color, haze: HazeState?, pressed: RoundedPolygon, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val down by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    // A quick tap would be over before the shape had time to change, so it plays out after letting go.
    val pop = remember { Animatable(0f) }
    LaunchedEffect(down) { if (down) pop.animateTo(1f, tween(90)) else pop.animateTo(0f, spring(0.6f, Spring.StiffnessLow)) }
    val lit = pop.value.coerceIn(0f, 1f)
    val shape = rememberMorphShape(MaterialShapes.Circle, pressed, lit)
    val onBackground = MaterialTheme.colorScheme.onBackground
    // Tinted with the profile's colour, or the glass turns into a black disc in dark mode.
    val style = HazeMaterials.ultraThin(lerp(MaterialTheme.colorScheme.surfaceContainerHighest, color, 0.4f))
    val edge = remember(onBackground) { Brush.verticalGradient(listOf(onBackground.copy(alpha = 0.32f), onBackground.copy(alpha = 0.06f))) }
    Box(
        modifier
            .clip(shape)
            .then(if (haze != null) Modifier.hazeBlur(HazeInput.Sources(haze), style).background(onBackground.copy(alpha = 0.05f)) else Modifier.background(onBackground.copy(alpha = 0.09f)))
            .background(color.copy(alpha = lit))
            // Light catching the rim; a clear outline for the remote's focus on TVs.
            .then(if (focused) Modifier.border(3.dp, onBackground, shape) else Modifier.border(1.dp, edge, shape))
            .clickable(source, LocalIndication.current, role = Role.Button) {
                scope.launch { pop.snapTo(1f); pop.animateTo(0f, spring(0.6f, Spring.StiffnessLow)) }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** (Material's own polygon toPath is only for composables.) */
private fun RoundedPolygon.asPath(): Path = Morph(this, this).toPath(0f)

/** Draws a unit-sized Material shape [size] pixels wide around [at]. */
private fun DrawScope.shape(path: Path, at: Offset, size: Float, degrees: Float, color: Color, style: DrawStyle = Fill) {
    withTransform({
        translate(at.x, at.y)
        rotate(degrees, Offset.Zero)
        scale(size, size, Offset.Zero)
        translate(-0.5f, -0.5f)
    }) { drawPath(path, color, style = if (style is Stroke) Stroke(style.width / size) else style) }
}
