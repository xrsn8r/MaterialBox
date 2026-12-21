package app.materialbox.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.StreamHabit
import app.materialbox.data.live.LiveDevice
import app.materialbox.data.live.LiveStatus
import app.materialbox.data.live.RemoteCommand
import app.materialbox.data.live.RoomMessage
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Other online devices that can play (everything but this one). */
@Composable
internal fun rememberOtherDevices(tvOnly: Boolean = false): List<LiveDevice> {
    val devices by LocalAppContainer.current.live.devices.collectAsStateWithLifecycle()
    return devices.filter { !it.self && (!tvOnly || it.isTv) }
}

internal fun deviceIcon(d: LiveDevice) = when (d.kind) {
    "tv" -> Icons.Rounded.Tv
    "desktop" -> Icons.Rounded.Computer
    else -> Icons.Rounded.PhoneAndroid
}

/** Asks [device] to play [item] from [positionMs], picking a stream like [hint] with its own addons. */
internal fun playOn(device: LiveDevice, item: MediaItem, videoId: String, positionMs: Long, hint: StreamHabit?, live: app.materialbox.data.live.LiveClient): Boolean =
    live.send(device.id, RemoteCommand("open", positionMs = positionMs, item = item, videoId = videoId, hint = hint))

@Composable
internal fun DevicePickerDialog(title: String, devices: List<LiveDevice>, onPick: (LiveDevice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                devices.forEach { d ->
                    ListItem(
                        headlineContent = { Text(d.name) },
                        supportingContent = d.now?.let { { Text("Playing ${it.item.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                        leadingContent = { Icon(deviceIcon(d), null) },
                        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { onPick(d) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** On Home: "Playing on onn TV", opening the remote. */
@Composable
internal fun PlayingElsewhereCard(onOpenRemote: (LiveDevice) -> Unit, modifier: Modifier = Modifier) {
    val playing = rememberOtherDevices().filter { it.now != null }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        playing.forEach { d ->
            val now = d.now!!
            Surface(
                onClick = { onOpenRemote(d) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(deviceIcon(d), null)
                    Column(Modifier.weight(1f)) {
                        Text("Playing on ${d.name}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
                        Text("${now.item.title} · ${now.episodeLabel}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("Remote", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Phone as the remote for another device's player. */
@OptIn(ExperimentalMaterial3Api::class)
private val REACTIONS = listOf("😂", "😮", "❤️", "👏", "😢", "🔥")

/** Start or join a Watch Together room, see who's in it, react and chat. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WatchTogetherSheet(onDismiss: () -> Unit) {
    val live = LocalAppContainer.current.live
    val room by live.room.collectAsStateWithLifecycle()
    val status by live.status.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { live.errors.collect { error = it } }
    // Keep the connection while a room is open, even with the screen off.
    LaunchedEffect(room != null) { if (room != null) live.retain("room") else live.release("room") }
    // Just joined without anything playing: ask the room what it's watching.
    LaunchedEffect(room?.code) {
        if (room != null && app.materialbox.player.PlaybackLauncher.activePlayers == 0) {
            live.sendRoom(RoomMessage("hello", sentAt = System.currentTimeMillis()))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Groups, null, tint = MaterialTheme.colorScheme.primary)
                Text("Watch Together", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            when {
                status == LiveStatus.UNSUPPORTED -> Text(
                    "Your sync server needs updating for this. On the VPS run: git pull, then docker compose up -d --build.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                status != LiveStatus.ONLINE -> Text(
                    "Connecting to your sync server… Watch Together needs this device signed in under Settings → Accounts.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                room == null -> {
                    Text(
                        "Play, pause and seeking stay in step on every device in the room. Each device plays through its own addons; only the controls are shared. Anyone signed in to your server can join with the code.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { error = null; live.createRoom() }, modifier = Modifier.fillMaxWidth()) { Text("Start a room") }
                    var code by remember { mutableStateOf("") }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { v -> code = v.uppercase().filter { it.isLetterOrDigit() }.take(6) },
                            label = { Text("Room code") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { if (code.length == 6) { error = null; live.joinRoom(code) } }),
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(onClick = { error = null; live.joinRoom(code) }, enabled = code.length == 6) { Text("Join") }
                    }
                }
                else -> {
                    val r = room!!
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Room code", style = MaterialTheme.typography.labelLarge)
                            Text(r.code.chunked(3).joinToString(" "), fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
                            Text("Join from another device: Watch Together → Room code", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("In the room", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    r.members.forEach { m -> Text("• ${m.name}", style = MaterialTheme.typography.bodyMedium) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        REACTIONS.forEach { e ->
                            Surface(onClick = { live.sendRoom(RoomMessage("react", text = e, sentAt = System.currentTimeMillis())) }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                Text(e, fontSize = 24.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                    }
                    ChatBox()
                    OutlinedButton(onClick = { live.leaveRoom() }, modifier = Modifier.fillMaxWidth()) { Text("Leave room") }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ChatBox() {
    val live = LocalAppContainer.current.live
    val lines = remember { mutableStateListOf<Pair<String, String>>() }
    LaunchedEffect(Unit) {
        live.roomMessages.collect { (_, name, m) -> if (m.op == "chat" && m.text != null) { lines += name to m.text!!; if (lines.size > 30) lines.removeAt(0) } }
    }
    lines.takeLast(6).forEach { (name, text) ->
        Text(buildString { append(name); append(": "); append(text) }, style = MaterialTheme.typography.bodyMedium)
    }
    var text by remember { mutableStateOf("") }
    fun send() {
        val t = text.trim().take(200)
        if (t.isEmpty()) return
        if (live.sendRoom(RoomMessage("chat", text = t, sentAt = System.currentTimeMillis()))) { lines += "You" to t; text = "" }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, placeholder = { Text("Say something") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = ::send, colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary)) {
            Icon(Icons.AutoMirrored.Rounded.Send, "Send")
        }
    }
}

/** Home: what other devices are playing (opens the remote) and the Watch Together room, if any. */
@Composable
internal fun LiveHomeSection(modifier: Modifier = Modifier) {
    val container = LocalAppContainer.current
    val live = container.live
    val room by live.room.collectAsStateWithLifecycle()
    val playing = rememberOtherDevices().filter { it.now != null }
    var together by remember { mutableStateOf(false) }
    if (playing.isEmpty() && room == null) return
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayingElsewhereCard(onOpenRemote = { app.materialbox.player.RemoteSession.open(it.id, expand = true) })
        room?.let { r ->
            Surface(
                onClick = { together = true },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Groups, null)
                    Column(Modifier.weight(1f)) {
                        Text("Watch Together · ${r.code.chunked(3).joinToString(" ")}", style = MaterialTheme.typography.titleSmall)
                        Text(r.members.joinToString { it.name }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (together) WatchTogetherSheet { together = false }
}
