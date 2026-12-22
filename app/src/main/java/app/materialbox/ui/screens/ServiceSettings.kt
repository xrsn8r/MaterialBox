package app.materialbox.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch

@Composable
internal fun MdbListSettings() {
    val mdblist = LocalAppContainer.current.mdblist
    val saved by mdblist.key.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val current = saved ?: return
    val keyField = rememberTextFieldState(current)
    LaunchedEffect(current) { keyField.setTextAndPlaceCursorAtEnd(current) }
    val key = keyField.text.toString()
    val uriHandler = LocalUriHandler.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Adds Rotten Tomatoes, Metacritic, Letterboxd, MyAnimeList and Trakt scores to details pages.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedSecureTextField(
                state = keyField,
                label = { Text("MDBList API key") },
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = key.trim() != current,
                onClick = { scope.launch { mdblist.saveKey(key) } },
            ) { Text("Save") }
        }
        Text(
            "Get a free key at mdblist.com → Preferences → API. Works for titles with IMDb or TVDB IDs. With a MaterialBox account, the key syncs through your own server.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { uriHandler.openUri("https://mdblist.com/preferences/") },
        )
    }
}

@Composable
internal fun TmdbSettings() {
    val tmdb = LocalAppContainer.current.tmdb
    val saved by tmdb.settings.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val current = saved ?: return
    val keyField = rememberTextFieldState(current.key)
    LaunchedEffect(current.key) { keyField.setTextAndPlaceCursorAtEnd(current.key) }
    val key = keyField.text.toString()
    val uriHandler = LocalUriHandler.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Use TMDB for title logos, cast, studios, trailers and more",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = current.enabled,
                onCheckedChange = { on -> scope.launch { tmdb.save(current.key, on) } },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedSecureTextField(
                state = keyField,
                label = { Text("TMDB API key or read access token") },
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = key.trim() != current.key,
                onClick = { scope.launch { tmdb.save(key, current.enabled) } },
            ) { Text("Save") }
        }
        Text(
            "Get a free key at themoviedb.org → Settings → API. Works for titles with IMDb, TMDB or TVDB IDs. Your addon's descriptions and logos are kept; TMDB fills in the rest.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { uriHandler.openUri("https://www.themoviedb.org/settings/api") },
        )
    }
}
