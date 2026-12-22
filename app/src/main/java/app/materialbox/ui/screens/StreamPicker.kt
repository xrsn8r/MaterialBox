package app.materialbox.ui.screens

import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material.icons.rounded.PlayArrow
import app.materialbox.ui.GlassSheet
import androidx.compose.material3.TextButton
import app.materialbox.data.StreamInfo
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Download
import app.materialbox.data.DownloadRepository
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
import androidx.compose.material3.Button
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
    onDownload: (StreamOption) -> Unit,
    onChoose: (StreamOption) -> Unit,
    onRetry: () -> Unit = {},
    onShowAll: () -> Unit = {},
) {
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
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
                Button(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) { Text("Try again") }
            }
            is UiState.Ready -> {
                val result = s.data
                when {
                    sheet.noAddons -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Add an addon that provides streams in Settings to watch this.")
                        Button(onClick = onOpenSettings) { Text("Open settings") }
                    }
                    result.options.isEmpty() && sheet.hidden == 0 -> Text(
                        "No playable streams found. MaterialBox plays direct links, so make sure your addon has a debrid " +
                            "service or other direct source configured." +
                            if (result.failedAddons.isNotEmpty()) "\n\nNot reachable: ${result.failedAddons.joinToString()}." else "",
                        modifier = Modifier.padding(24.dp),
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
                                isBest = isBest,
                                onClick = { onChoose(option) },
                                onDownload = if (option.addonName != "Downloaded" && DownloadRepository.canDownload(option)) {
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StreamRow(option: StreamOption, showAddon: Boolean, isBest: Boolean, onClick: () -> Unit, onDownload: (() -> Unit)?) {
    val info = remember(option) { StreamInfo.of(option) }
    val offline = option.addonName == "Downloaded"
    Surface(
        onClick = onClick,
        shape = if (isBest) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
        color = when {
            isBest || offline -> MaterialTheme.colorScheme.primaryContainer
            // See-through, so the glass behind it shows.
            else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isBest) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        Icons.Rounded.PlayArrow, null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie9Sided.toShape()).padding(4.dp),
                    )
                    Text("Best match", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val badge = if (offline) "Offline" else info.quality
                    badge?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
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
