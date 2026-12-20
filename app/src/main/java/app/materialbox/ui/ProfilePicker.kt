package app.materialbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.sync.SyncProfile
import kotlinx.coroutines.launch

/**
 * "Who's watching?" shown once when the app starts, if the account has more than one profile.
 * Picking the current profile just closes it; another one saves this profile and switches.
 */
@Composable
fun ProfilePickerAtLaunch() {
    val sync = LocalAppContainer.current.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val profiles by sync.cachedProfiles.collectAsStateWithLifecycle(initialValue = emptyList())
    val ask by sync.askAtLaunch.collectAsStateWithLifecycle(initialValue = false)
    // Survives rotation, not a fresh start of the app.
    var done by rememberSaveable { mutableStateOf(false) }
    var switching by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Refresh the list in the background (profiles may have been added on the web page).
    LaunchedEffect(state.signedIn) { if (state.signedIn) runCatching { sync.profiles() } }

    val show = !done && ask && state.signedIn && profiles.size > 1
    AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut() + scaleOut(targetScale = 1.08f)) {
        BackHandler { done = true }
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(enabled = false) {},
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.safeDrawingPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                Text("Who's watching?", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    profiles.forEach { p ->
                        ProfileChoice(p, current = p.id == state.profileId, busy = switching == p.id, enabled = switching == null) {
                            if (p.id == state.profileId) done = true
                            else {
                                switching = p.id
                                scope.launch {
                                    runCatching { sync.switchTo(p) }
                                    switching = null
                                    done = true
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileChoice(p: SyncProfile, current: Boolean, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(112.dp).clip(MaterialTheme.shapes.large)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(Color(p.color))
                .then(if (current) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(36.dp))
            else Text(p.name.take(1).uppercase(), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        }
        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
