package app.materialbox.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** An app's own sheet, given what's in it and what closes it. */
typealias FamilySheet = @Composable (close: () -> Unit, content: @Composable () -> Unit) -> Unit

/**
 * One's picture at the top of Settings. Holding it shows the other apps; so does a tap when [onTap] is null.
 * Without a [name], nobody is signed in.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FamilyPicture(family: Family, name: String?, color: Long, avatar: String?, onTap: (() -> Unit)?, tapLabel: String?, sheet: FamilySheet) {
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier.clip(CircleShape).combinedClickable(
            role = Role.Button, onClickLabel = tapLabel ?: "Switch apps", onLongClickLabel = "Switch apps", onLongClick = { open = true }, onClick = onTap ?: { open = true },
        ).semantics { contentDescription = name ?: "Your apps" },
    ) {
        if (name != null) ProfilePicture(name, color, avatar, 48.dp)
        else Surface(Modifier.size(48.dp), CircleShape, MaterialTheme.colorScheme.secondaryContainer) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Person, null) } }
    }
    if (open) sheet({ open = false }) { FamilyApps(family) { open = false } }
}

/** Every app: a tap changes to it, or to where it can be downloaded. */
@Composable
fun FamilyApps(family: Family, onDone: () -> Unit) = Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
    for (app in FamilyApp.entries) {
        val here = app == family.me; val there = remember(app) { family.has(app) }
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).clickable(role = Role.Button) { onDone(); if (!here) family.open(app) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val icon = rememberIcon(app, there)
            if (icon != null) Image(icon, null, Modifier.size(56.dp).clip(CircleShape))
            else Surface(Modifier.size(56.dp), CircleShape, MaterialTheme.colorScheme.secondaryContainer) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, null) } }
            Column(Modifier.weight(1f)) {
                Text(app.title, style = MaterialTheme.typography.titleLarge)
                Text(if (here) "You're here" else if (there) app.about else "Not on this phone yet. Tap to get it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (here) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun rememberIcon(app: FamilyApp, there: Boolean) = LocalContext.current.packageManager.let { packages ->
    remember(app, there) { if (there) runCatching { packages.getApplicationIcon(app.id).toBitmap(192, 192).asImageBitmap() }.getOrNull() else null }
}

/** What an app does with another one's account. */
class Joining(
    /** Signs in with the code and takes over that profile. Throws with the reason when it doesn't work. */
    val signIn: suspend (account: FamilyAccount, server: String, code: String, pin: String) -> Unit,
    /** What an OpenRouter key is for here, or null when there's one already. */
    val keyFor: String?,
    val useKey: suspend (String) -> Unit,
)

/** Who the other app is signed in as, while this one is [signedOut]. */
@Composable
fun rememberFamilyAccount(family: Family, signedOut: Boolean): FamilyAccount? {
    // A moment later: opening the app comes first, and by then it's known who is signed in here.
    val found by produceState<FamilyAccount?>(null, family, signedOut) { value = null; if (signedOut) { delay(SETTLE_MS); value = family.account() } }
    return found
}
private const val SETTLE_MS = 1_200L

/** "Continue as Alex": signs in with the account the other app has, so there's nothing to type. */
@Composable
fun ContinueAs(family: Family, account: FamilyAccount, joining: Joining, onLater: (() -> Unit)? = null, onDone: () -> Unit = {}, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }; var key by remember { mutableStateOf(true) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ProfilePicture(account.name, account.color, account.avatar, 84.dp)
        Text("Continue as ${account.name}?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text("${account.of?.title ?: "Another app"} is signed in on this phone. ${family.me.title} can use the same account and profile.", style = MaterialTheme.typography.bodyMedium, color = quiet, textAlign = TextAlign.Center)
        if (account.locked) OutlinedTextField(
            pin, { pin = it.filter(Char::isDigit).take(4); problem = null }, label = { Text("PIN") }, singleLine = true, isError = problem != null,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        val offersKey = account.aiKey && joining.keyFor != null
        if (offersKey) Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).toggleable(key, role = Role.Switch) { key = it }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Use its OpenRouter key too", style = MaterialTheme.typography.bodyLarge)
                Text(joining.keyFor.orEmpty(), style = MaterialTheme.typography.bodySmall, color = quiet)
            }
            Switch(key, null)
        }
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        Button({
            busy = true; problem = null
            scope.launch {
                attempt { family.withCode(account.of ?: throw java.io.IOException("Try again.")) { server, code -> joining.signIn(account, server, code, pin) } }.onSuccess {
                    if (offersKey && key) attempt { account.of?.let { family.aiKey(it) }?.let { joining.useKey(it) } }
                    onDone()
                }.onFailure { problem = it.message ?: "That didn't work. Try again."; pin = "" }
                busy = false
            }
        }, Modifier.fillMaxWidth(), enabled = !busy && (!account.locked || pin.length == 4)) { Text(if (busy) "Signing in…" else "Continue") }
        if (onLater != null) TextButton(onLater, enabled = !busy) { Text("Not now") }
    }
}

/** Offers it by itself, once. */
@Composable
fun OfferFamilyAccount(family: Family, signedOut: Boolean, joining: Joining, sheet: FamilySheet, onShowing: (Boolean) -> Unit = {}) {
    var open by remember { mutableStateOf(true) }
    val account = rememberFamilyAccount(family, signedOut && open && !family.offered)
    // It signs in halfway; the sheet stays until all of it is done.
    var showing by remember { mutableStateOf<FamilyAccount?>(null) }
    LaunchedEffect(account) { if (account != null) showing = account }
    LaunchedEffect(showing != null) { onShowing(showing != null) }
    val shown = showing ?: return
    fun close() { family.offered = true; open = false; showing = null }
    sheet(::close) { ContinueAs(family, shown, joining, ::close, ::close, Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 24.dp)) }
}

/** Under a field for an OpenRouter key, when another app has one. */
@Composable
fun FamilyKeyButton(family: Family, useKey: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val found by produceState<FamilyApp?>(null, family) { value = family.others.firstOrNull { family.account(it)?.aiKey == true } }
    val keeper = found ?: return
    var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    TextButton({ busy = true; problem = null; scope.launch { attempt { useKey(family.aiKey(keeper) ?: throw java.io.IOException("${keeper.title} didn't answer.")) }.onFailure { problem = it.message }; busy = false } }, enabled = !busy) {
        Text(if (busy) "Checking…" else "Use the key from ${keeper.title}")
    }
    problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
}
