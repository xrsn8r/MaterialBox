package app.materialbox.player

import app.materialbox.common.AppSlider
import app.materialbox.common.liquid
import app.materialbox.common.LiquidSource
import app.materialbox.ui.glassTint
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.border
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.AppContainer
import app.materialbox.data.live.LiveDevice
import app.materialbox.data.live.NowPlaying
import app.materialbox.data.live.RemoteCommand
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.deviceIcon
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.os.Build
import androidx.compose.ui.graphics.vector.ImageVector
import app.materialbox.ui.ArtworkTheme
import app.materialbox.ui.rememberArtworkSeed
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/**
 * The phone controlling another device's player (Play on TV). Shown as a full portrait page with
 * the controls under a "Playing on …" placeholder, or as a bar above the navigation.
 */
object RemoteSession {
    var deviceId by mutableStateOf<String?>(null)
        private set
    var expanded by mutableStateOf(false)

    fun open(id: String, expand: Boolean) {
        deviceId = id
        expanded = expand
    }

    fun close() {
        deviceId = null
        expanded = false
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Plays what [device] is playing on this phone, from the same spot, and stops it there. */
internal suspend fun continueOnPhone(container: AppContainer, device: LiveDevice) {
    val now = device.now ?: return
    val err = LiveOpener.open(container, now.item, now.videoId, now.positionAt(System.currentTimeMillis()), null, fromRoom = false)
    if (err == null) {
        container.live.send(device.id, RemoteCommand("stop"))
        RemoteSession.close()
    } else container.liveNotices.tryEmit(err)
}

/** Moves what [from] is playing to [to] (another TV or computer). */
internal fun moveTo(container: AppContainer, from: LiveDevice, to: LiveDevice) {
    val now = from.now ?: return
    val ok = container.live.send(to.id, RemoteCommand("open", positionMs = now.positionAt(System.currentTimeMillis()), item = now.item, videoId = now.videoId))
    if (ok) {
        container.live.send(from.id, RemoteCommand("stop"))
        RemoteSession.open(to.id, expand = RemoteSession.expanded)
    }
}

/** "Play on": this phone plus every other online device. */
@Composable
internal fun SwitchDeviceDialog(
    current: String?,
    devices: List<LiveDevice>,
    onPhone: (() -> Unit)?,
    onPick: (LiveDevice) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Play on") },
        text = {
            Column {
                if (onPhone != null) ListItem(
                    headlineContent = { Text("This phone") },
                    leadingContent = { Icon(Icons.Rounded.PhoneAndroid, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    supportingContent = if (current == null) ({ Text("Playing here") }) else null,
                    modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { onPhone() },
                )
                devices.forEach { d ->
                    ListItem(
                        headlineContent = { Text(d.name) },
                        supportingContent = when {
                            d.id == current -> ({ Text("Playing here now") })
                            d.now != null -> ({ Text("Playing ${d.now!!.item.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) })
                            else -> null
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(deviceIcon(d), null, tint = if (d.id == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(enabled = d.id != current) { onPick(d) },
                    )
                }
                if (devices.isEmpty()) Text(
                    "No other devices are online. Open MaterialBox on your TV, signed in to the same server.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * The remote overlay. Opens by itself (as the bar) when a TV starts playing while the app is open,
 * and fully when something is sent to the TV from this phone.
 */
@Composable
fun BoxScope.RemotePlayerOverlay(miniBottom: Dp, miniSide: Dp = 12.dp, hazeState: HazeState? = null, appGlass: LiquidSource? = null) {
    val container = LocalAppContainer.current
    val live = container.live
    val devices by live.devices.collectAsStateWithLifecycle()

    // A TV started something while MaterialBox is open on the phone: show the remote bar.
    val playingKeys = devices.filter { !it.self && it.isTv && it.now != null }.associate { it.id to it.now!!.videoId }
    var seen by remember { mutableStateOf(playingKeys) }
    LaunchedEffect(playingKeys) {
        val started = playingKeys.entries.firstOrNull { (id, video) -> seen[id] != video }
        seen = playingKeys
        if (started != null && RemoteSession.deviceId == null && !PlayerSession.active) RemoteSession.open(started.key, expand = false)
    }

    val id = RemoteSession.deviceId ?: return
    if (PlayerSession.active) return
    val device = devices.firstOrNull { it.id == id }
    // The bar goes away when the TV stops; the full page stays and says so.
    LaunchedEffect(device?.now == null, RemoteSession.expanded) {
        if (device?.now == null && !RemoteSession.expanded) { delay(4_000); RemoteSession.close() }
    }
    val bottomAnimated by animateDpAsState(miniBottom, spring(stiffness = Spring.StiffnessMediumLow), label = "remoteBottom")
    val sideAnimated by animateDpAsState(miniSide, spring(stiffness = Spring.StiffnessMediumLow), label = "remoteSide")
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); tick = System.currentTimeMillis() } }

    // The show's own colours (like its details page), not whatever the Home hero shows.
    val seed = rememberArtworkSeed(device?.now?.item?.let { it.background ?: it.poster })
    ArtworkTheme(seed) {
        AnimatedContent(
        RemoteSession.expanded,
        transitionSpec = { (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { it / 3 } + fadeOut()) },
        label = "remote",
        modifier = if (RemoteSession.expanded) Modifier.fillMaxSize() else Modifier.align(Alignment.BottomCenter),
    ) { full ->
        if (full) RemotePage(device, tick) else RemoteBar(device, tick, miniSide > 40.dp, hazeState, appGlass, Modifier.padding(bottom = bottomAnimated, start = sideAnimated, end = sideAnimated))
    }
    }
}

@Composable
private fun RemoteBar(device: LiveDevice?, tick: Long, compact: Boolean, hazeState: HazeState?, appGlass: LiquidSource?, modifier: Modifier) {
    val live = LocalAppContainer.current.live
    val now = device?.now
    // Frosted glass like the nav bar and the phone's own mini-player (Android 16+; solid elsewhere).
    val shape = if (appGlass != null) CircleShape else RoundedCornerShape(20.dp)
    val glass = appGlass != null || hazeState != null && Build.VERSION.SDK_INT >= 36
    Surface(
        onClick = { RemoteSession.expanded = true },
        shape = shape,
        color = if (glass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = if (glass) 0.dp else 6.dp,
        shadowElevation = if (glass) 0.dp else 8.dp,
        modifier = modifier.fillMaxWidth().height(64.dp).then(
            if (appGlass != null) Modifier.liquid(appGlass, shape = shape).clip(shape)
            else if (glass) Modifier.clip(shape)
                .hazeBlur(HazeInput.Sources(hazeState!!), HazeMaterials.thin(glassTint()))
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f), shape)
            else Modifier
        ),
    ) {
        Box {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!compact) AsyncImage(
                    now?.item?.background ?: now?.item?.poster, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.height(48.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Column(Modifier.weight(1f)) {
                    Text(now?.item?.title ?: "Nothing playing", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.CastConnected, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("On ${device?.name ?: "TV"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                    }
                }
                if (now != null) IconButton(onClick = { live.send(device.id, RemoteCommand("toggle")) }) {
                    Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play")
                }
                if (!compact) IconButton(onClick = { RemoteSession.close() }) { Icon(Icons.Rounded.Close, "Hide remote") }
            }
            if (now != null && now.durationMs > 0) LinearProgressIndicator(
                progress = { (now.positionAt(tick).toFloat() / now.durationMs).coerceIn(0f, 1f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp).height(2.dp),
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun RemotePage(device: LiveDevice?, tick: Long) {
    val container = LocalAppContainer.current
    val live = container.live
    val devices by live.devices.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val now = device?.now
    var switching by remember { mutableStateOf(false) }
    fun send(cmd: RemoteCommand) { device?.let { live.send(it.id, cmd) } }
    BackHandler { RemoteSession.expanded = false }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF0B0B0D), contentColor = Color.White) {
        Column(Modifier.fillMaxSize()) {
            // The "video": artwork and where it's playing.
            Box(Modifier.statusBarsPadding().fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                AsyncImage(
                    now?.item?.background ?: now?.item?.poster, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(6.dp).alpha(0.45f),
                )
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent, Color.Black.copy(alpha = 0.6f)))))
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(device?.let { deviceIcon(it) } ?: Icons.Rounded.CastConnected, null, Modifier.size(40.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            device == null -> "Device offline"
                            now?.loading == true -> "Starting on ${device.name}…"
                            else -> "Playing on ${device.name}"
                        },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { RemoteSession.expanded = false }) { Icon(Icons.Rounded.KeyboardArrowDown, "Minimise", tint = Color.White) }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { switching = true }) { Icon(Icons.Rounded.CastConnected, "Switch device", tint = MaterialTheme.colorScheme.primary) }
                }
                if (now != null && now.durationMs > 0) {
                    Text(
                        "${clock(now.positionAt(tick))} / ${clock(now.durationMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    LinearProgressIndicator(
                        progress = { (now.positionAt(tick).toFloat() / now.durationMs).coerceIn(0f, 1f) },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                        drawStopIndicator = {}, gapSize = 0.dp,
                    )
                }
            }

            // Header, like the phone's own pages.
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Remote", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { RemoteSession.close() }) { Icon(Icons.Rounded.Close, "Close remote", tint = Color.White) }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 20.dp, vertical = 16.dp)) {
                if (now == null) {
                    Text(
                        if (device == null) "It may be switched off, or MaterialBox isn't open on it." else "Nothing is playing on ${device.name} right now.",
                        style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.7f),
                    )
                    return@Column
                }
                Text(now.item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(now.episodeLabel, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.6f))
                Spacer(Modifier.weight(1f))
                RemoteControls(now, tick, ::send)
            }

            // Bottom actions.
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                BottomAction(Icons.Rounded.PhoneAndroid, "Watch here", enabled = now != null) { device?.let { d -> scope.launch { continueOnPhone(container, d) } } }
                BottomAction(Icons.Rounded.FastForward, now?.skipLabel ?: "Skip", enabled = now?.skipLabel != null) { send(RemoteCommand("skip")) }
                BottomAction(Icons.Rounded.Stop, "Stop", enabled = now != null) { send(RemoteCommand("stop")) }
            }
        }
    }

    if (switching) SwitchDeviceDialog(
        current = device?.id,
        devices = devices.filter { !it.self },
        onPhone = { switching = false; device?.let { d -> scope.launch { continueOnPhone(container, d) } } },
        onPick = { to -> switching = false; device?.let { moveTo(container, it, to) } },
        onDismiss = { switching = false },
    )
}

@Composable
private fun RemoteControls(now: NowPlaying, tick: Long, send: (RemoteCommand) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val pos = now.positionAt(tick)
    val shown = dragging?.let { (it * now.durationMs).toLong() } ?: pos
    Text("${clock(shown)} / ${clock(now.durationMs)}", style = MaterialTheme.typography.titleMedium)
    AppSlider(
        value = dragging ?: (pos.toFloat() / now.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f),
        onValueChange = { dragging = it },
        onValueChangeFinished = { dragging?.let { send(RemoteCommand("seekTo", positionMs = (it * now.durationMs).toLong())) }; dragging = null },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { send(RemoteCommand("prev")) }, enabled = now.hasPrevious, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, "Previous episode", Modifier.size(36.dp), tint = if (now.hasPrevious) Color.White else Color.White.copy(alpha = 0.3f))
        }
        IconButton(onClick = { send(RemoteCommand("seekBy", deltaMs = -10_000)) }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.Replay10, "Back 10 seconds", Modifier.size(36.dp), tint = Color.White)
        }
        Surface(onClick = { send(RemoteCommand("toggle")) }, shape = CircleShape, color = Color.White.copy(alpha = 0.14f), modifier = Modifier.size(84.dp)) {
            Box(contentAlignment = Alignment.Center) {
                if (now.loading) CircularProgressIndicator(Modifier.size(44.dp), color = Color.White, strokeWidth = 3.dp)
                else Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play", Modifier.size(44.dp), tint = Color.White)
            }
        }
        IconButton(onClick = { send(RemoteCommand("seekBy", deltaMs = 10_000)) }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.Forward10, "Forward 10 seconds", Modifier.size(36.dp), tint = Color.White)
        }
        IconButton(onClick = { send(RemoteCommand("next")) }, enabled = now.hasNext, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, "Next episode", Modifier.size(36.dp), tint = if (now.hasNext) Color.White else Color.White.copy(alpha = 0.3f))
        }
    }
}

@Composable
private fun BottomAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(CircleShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp).alpha(if (enabled) 1f else 0.35f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
