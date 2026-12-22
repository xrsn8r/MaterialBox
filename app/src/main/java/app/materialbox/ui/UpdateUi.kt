package app.materialbox.ui

import app.materialbox.update.Releases
import androidx.compose.ui.Alignment
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.materialbox.BuildConfig
import app.materialbox.update.UpdateController
import app.materialbox.update.UpdateState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import app.materialbox.update.UpdateInfo

/** Install-permission prompt; the update itself is announced by [UpdateBanner]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateDialog(state: UpdateState, controller: UpdateController) {
    when (state) {
        is UpdateState.NeedsPermission -> AlertDialog(
            onDismissRequest = controller::dismiss,
            title = { Text("Allow updates") },
            text = { Text("Allow MaterialBox to install apps, then come back here and the update will continue.") },
            confirmButton = { TextButton(onClick = { controller.install(state.info) }) { Text("Open settings") } },
            dismissButton = { TextButton(onClick = controller::dismiss) { Text("Cancel") } },
        )
        else -> Unit
    }
}

fun UpdateState.statusText(): String = when (this) {
    UpdateState.Idle -> "Installed: ${BuildConfig.VERSION_NAME}"
    UpdateState.Checking -> "Checking…"
    UpdateState.UpToDate -> "You're up to date (${BuildConfig.VERSION_NAME})"
    is UpdateState.Available -> "Version ${info.version} is available"
    is UpdateState.Downloading -> "Downloading ${info.version}… ${(progress * 100).toInt()}%"
    is UpdateState.NeedsPermission -> "Waiting for install permission"
    is UpdateState.Installing -> "Installing ${info.version}…"
    is UpdateState.Failed -> message
}

/** Release notes as written in a release: "### Heading", "- bullet" and plain lines. */
@Composable
fun ReleaseNotes(text: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Wrapped lines (indented, not a new bullet) continue the line above.
        val joined = mutableListOf<String>()
        for (l in text.lines()) {
            val t = l.trimStart()
            val continues = l.startsWith(" ") && t.isNotEmpty() && !t.startsWith("- ") && !t.startsWith("* ")
            if (continues && joined.isNotEmpty() && joined.last().isNotBlank()) joined[joined.size - 1] = joined.last() + " " + t
            else joined += l
        }
        for (raw in joined) {
            val line = raw.trimEnd()
            when {
                line.isBlank() -> Spacer(Modifier.heightIn(min = 4.dp))
                line.startsWith("#") -> Text(
                    line.trimStart('#').trim().replace("**", ""),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp),
                )
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> Row(
                    Modifier.padding(start = if (raw.startsWith("  ")) 16.dp else 0.dp),
                ) {
                    Text("•", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                    Text(line.trimStart().drop(2).replace("**", "").replace("`", ""), style = MaterialTheme.typography.bodyMedium)
                }
                else -> Text(line.replace("**", "").replace("`", ""), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Shown once after an update, and from Settings → About & updates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(controller: UpdateController) {
    val whatsNew by controller.whatsNew.collectAsState()
    val info = whatsNew ?: return
    ModalBottomSheet(onDismissRequest = { controller.whatsNew.value = null }) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Text("What's new", style = MaterialTheme.typography.headlineSmall)
            Text(
                "MaterialBox ${info.version}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            ReleaseNotes(info.notes)
        }
    }
}

/**
 * Slides down from the top of the screen when an update is found: Update, the release notes, or
 * dismiss. While it downloads, the same banner shows progress.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateBanner(controller: UpdateController, visible: Boolean, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsState()
    var notesOpen by remember { mutableStateOf(false) }
    val info = when (val s = state) {
        is UpdateState.Available -> s.info.takeIf { !s.dismissed }
        is UpdateState.Downloading -> s.info
        else -> null
    }
    var shown by remember { mutableStateOf(info) }
    if (info != null) shown = info
    AnimatedVisibility(
        visible = visible && info != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier,
    ) {
        val current = shown ?: return@AnimatedVisibility
        val progress = (state as? UpdateState.Downloading)?.progress
        UpdateBannerCard(
            info = current,
            progress = progress,
            onDismiss = controller::dismiss,
            onNotes = { notesOpen = true },
            onUpdate = { controller.install(current) },
        )
    }
    if (notesOpen && info != null) {
        AlertDialog(
            onDismissRequest = { notesOpen = false },
            title = { Text("MaterialBox ${info.version}") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    ReleaseNotes(Releases.cleanNotes(info.notes), Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { notesOpen = false; controller.install(info) }) { Text("Update") } },
            dismissButton = { TextButton(onClick = { notesOpen = false }) { Text("Later") } },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateBannerCard(
    info: UpdateInfo,
    progress: Float?,
    onDismiss: () -> Unit,
    onNotes: () -> Unit,
    onUpdate: () -> Unit,
) {
    val current = info
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
        modifier = Modifier
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .widthIn(max = 560.dp)
            .fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        if (progress != null) "Downloading ${current.version}…" else "Update available",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (progress != null) "${(progress * 100).toInt()}%"
                        else "MaterialBox ${current.version} · %.0f MB".format(current.sizeBytes / 1_048_576f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (progress == null) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Dismiss update") }
                }
            }
            if (progress != null) {
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp, end = 12.dp),
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (current.notes.isNotBlank()) TextButton(onClick = onNotes) { Text("What's new") }
                    Button(onClick = onUpdate, modifier = Modifier.padding(start = 4.dp, end = 4.dp)) { Text("Update") }
                }
            }
        }
    }
}
