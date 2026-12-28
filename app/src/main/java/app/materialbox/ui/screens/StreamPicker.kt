package app.materialbox.ui.screens

import app.materialbox.player.isSameAs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.components.Pick
import app.materialbox.ui.components.MainButton
import app.materialbox.ui.veil
import app.materialbox.data.QualityDial
import app.materialbox.data.DialStep
import androidx.compose.foundation.shape.CircleShape
import app.materialbox.ui.GlassSheet
import androidx.compose.material3.TextButton
import app.materialbox.data.StreamInfo
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Download
import app.materialbox.data.Downloads
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.components.UiState
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StreamPickerSheet(
    sheet: DetailsViewModel.StreamSheet,
    title: String,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onDownload: ((StreamOption) -> Unit)?,
    onChoose: (StreamOption) -> Unit,
    onRetry: () -> Unit = {},
    onShowAll: () -> Unit = {},
    /** The stream to switch from, marked in the list. */
    playing: StreamOption? = null,
    /** Starts with the list instead of the dial. */
    files: Boolean = false,
) {
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        // The full list instead of the dial.
        var list by remember { mutableStateOf(files) }
        when (val s = sheet.state) {
            UiState.Loading -> Column(
                Modifier.fillMaxWidth().height(200.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LoadingIndicator(Modifier.size(48.dp))
                if (sheet.auto) Text("Finding the best stream…", style = MaterialTheme.typography.bodyMedium)
            }
            is UiState.Error -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium)
                Text(s.message, style = MaterialTheme.typography.bodyMedium)
                MainButton("Try again", onRetry, Modifier.padding(top = 8.dp), height = 48.dp)
            }
            is UiState.Ready -> {
                val result = s.data
                val steps = remember(result.options) { QualityDial.of(result.options) }
                when {
                    sheet.noAddons -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Add an addon that provides streams in Settings to watch this.")
                        MainButton("Open settings", onOpenSettings, height = 48.dp)
                    }
                    result.options.isEmpty() && sheet.hidden == 0 -> Text(
                        "No playable streams found. MaterialBox plays direct links, so make sure your addon has a debrid " +
                            "service or other direct source configured." +
                            if (result.failedAddons.isNotEmpty()) "\n\nNot reachable: ${result.failedAddons.joinToString()}." else "",
                        modifier = Modifier.padding(24.dp),
                    )
                    !list && steps.isNotEmpty() -> Dial(
                        steps, sheet.best, result.options.size, sheet.noMatch,
                        onFiles = { list = true }, onChoose = onChoose, onDownload = onDownload,
                    )
                    else -> {
                        if (sheet.noMatch || sheet.hidden > 0) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    when {
                                        sheet.noMatch && sheet.hidden > 0 -> "No stream matched your filters for one-tap play. ${sheet.hidden} hidden."
                                        sheet.noMatch -> "Couldn't pick a stream automatically. Choose one below."
                                        else -> "${sheet.hidden} hidden by your filters"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (sheet.hidden > 0) TextButton(onClick = onShowAll) { Text("Show all") }
                            }
                        }
                        val manyAddons = result.options.map { it.addonName }.distinct().size > 1
                        val best = sheet.best?.takeIf { it in result.options && result.options.size > 1 }
                        LazyColumn(
                            Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            @Composable
                            fun Stream(option: StreamOption, isBest: Boolean = false) = StreamRow(
                                option,
                                showAddon = manyAddons,
                                note = if (option.isSameAs(playing)) "Playing now" else if (isBest) "Best match" else null,
                                onClick = { onChoose(option) },
                                onDownload = if (onDownload != null && option.addonName != Downloads.SOURCE && Downloads.canDownload(option)) {
                                    { onDownload(option) }
                                } else null,
                            )
                            if (best != null) {
                                item(key = "best") { Stream(best, isBest = true) }
                                item(key = "others") {
                                    Text("Other streams", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
                                }
                            }
                            items(if (best == null) result.options else result.options.filter { it !== best }) { Stream(it) }
                        }
                    }
                }
            }
        }
    }
}

/** Choose how good, not which file. The file it would play is named under it. */
@Composable
private fun Dial(
    steps: List<DialStep>,
    best: StreamOption?,
    count: Int,
    noMatch: Boolean,
    onFiles: () -> Unit,
    onChoose: (StreamOption) -> Unit,
    onDownload: ((StreamOption) -> Unit)?,
) {
    val usual = remember(steps, best) { QualityDial.indexOf(steps, best) }
    var on by remember(steps) { mutableIntStateOf(usual) }
    val haptics = LocalHapticFeedback.current
    // One-tap play's own pick, where it's in this step.
    val pick = if (on == usual && best != null) best else steps[on].pick
    val info = remember(pick) { StreamInfo.of(pick) }
    val size = info.tags.lastOrNull()?.takeIf { it.endsWith("GB") || it.endsWith("MB") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
        Text(
            if (noMatch) "Nothing fits your filters. Which quality?" else "Which quality?",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.forEachIndexed { i, step ->
                val lit = i == on
                val grow by animateFloatAsState(if (lit) 1.45f else 1f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "grow")
                val fill by animateColorAsState(if (lit) MaterialTheme.colorScheme.onSurface else veil(0.1f), label = "fill")
                val ink = if (lit) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
                Column(
                    Modifier
                        .weight(grow).height(104.dp).clip(RoundedCornerShape(28.dp)).background(fill)
                        .clickable(role = Role.RadioButton) { if (!lit) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); on = i }
                        .semantics(mergeDescendants = true) { selected = lit },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(step.name, style = if (lit && steps.size < 5) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, softWrap = false)
                    Text(step.word, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.65f), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 22.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                val facts = info.tags.filter { it != size }
                Text(facts.joinToString(", ").ifBlank { info.title ?: pick.label }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val under = listOfNotNull(size, info.bitrate, info.audioFlags.takeIf { it.isNotEmpty() }?.joinToString(" ")).joinToString(" · ")
                if (under.isNotEmpty()) Text(under, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
            Pick(if (count > 1) "All $count files" else "File details", false, onFiles)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MainButton("Play", { onChoose(pick) }, Modifier.weight(1f), Icons.Rounded.PlayArrow, height = 60.dp)
            if (onDownload != null && pick.addonName != Downloads.SOURCE && Downloads.canDownload(pick)) RoundButton(Icons.Rounded.Download, "Download", { onDownload(pick) }, size = 60.dp)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StreamRow(option: StreamOption, showAddon: Boolean, note: String?, onClick: () -> Unit, onDownload: (() -> Unit)?) {
    val info = remember(option) { StreamInfo.of(option) }
    val offline = option.addonName == Downloads.SOURCE
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        // See-through, so the glass behind it shows.
        color = veil(if (note != null) 0.17f else 0.08f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (note != null) Text(note, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val badge = if (offline) "Offline" else info.quality
                    badge?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.onSurface, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        if (offline) "Downloaded copy" else info.title ?: option.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (info.tags.isNotEmpty()) {
                    Text(
                        info.tags.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val langs = listOfNotNull(
                    info.audioFlags.takeIf { it.isNotEmpty() }?.let { "Audio " + it.joinToString(" ") },
                    info.subtitleFlags.takeIf { it.isNotEmpty() }?.let { "Subs " + it.joinToString(" ") },
                    info.bitrate,
                    option.addonName.takeIf { showAddon && !offline },
                )
                if (langs.isNotEmpty()) {
                    Text(
                        langs.joinToString("   "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onDownload != null) IconButton(onClick = onDownload) { Icon(Icons.Rounded.Download, "Download") }
        }
    }
}
