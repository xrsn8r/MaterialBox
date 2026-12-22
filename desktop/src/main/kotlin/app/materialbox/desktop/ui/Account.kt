package app.materialbox.desktop.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.data.sync.SignInCode
import app.materialbox.data.sync.SyncManager
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/** First launch: sign in to the server (with a code, or the password), or skip and add addons by hand. */
@Composable
fun Welcome(onSkip: () -> Unit) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Welcome to MaterialBox", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Sign in to your MaterialBox server to bring your profiles, addons, watchlist and progress to this computer.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            SignInForm()
            TextButton(onClick = onSkip) { Text("Not now") }
        }
    }
}

@Composable
fun SignInForm() {
    val sync = LocalContainer.current.sync
    val state by sync.state.collectAsState()
    var server by remember { mutableStateOf(state.server?.removePrefix("https://").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var usePassword by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<SignInCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        while (true) {
            delay(c.intervalMs)
            val r = runCatching { sync.pollCodeSignIn(c) }
            r.onFailure { if (it.message == SyncManager.CODE_EXPIRED) { error = it.message; code = null; return@LaunchedEffect } }
            if (r.getOrNull() != null) { code = null; return@LaunchedEffect }
        }
    }

    code?.let { c ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("On your phone, open Settings → Accounts → Sign in a device and enter:")
            Text(c.code, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, color = MaterialTheme.colorScheme.primary)
            Text("Or enter it on your server's web page. Waiting for approval…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { code = null }) { Text("Cancel") }
        }
        return
    }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch { runCatching { block() }.onFailure { error = it.message ?: "Couldn't sign in" }; busy = false }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(server, { server = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Server") }, placeholder = { Text("sync.example.com") }, singleLine = true)
        if (usePassword) {
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth().onEnter { run { sync.signIn(server, password); password = "" } },
                label = { Text("Account password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (usePassword) {
                Button(onClick = { run { sync.signIn(server, password); password = "" } }, enabled = !busy && server.isNotBlank() && password.isNotEmpty()) { Text(if (busy) "Signing in…" else "Sign in") }
                OutlinedButton(onClick = { usePassword = false; error = null }) { Text("Use a code instead") }
            } else {
                Button(onClick = { run { code = sync.startCodeSignIn(server) } }, enabled = !busy && server.isNotBlank()) { Text(if (busy) "Getting a code…" else "Sign in with a code") }
                OutlinedButton(onClick = { usePassword = true; error = null }) { Text("Use password") }
            }
        }
    }
}

/** "Who's watching?" when the account has more than one profile. Locked profiles ask for their PIN. */
@Composable
fun ProfilePicker(profiles: List<SyncProfile>, current: String?, onDone: () -> Unit) {
    val sync = LocalContainer.current.sync
    val scope = rememberCoroutineScope()
    var locked by remember { mutableStateOf<SyncProfile?>(null) }
    fun choose(p: SyncProfile) = scope.launch { sync.switchTo(p); onDone() }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        GradientGrainBackground(profiles.map { Color(it.color) })
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(36.dp)) {
            Text("Who's watching?", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            val l = locked
            if (l != null) PinPad(l, onCancel = { locked = null }) { choose(l) }
            else Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                profiles.forEach { p ->
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        Modifier.width(130.dp).hoverGrow(interaction).clickable(interaction, null) {
                            if (p.locked && p.id != current) locked = p else choose(p)
                        },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(112.dp).clip(CircleShape).background(Color(p.color))
                                .then(if (p.id == current) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier),
                            Alignment.Center,
                        ) {
                            Text(p.name.take(1).uppercase(), fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Color.Black.copy(alpha = 0.75f))
                            if (p.locked) Icon(Icons.Rounded.Lock, "Locked", Modifier.align(Alignment.BottomEnd).padding(10.dp).size(20.dp), tint = Color.Black.copy(alpha = 0.7f))
                        }
                        Text(p.name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinPad(profile: SyncProfile, onCancel: () -> Unit, onUnlocked: () -> Unit) {
    val sync = LocalContainer.current.sync
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Enter ${profile.name}'s PIN", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            pin, { v -> pin = v.filter(Char::isDigit).take(4); error = null
                if (pin.length == 4) scope.launch {
                    when (sync.checkPin(profile.id, pin)) {
                        SyncManager.PinResult.OK -> onUnlocked()
                        SyncManager.PinResult.WRONG -> { error = "Wrong PIN"; pin = "" }
                        SyncManager.PinResult.TOO_MANY -> { error = "Too many tries. Wait a minute."; pin = "" }
                        SyncManager.PinResult.OFFLINE -> { error = "Can't reach the server to check the PIN"; pin = "" }
                    }
                }
            },
            Modifier.width(200.dp), singleLine = true, visualTransformation = PasswordVisualTransformation(),
            textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center, letterSpacing = 12.sp),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton(onClick = onCancel) { Text("Back") }
    }
}


/** A slowly drifting mesh of soft colour blobs (from the profiles' colours) with film grain on top, like the phone. */
@Composable
private fun GradientGrainBackground(colors: List<Color>) {
    val bg = MaterialTheme.colorScheme.background
    val dark = bg.luminance() < 0.5f
    val palette = (colors.distinct() + MaterialTheme.colorScheme.primary + MaterialTheme.colorScheme.tertiary).take(4)
    val t by rememberInfiniteTransition(label = "mesh").animateFloat(
        0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(
            tween(24_000, easing = LinearEasing),
            RepeatMode.Restart,
        ),
        label = "t",
    )
    val grain = remember { grainBrush() }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(bg)
        val w = size.width; val h = size.height
        val r = maxOf(w, h) * 0.42f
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
        drawRect(Brush.radialGradient(listOf(Color.Transparent, bg.copy(alpha = if (dark) 0.9f else 0.5f)), Offset(w / 2, h / 2), maxOf(w, h) * 0.7f))
        drawRect(grain, alpha = if (dark) 0.12f else 0.08f, blendMode = BlendMode.Overlay)
    }
}

/** A small tile of random grey noise, repeated across the screen. */
private fun grainBrush(): ShaderBrush {
    val n = 160
    val rnd = Random(7)
    val bytes = ByteArray(n * n * 4)
    for (i in 0 until n * n) {
        val v = rnd.nextInt(256).toByte()
        bytes[i * 4] = v; bytes[i * 4 + 1] = v; bytes[i * 4 + 2] = v; bytes[i * 4 + 3] = 0xFF.toByte()
    }
    val image = org.jetbrains.skia.Image.makeRaster(org.jetbrains.skia.ImageInfo.makeN32Premul(n, n), bytes, n * 4)
    return ShaderBrush(
        ImageShader(image.toComposeImageBitmap(), TileMode.Repeated, TileMode.Repeated),
    )
}
