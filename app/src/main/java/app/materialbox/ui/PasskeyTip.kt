package app.materialbox.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.player.PlayerSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val PASSKEY_WHY = "Sign in with your fingerprint, face or device PIN. The password will be removed in a future update."

/** On Home, once a week until the account has a passkey: asks to set one up. */
@Composable
internal fun PasskeyTip() {
    val container = LocalAppContainer.current
    val sync = container.sync
    val context = LocalContext.current
    val ask by sync.askForPasskey.collectAsStateWithLifecycle(initialValue = false)
    val news by container.updates.whatsNew.collectAsStateWithLifecycle()
    // One thing at a time: after the profile picker, What's new and the battery guide.
    val battery = !Battery.isTv(context) && !Battery.tipSeen(context) && Battery.status(context) != Battery.Status.UNRESTRICTED
    val free = ask && news == null && !battery && !ProfilePickerTrigger.showing && !(PlayerSession.active && PlayerSession.covering)
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(free) {
        if (free) delay(2_500)
        open = free
    }
    val setup = rememberPasskeySetup()
    if (open) PasskeySheet(onLater = { container.appScope.launch { sync.askForPasskeyLater() } }, onSetUp = { open = false; setup.start() })
    PasskeySetupDialogs(setup)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasskeySheet(onLater: () -> Unit, onSetUp: () -> Unit) {
    GlassSheet(onDismissRequest = onLater, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { PasskeyPitch(onLater, onSetUp) }
}

@Composable
internal fun PasskeyPitch(onLater: () -> Unit, onSetUp: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.primary)
        Text("Switch to a passkey", style = MaterialTheme.typography.headlineSmall)
        Text(PASSKEY_WHY, style = MaterialTheme.typography.bodyMedium)
        Text("This phone stays signed in.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onLater) { Text("Later") }
            Button(onClick = onSetUp) { Text("Set it up") }
        }
    }
}
