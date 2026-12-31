package app.materialbox.ui.screens

import app.materialbox.common.ProfilePicture
import app.materialbox.common.ProfileLookPicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.mutableLongStateOf
import app.materialbox.ui.GlassSheet
import app.materialbox.common.attempt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch

/** A profile's name, character and colour. [save] throws when the server can't be reached. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileEditorSheet(profile: SyncProfile, onDismiss: () -> Unit, save: suspend (String, Long, String?) -> Unit) {
    val scope = rememberCoroutineScope()
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            ProfileEditor(profile, busy, error) { name, color, avatar ->
                busy = true; error = null
                scope.launch {
                    attempt { save(name, color, avatar) }.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Couldn't save"; busy = false }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileEditor(profile: SyncProfile, busy: Boolean, error: String?, onSave: (String, Long, String?) -> Unit) {
    var name by remember { mutableStateOf(profile.name) }
    var color by remember { mutableLongStateOf(profile.color) }
    var avatar by remember { mutableStateOf(profile.avatar) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ProfilePicture(name, color, avatar, 104.dp)
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        ProfileLookPicker(name, color, avatar, onAvatar = { avatar = it }, onColor = { color = it })
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(onClick = { onSave(name.trim(), color, avatar) }, Modifier.fillMaxWidth(), enabled = !busy && name.isNotBlank()) {
            Text(if (busy) "Saving…" else if (profile.id.isEmpty()) "Add profile" else "Save")
        }
    }
}
