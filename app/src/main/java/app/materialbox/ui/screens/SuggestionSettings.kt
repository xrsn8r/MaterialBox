package app.materialbox.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.ai.AiModel
import app.materialbox.ui.GlassSheet
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Settings → Suggestions: the user's own OpenRouter key, the model, and how it's used. */
@Composable
internal fun SuggestionSettings() {
    val suggestions = LocalAppContainer.current.suggestions
    val key by suggestions.key.collectAsStateWithLifecycle(initialValue = null)
    val model by suggestions.model.collectAsStateWithLifecycle(initialValue = null)
    val onHome by suggestions.onHome.collectAsStateWithLifecycle(initialValue = true)
    val auto by suggestions.autoRefresh.collectAsStateWithLifecycle(initialValue = true)
    val saved by suggestions.saved.collectAsStateWithLifecycle()
    val status by suggestions.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    val hasKey = !(key ?: return).isNullOrBlank()

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "Get suggestions from an AI model you choose, through your own OpenRouter account. They're based on what you've watched and saved, " +
                "and only titles your addons have are shown.",
            style = MaterialTheme.typography.bodyMedium,
        )
        KeyRow(hasKey)
        if (hasKey) {
            Row(
                Modifier.fillMaxWidth().clickable { choosing = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Model", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        model?.let { "${it.name}  ·  ${it.priceLabel}" } ?: "Choose one to get started",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(if (model == null) "Choose" else "Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (model != null) {
                SwitchRow("Show on Home", "For you rows under Continue watching.", onHome) { scope.launch { suggestions.setOnHome(it) } }
                SwitchRow(
                    "Refresh automatically", "At most once a day, when you open Home and have watched or saved something new.", auto,
                ) { scope.launch { suggestions.setAutoRefresh(it) } }
                saved?.let { RefreshLine(it, status, suggestions::refresh) }
            }
        }
        Text(
            "Each refresh and each question sends the titles you've watched, saved and turned down to OpenRouter and the model's provider. " +
                "Your name, profiles and addons aren't sent. Every profile on this phone uses this key, and it isn't synced to your other devices.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (choosing) ModelSheet(
        current = model?.id,
        load = suggestions::models,
        onPick = { choosing = false; scope.launch { suggestions.setModel(it) } },
        onDismiss = { choosing = false },
    )
}

@Composable
private fun KeyRow(hasKey: Boolean) {
    val suggestions = LocalAppContainer.current.suggestions
    val scope = rememberCoroutineScope()
    val field = rememberTextFieldState()
    val uriHandler = LocalUriHandler.current
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun save(key: String) {
        checking = true
        error = null
        scope.launch {
            error = try { suggestions.saveKey(key); field.clearText(); null }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { suggestions.reason(e) }
            checking = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasKey) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("OpenRouter key added", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { save("") }) { Text("Remove") }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedSecureTextField(state = field, label = { Text("OpenRouter API key") }, modifier = Modifier.weight(1f))
                Button(enabled = field.text.isNotBlank() && !checking, onClick = { save(field.text.toString()) }) { Text(if (checking) "Checking…" else "Save") }
            }
            Text(
                "Create a key at openrouter.ai → Keys. You can give it a spending limit there.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { uriHandler.openUri("https://openrouter.ai/settings/keys") },
            )
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(current: String?, load: suspend () -> List<AiModel>, onPick: (AiModel) -> Unit, onDismiss: () -> Unit) {
    val suggestions = LocalAppContainer.current.suggestions
    var tries by remember { mutableIntStateOf(0) }
    val state by produceState<UiState<List<AiModel>>>(UiState.Loading, tries) {
        value = UiState.Loading
        value = try { UiState.Ready(load()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { UiState.Error(suggestions.reason(e), "Couldn't load models") }
    }
    GlassSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Choose a model", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
            when (val s = state) {
                UiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is UiState.Error -> ErrorBox(s, onRetry = { tries++ })
                is UiState.Ready -> ModelList(s.data, current, onPick)
            }
        }
    }
}

/** Each maker's newest models first, then free ones, then everything; or whatever matches the search. */
internal fun modelSections(models: List<AiModel>, query: String): List<Pair<String, List<AiModel>>> {
    val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isNotEmpty()) {
        val found = models.filter { m -> words.all { it in m.name.lowercase() || it in m.id.lowercase() } }
        return if (found.isEmpty()) emptyList() else listOf("Results" to found)
    }
    val (free, paid) = models.partition { it.free }
    val (latest, rest) = paid.partition { it.latest && ':' !in it.id && it.estimate != null }
    return listOf(
        "Newest from each maker, cheapest first" to latest.sortedBy { it.estimate },
        "Free, with daily limits" to free.sortedBy { it.name.lowercase() },
        "All models" to rest.sortedBy { it.name.lowercase() },
    ).filter { it.second.isNotEmpty() }
}

@Composable
internal fun ModelList(models: List<AiModel>, current: String?, onPick: (AiModel) -> Unit) {
    var query by remember { mutableStateOf("") }
    val sections = remember(models, query) { modelSections(models, query) }
    Column {
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search ${models.size} models") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (sections.isEmpty()) item { Text("No model matches that.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge) }
            sections.forEach { (title, list) ->
                item(key = title) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp))
                }
                items(list, key = { "$title|${it.id}" }) { m ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(m) }.padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.priceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (m.id == current) Icon(Icons.Rounded.Check, "Chosen", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
