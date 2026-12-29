package app.materialbox.ui

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay

/** Android's battery settings for MaterialBox. */
internal object Battery {
    enum class Status { UNRESTRICTED, OPTIMIZED, RESTRICTED }

    fun status(context: Context): Status {
        val am = context.getSystemService(ActivityManager::class.java)
        if (am?.isBackgroundRestricted == true) return Status.RESTRICTED
        val pm = context.getSystemService(PowerManager::class.java)
        return if (pm?.isIgnoringBatteryOptimizations(context.packageName) == true) Status.UNRESTRICTED else Status.OPTIMIZED
    }

    fun isTv(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    /**
     * Android's own "Let app always run in the background?" prompt, or the app's settings page
     * when the setting is "Restricted" (the prompt can't lift that) or the prompt isn't available.
     */
    @SuppressLint("BatteryLife")
    fun open(context: Context) {
        val pkg = Uri.parse("package:${context.packageName}")
        val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        val first = if (status(context) == Status.RESTRICTED) details else ask
        runCatching { context.startActivity(first) }.recoverCatching { context.startActivity(details) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("device", Context.MODE_PRIVATE)
    fun tipSeen(context: Context) = prefs(context).getBoolean("battery_tip_seen", false)
    fun markTipSeen(context: Context) = prefs(context).edit().putBoolean("battery_tip_seen", true).apply()
}

/** The current battery status, re-read whenever the app comes back to the screen. */
@Composable
internal fun rememberBatteryStatus(): Battery.Status {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return remember(lifecycle.isAtLeast(Lifecycle.State.RESUMED)) { Battery.status(context) }
}

private const val WHY =
    "To save battery, Android can pause apps in the background. For MaterialBox that can cut off " +
        "picture-in-picture and audio with the screen off, stall long downloads, and stop your " +
        "progress syncing to your other devices when you leave the app."

private const val COST =
    "MaterialBox only works in the background while you're watching, downloading or finishing a " +
        "sync, so this makes little difference to battery life."

/** One-time walkthrough on Home (phones only) for letting MaterialBox run in the background. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BatteryTip() {
    val context = LocalContext.current
    if (Battery.isTv(context)) return
    val status = rememberBatteryStatus()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Let Home settle first, and don't pile on top of the update or What's new prompts.
        delay(2_500)
        open = !Battery.tipSeen(context) && Battery.status(context) != Battery.Status.UNRESTRICTED
    }
    val shown = open && !Turns.account
    DisposableEffect(shown) { Turns.battery = shown; onDispose { Turns.battery = false } }
    if (!shown) return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close() { Battery.markTipSeen(context); open = false }
    GlassSheet(onDismissRequest = ::close, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.BatteryChargingFull, null, tint = MaterialTheme.colorScheme.primary)
            Text("Keep playback and downloads running", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(WHY, style = MaterialTheme.typography.bodyMedium)
            BatterySteps(status)
            Text(COST, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = ::close) { Text("Not now") }
                Button(onClick = { close(); Battery.open(context) }) { Text("Set up") }
            }
            Text(
                "You can change this any time in Settings → Advanced → Battery.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BatterySteps(status: Battery.Status) {
    val steps = if (status == Battery.Status.RESTRICTED) listOf(
        "Tap Set up to open MaterialBox's app info.",
        "Tap App battery usage (or Battery).",
        "Choose Unrestricted, then come back.",
    ) else listOf(
        "Tap Set up.",
        "Android asks \"Let app always run in background?\". Tap Allow.",
        "If you see a settings page instead, tap App battery usage and choose Unrestricted.",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${i + 1}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(step, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Settings → Advanced → Battery. */
@Composable
internal fun BatterySettings() {
    val context = LocalContext.current
    val status = rememberBatteryStatus()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when (status) {
                Battery.Status.UNRESTRICTED -> "Unrestricted: MaterialBox can keep running in the background."
                Battery.Status.OPTIMIZED -> "Optimized: Android may pause MaterialBox in the background."
                Battery.Status.RESTRICTED -> "Restricted: background playback, downloads and syncing can stop when you leave the app."
            },
            style = MaterialTheme.typography.bodyLarge,
            color = if (status == Battery.Status.RESTRICTED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(WHY + " " + COST, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (status != Battery.Status.UNRESTRICTED) {
            BatterySteps(status)
            FilledTonalButton(onClick = { Battery.open(context) }) { Text("Set up") }
        } else {
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
            }) { Text("Open app battery settings") }
        }
    }
}
