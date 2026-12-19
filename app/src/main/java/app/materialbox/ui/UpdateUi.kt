package app.materialbox.ui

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

/** Shows the update prompt and download progress wherever the user is in the app. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateDialog(state: UpdateState, controller: UpdateController) {
    when (state) {
        is UpdateState.Available -> if (!state.dismissed) {
            AlertDialog(
                onDismissRequest = controller::dismiss,
                title = { Text("Update available") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            "MaterialBox ${state.info.version} (you have ${BuildConfig.VERSION_NAME}) · " +
                                "%.1f MB".format(state.info.sizeBytes / 1_048_576f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.info.notes.isNotBlank()) {
                            Text(state.info.notes, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { controller.install(state.info) }) { Text("Update") } },
                dismissButton = { TextButton(onClick = controller::dismiss) { Text("Later") } },
            )
        }
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading ${state.info.version}") },
            text = { LinearWavyProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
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
