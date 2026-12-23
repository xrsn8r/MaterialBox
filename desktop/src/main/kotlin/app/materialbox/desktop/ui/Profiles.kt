package app.materialbox.desktop.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import app.materialbox.ui.ProfileLookPicker
import app.materialbox.ui.ProfilePicture
import app.materialbox.data.attempt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.data.ThemeMode
import app.materialbox.data.sync.SyncManager.PinResult
import app.materialbox.data.sync.SyncProfile
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PIN_LENGTH = 4

/** "Who's watching?" and the PIN page: always dark, over artwork from Home blurred into a haze, like the phone. */
@Composable
fun ProfilePicker(profiles: List<SyncProfile>, current: String?, onDone: () -> Unit) {
    val sync = LocalContainer.current.sync
    val scope = rememberCoroutineScope()
    var locked by remember { mutableStateOf<SyncProfile?>(null) }
    // The profile already in use only needs opening, which also works without a connection.
    fun choose(p: SyncProfile) = scope.launch { if (p.id != current) attempt { sync.switchTo(p) }; onDone() }
    MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                ProfileBackground(Color((locked ?: profiles.firstOrNull { it.id == current } ?: profiles.first()).color), rememberHomeArtwork())
                AnimatedContent(locked, Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { l ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        if (l != null) PinPage(l, isCurrent = l.id == current, check = { sync.checkPin(l.id, it) }, onCancel = { locked = null }) { choose(l) }
                        else People(profiles, current) { p -> if (p.locked) locked = p else choose(p) }
                    }
                }
            }
        }
    }
}

