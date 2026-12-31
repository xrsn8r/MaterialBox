@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.materialbox.ui

import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.clearGlass
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Stable
import android.content.Context
import android.view.KeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.materialbox.data.sync.SyncManager.PinResult
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PIN_LENGTH = 4

/** The digits typed so far and what came of them. */
@Stable
internal class PinPad(
    private val profile: SyncProfile,
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
    private val isCurrent: () -> Boolean,
    private val check: suspend (String) -> PinResult,
    private val onUnlocked: () -> Unit,
) {
    var pin by mutableStateOf("")
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var wrong by mutableStateOf(false)
        private set
    private var checking by mutableStateOf(false)
    private var unlocked = false
    val shake = Animatable(0f)
    val canDelete get() = pin.isNotEmpty() && !checking

    fun askBiometric(context: Context) = Biometrics.prompt(
        context,
        title = "Unlock ${possessive(profile.name)} profile",
        onFailed = { err -> if (err != null) message = err },
    ) { unlock() }

    fun delete() { pin = pin.dropLast(1) }

    fun press(d: String) {
        if (checking || unlocked || pin.length >= PIN_LENGTH) return
        pin += d
        message = null
        if (pin.length < PIN_LENGTH) return
        checking = true
        scope.launch {
            when (check(pin)) {
                PinResult.OK -> { unlock(); return@launch }
                PinResult.OFFLINE -> {
                    // The phone was already using this profile, so it stays usable offline.
                    if (isCurrent()) { unlock(); return@launch }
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

    private fun unlock() {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        message = null
        unlocked = true
        onUnlocked()
    }
}

@Composable
internal fun rememberPinPad(profile: SyncProfile, isCurrent: Boolean, check: suspend (String) -> PinResult, onUnlocked: () -> Unit): PinPad {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(isCurrent)
    val checkNow by rememberUpdatedState(check)
    val open by rememberUpdatedState(onUnlocked)
    return remember(profile.id) { PinPad(profile, scope, haptics, { current }, { checkNow(it) }) { open() } }
}

/** Asks for a locked profile's PIN: who it is, four dots and the keys, over its colour's haze. */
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
    val glass = LocalLiquidGlass.current
    val pad = rememberPinPad(profile, isCurrent, check, onUnlocked)
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val useBiometric = biometric && remember { Biometrics.available(context) }
    LaunchedEffect(useBiometric) { if (useBiometric) pad.askBiometric(context) }

    val screen = LocalConfiguration.current
    // Sideways and on TVs the picture and the keys sit next to each other.
    val wide = screen.screenWidthDp > screen.screenHeightDp
    val keySize = when {
        screen.screenHeightDp < 480 -> 60.dp
        wide -> 72.dp
        screen.screenHeightDp < 760 -> 66.dp
        else -> 76.dp
    }
    val page = @Composable { Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            // Number buttons on a TV remote type straight into the PIN.
            val digit = (ev.key.nativeKeyCode - KeyEvent.KEYCODE_0).takeIf { it in 0..9 }
            if (digit != null && ev.type == KeyEventType.KeyDown) { pad.press(digit.toString()); true } else false
        },
        contentAlignment = Alignment.Center,
    ) {
        val header = @Composable {
            if (glass) GlassDrop(profile, if (screen.screenHeightDp < 480) 92.dp else if (keySize < 76.dp) 108.dp else 132.dp)
            else ProfileAvatar(profile, if (keySize < 76.dp) 64.dp else 80.dp, outline = { 0.22f })
            Spacer(Modifier.height(16.dp))
            Text(profile.name, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(28.dp))
            PinDots(pad.pin.length, pad.wrong, Modifier.offset { IntOffset(pad.shake.value.roundToInt(), 0) })
            // Only speaks up when something's wrong; its line is always there, so nothing jumps.
            AnimatedContent(pad.message.orEmpty(), label = "message", modifier = Modifier.padding(top = 16.dp)) {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
        val keys = @Composable {
            Keypad(
                DpSize(keySize, keySize), CircleShape, pad.canDelete,
                onDigit = { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); pad.press(it) },
                onDelete = { if (pad.canDelete) { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); pad.delete() } },
                onFingerprint = if (useBiometric) ({ pad.askBiometric(context) }) else null,
            )
        }
        val other = @Composable { TextButton(onClick = onCancel) { Text("Choose another profile", color = if (glass) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant) } }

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
    } }
    if (glass) GlassPinBackdrop(profile, page) else page()
}

@Composable
internal fun PinDots(filled: Int, wrong: Boolean, modifier: Modifier) {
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
internal fun Keypad(keySize: DpSize, shape: Shape, canDelete: Boolean, onDigit: (String) -> Unit, onDelete: () -> Unit, onFingerprint: (() -> Unit)?) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"))
    Column(verticalArrangement = Arrangement.spacedBy(keySize.height * 0.18f)) {
        for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(keySize.width * 0.3f)) {
            for (key in row) when (key) {
                "" -> if (onFingerprint != null) PinKey(keySize, shape, plain = true, onClick = onFingerprint) { Icon(Icons.Rounded.Fingerprint, "Unlock with fingerprint", Modifier.size(32.dp)) }
                else Spacer(Modifier.size(keySize))
                "⌫" -> {
                    val shown by animateFloatAsState(if (canDelete) 1f else 0.3f, label = "delete")
                    PinKey(keySize, shape, Modifier.graphicsLayer { alpha = shown }, plain = true, onClick = onDelete) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete") }
                }
                else -> PinKey(keySize, shape, if (key == "1") Modifier.focusRequester(first) else Modifier, onClick = { onDigit(key) }) {
                    Text(key, style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}

/** A faint disc in the haze, or a drop of glass, that brightens when it's tapped. [plain]: only the icon, until then. */
@Composable
private fun PinKey(size: DpSize, shape: Shape, modifier: Modifier = Modifier, plain: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val focused by source.collectIsFocusedAsState()
    // A quick tap still gets its full flash.
    val flash = remember { Animatable(0f) }
    val on = MaterialTheme.colorScheme.onSurface
    val glass = LocalLiquidGlass.current && !plain
    val rest = if (plain || glass) 0f else 0.07f
    Box(
        modifier.size(size).then(if (glass) Modifier.clearGlass(shape) else Modifier).clip(shape)
            .drawBehind { drawRect(on.copy(alpha = rest + 0.22f * flash.value)) }
            // The remote's focus on TVs.
            .then(if (focused) Modifier.border(3.dp, on, shape) else Modifier)
            .clickable(source, null, role = Role.Button) {
                scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(450)) }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}
