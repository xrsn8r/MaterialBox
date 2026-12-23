@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.materialbox.ui

import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toPath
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.roundToInt

private const val PIN_LENGTH = 4

/** Asks for a locked profile's PIN: who it is, four dots and the keys, over [ProfileBackground]'s haze. */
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
        else -> 76.dp
    }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            // Number buttons on a TV remote type straight into the PIN.
            val digit = (ev.key.nativeKeyCode - KeyEvent.KEYCODE_0).takeIf { it in 0..9 }
            if (digit != null && ev.type == KeyEventType.KeyDown) { press(digit.toString()); true } else false
        },
        contentAlignment = Alignment.Center,
    ) {
        val header = @Composable {
            ProfileAvatar(profile, if (keySize < 76.dp) 64.dp else 80.dp)
            Spacer(Modifier.height(16.dp))
            Text(profile.name, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(28.dp))
            PinDots(pin.length, wrong, Modifier.offset { IntOffset(shake.value.roundToInt(), 0) })
            // Only speaks up when something's wrong; its line is always there, so nothing jumps.
            AnimatedContent(message.orEmpty(), label = "message", modifier = Modifier.padding(top = 16.dp)) {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
        val keys = @Composable {
            Keypad(
                keySize, canDelete = pin.isNotEmpty() && !checking,
                onDigit = { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); press(it) },
                onDelete = { if (pin.isNotEmpty() && !checking) { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); pin = pin.dropLast(1) } },
                onFingerprint = if (useBiometric) ::askBiometric else null,
            )
        }
        val other = @Composable { TextButton(onClick = onCancel) { Text("Choose another profile", color = MaterialTheme.colorScheme.onSurfaceVariant) } }

        if (wide) Row(
            Modifier.safeDrawingPadding().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(72.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { header(); Spacer(Modifier.height(12.dp)); other() }
            keys()
        } else Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // One group in the middle, so tall screens don't open a gap between the dots and the keys.
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                header()
                Spacer(Modifier.height(24.dp))
                keys()
            }
            other()
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** A soft edge around a profile picture [size] wide. Invisible at rest; [open] (0 to 1) grows it. */
@Composable
internal fun Halo(color: Color, size: Dp, open: () -> Float, modifier: Modifier = Modifier) {
    val path = remember { PersonShape.asPath() }
    Canvas(modifier) {
        val o = open()
        if (o > 0.01f) shape(path, center, size.toPx() * (1f + 0.28f * o), o * 40f, color.copy(alpha = (0.28f * o).coerceIn(0f, 1f)))
    }
}

@Composable
private fun PinDots(filled: Int, wrong: Boolean, modifier: Modifier) {
    val on = MaterialTheme.colorScheme.onSurface
    val lit by animateColorAsState(if (wrong) MaterialTheme.colorScheme.error else on, label = "dots")
    Row(modifier.semantics { contentDescription = "$filled of $PIN_LENGTH digits entered" }, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        repeat(PIN_LENGTH) { i ->
            val color by animateColorAsState(if (i < filled) lit else on.copy(alpha = 0.2f), label = "dot")
            Box(Modifier.size(12.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun Keypad(keySize: Dp, canDelete: Boolean, onDigit: (String) -> Unit, onDelete: () -> Unit, onFingerprint: (() -> Unit)?) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"))
    Column(verticalArrangement = Arrangement.spacedBy(keySize * 0.18f)) {
        for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(keySize * 0.32f)) {
            for (key in row) when (key) {
                "" -> if (onFingerprint != null) PinKey(keySize, plain = true, onClick = onFingerprint) { Icon(Icons.Rounded.Fingerprint, "Unlock with fingerprint", Modifier.size(32.dp)) }
                else Spacer(Modifier.size(keySize))
                "⌫" -> {
                    val shown by animateFloatAsState(if (canDelete) 1f else 0.3f, label = "delete")
                    PinKey(keySize, Modifier.graphicsLayer { alpha = shown }, plain = true, onClick = onDelete) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete") }
                }
                else -> PinKey(keySize, if (key == "1") Modifier.focusRequester(first) else Modifier, onClick = { onDigit(key) }) {
                    Text(key, style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}

/** A faint disc in the haze that brightens when it's tapped. [plain]: only the icon, until then. */
@Composable
private fun PinKey(size: Dp, modifier: Modifier = Modifier, plain: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val focused by source.collectIsFocusedAsState()
    // A quick tap still gets its full flash.
    val flash = remember { Animatable(0f) }
    val on = MaterialTheme.colorScheme.onSurface
    val rest = if (plain) 0f else 0.07f
    Box(
        modifier.size(size).clip(CircleShape)
            .drawBehind { drawRect(on.copy(alpha = rest + 0.22f * flash.value)) }
            // The remote's focus on TVs.
            .then(if (focused) Modifier.border(3.dp, on, CircleShape) else Modifier)
            .clickable(source, null, role = Role.Button) {
                scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(450)) }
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