@Composable
private fun People(profiles: List<SyncProfile>, current: String?, onPick: (SyncProfile) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(36.dp)) {
        Text("Who's watching?", style = MaterialTheme.typography.displaySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            profiles.forEach { p ->
                val interaction = remember { MutableInteractionSource() }
                Column(
                    Modifier.width(130.dp).hoverGrow(interaction).clickable(interaction, null, role = Role.Button) { onPick(p) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box {
                        Avatar(p, 112.dp, ring = p.id == current)
                        if (p.locked) Box(Modifier.align(Alignment.BottomEnd).size(34.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), Alignment.Center) {
                            Icon(Icons.Rounded.Lock, "Locked", Modifier.size(18.dp))
                        }
                    }
                    Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun Avatar(p: SyncProfile, size: Dp, ring: Boolean = false) = ProfilePicture(p.name, p.color, p.avatar, size, PersonShape, ring = ring)

/** Lets the side bar and Settings open "Who's watching?". */
object ProfileSwitcher { var open by mutableStateOf(false) }

/** Changes a profile's name, character and colour, or adds one when its id is empty. [save] throws when the server can't be reached. */
@Composable
internal fun ProfileEditor(profile: SyncProfile, onDismiss: () -> Unit, save: suspend (String, Long, String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(profile.name) }
    var color by remember { mutableStateOf(profile.color) }
    var avatar by remember { mutableStateOf(profile.avatar) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit() {
        if (busy || name.isBlank()) return
        busy = true; error = null
        scope.launch { attempt { save(name.trim(), color, avatar) }.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Couldn't save"; busy = false } }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (profile.id.isEmpty()) "Add profile" else "Edit profile") },
        text = {
            Column(Modifier.width(400.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    ProfilePicture(name, color, avatar, 88.dp, PersonShape)
                    OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f).onEnter(::submit), label = { Text("Name") }, singleLine = true)
                }
                ProfileLookPicker(name, color, avatar, PersonShape, onAvatar = { avatar = it }, onColor = { color = it })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(onClick = ::submit, enabled = !busy && name.isNotBlank()) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Who it is, four dots and the keys. Click them, or type on the keyboard; Esc goes back. */
@Composable
internal fun PinPage(profile: SyncProfile, isCurrent: Boolean, check: suspend (String) -> PinResult, onCancel: () -> Unit, onUnlocked: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun press(digit: Char) {
        if (busy || pin.length >= PIN_LENGTH) return
        pin += digit; message = ""
        if (pin.length < PIN_LENGTH) return
        busy = true
        scope.launch {
            when (check(pin)) {
                PinResult.OK -> { onUnlocked(); return@launch }
                PinResult.OFFLINE -> { if (isCurrent) { onUnlocked(); return@launch }; message = "Can't check the PIN without a connection" }
                PinResult.TOO_MANY -> message = "Too many tries. Wait a minute."
                PinResult.WRONG -> { message = "Wrong PIN"; wrong = true; for (x in listOf(22f, -18f, 13f, -8f, 0f)) shake.animateTo(x, spring(stiffness = 2500f)) }
            }
            pin = ""; wrong = false; busy = false
        }
    }
    fun delete() { if (!busy) pin = pin.dropLast(1) }

    Column(
        Modifier.focusRequester(focus).onPreviewKeyEvent { ev ->
            val digit = ev.utf16CodePoint.toChar().takeIf { it in '0'..'9' }
            val ours = digit != null || ev.key == Key.Backspace || ev.key == Key.Escape
            if (ours && ev.type == KeyEventType.KeyDown) when {
                digit != null -> press(digit)
                ev.key == Key.Backspace -> delete()
                else -> onCancel()
            }
            ours
        }.focusable(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(profile, 80.dp)
        Spacer(Modifier.height(16.dp))
        Text(profile.name, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
        Spacer(Modifier.height(28.dp))
        val on = MaterialTheme.colorScheme.onSurface
        Row(
            Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }.semantics { contentDescription = "${pin.length} of $PIN_LENGTH digits entered" },
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            repeat(PIN_LENGTH) { i ->
                val color by animateColorAsState(if (i >= pin.length) on.copy(alpha = 0.2f) else if (wrong) MaterialTheme.colorScheme.error else on)
                Box(Modifier.size(12.dp).background(color, CircleShape))
            }
        }
        // Its line is always there, so nothing jumps.
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in listOf("123", "456", "789", " 0<")) Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                for (k in row) when (k) {
                    ' ' -> Spacer(Modifier.size(KEY))
                    '<' -> {
                        val shown by animateFloatAsState(if (pin.isNotEmpty()) 1f else 0.3f)
                        PinKey(Modifier.graphicsLayer { alpha = shown }, plain = true, onClick = ::delete) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete") }
                    }
                    else -> PinKey(onClick = { press(k) }) { Text("$k", style = MaterialTheme.typography.headlineMedium) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        TextButton(onClick = onCancel) { Text("Choose another profile", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private val KEY = 68.dp

@Composable
private fun PinKey(modifier: Modifier = Modifier, plain: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val flash = remember { Animatable(0f) }
    val on = MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.hoverGrow(interaction).size(KEY).clip(CircleShape)
            .drawBehind { drawRect(on.copy(alpha = (if (plain) 0f else 0.07f) + 0.22f * flash.value)) }
            // The page keeps the keyboard, so typing works after a click.
            .focusProperties { canFocus = false }
            .clickable(interaction, null, role = Role.Button) {
                scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(450)) }
                onClick()
            },
        Alignment.Center,
    ) { content() }
}

/** Near-black with [artwork] blurred into a haze; without any, the haze has the profile's colour. */
@Composable
internal fun ProfileBackground(color: Color, artwork: Painter?) {
    val now by animateColorAsState(color, tween(500))
    val art by animateFloatAsState(if (artwork != null) 1f else 0f, tween(900))
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            fun haze(at: Offset, strength: Float) = drawRect(
                Brush.radialGradient(0f to now.copy(alpha = strength), 0.5f to now.copy(alpha = strength * 0.4f), 1f to now.copy(alpha = 0f), center = at, radius = size.maxDimension * 0.6f),
                alpha = 1f - art,
            )
            haze(Offset(size.width * 0.15f, size.height * 0.05f), 0.3f)
            haze(Offset(size.width, size.height * 0.75f), 0.16f)
        }
        if (artwork != null) Image(
            artwork, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = art * 0.62f; scaleX = 1.2f; scaleY = 1.2f }.blur(72.dp, BlurredEdgeTreatment.Rectangle),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.45f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.85f))))
    }
}

/** The artwork Home last opened on. Small, since it's only ever seen blurred. */
@Composable
private fun rememberHomeArtwork(): Painter? {
    val settings = LocalContainer.current.settings
    val context = LocalPlatformContext.current
    val url by produceState<String?>(null) { value = settings.homeArtwork.first().ifBlank { null } }
    if (url == null) return null
    val painter = rememberAsyncImagePainter(remember(url) { ImageRequest.Builder(context).data(url).size(320).build() })
    val state by painter.state.collectAsState()
    return painter.takeIf { state is AsyncImagePainter.State.Success }
}
