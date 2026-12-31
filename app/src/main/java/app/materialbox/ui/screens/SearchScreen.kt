package app.materialbox.ui.screens

import app.materialbox.common.clearGlass
import app.materialbox.common.LiquidDockMargin
import app.materialbox.common.LiquidDockBar
import app.materialbox.common.NoTitle
import app.materialbox.ui.LocalDockField
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import app.materialbox.ui.glowColour
import app.materialbox.ui.glassTint
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.LitBy
import app.materialbox.player.PlayerSession
import app.materialbox.data.setWatchlisted
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextOverflow
import app.materialbox.ui.components.ScreenTitle
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.SearchOff
import app.materialbox.ui.components.EmptyState
import app.materialbox.ui.components.PosterRowsPlaceholder
import app.materialbox.ui.components.ErrorBox
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Mic
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.widget.Toast
import android.speech.RecognizerIntent
import android.content.Intent
import android.content.ActivityNotFoundException
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.UiState
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val vm = viewModel { SearchViewModel(container) }
    LaunchedEffect(SearchOnOpen.text) { SearchOnOpen.text?.let { vm.closeAnswer(); vm.query.value = it; SearchOnOpen.text = null } }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val kind by vm.kindFilter.collectAsStateWithLifecycle()
    val genre by vm.genreFilter.collectAsStateWithLifecycle()
    val trending by vm.trending.collectAsStateWithLifecycle()
    val genres by vm.genres.collectAsStateWithLifecycle()
    val browseGenre by vm.browseGenre.collectAsStateWithLifecycle()
    val browse by vm.browse.collectAsStateWithLifecycle()
    val canAsk by vm.canAsk.collectAsStateWithLifecycle()
    val answer by vm.answer.collectAsStateWithLifecycle()
    val posters by vm.genrePosters.collectAsStateWithLifecycle()
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(emptyList())
    val open: (MediaItem) -> Unit = { vm.commit(); onOpen(it) }
    val context = LocalContext.current
    // Voice search through Android's speech recogniser (Google on a Pixel); no microphone permission
    // needed, the recogniser asks for its own.
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            vm.closeAnswer()
            vm.query.value = spoken
            vm.commit()
        }
    }
    val startVoice = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search anime, movies and series")
        try { voice.launch(intent) } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "Voice search isn't available on this phone", Toast.LENGTH_SHORT).show()
        }
    }

    val browsing = browseGenre?.takeIf { results == null }
    val found = (results as? UiState.Ready)?.data?.takeIf { answer == null }
    val rows = remember(found, kind, genre) { found?.let { SearchFilters.apply(it, kind, genre) }.orEmpty() }
    // The best match takes the page, and its colour.
    val best = remember(rows, query) { SearchFilters.best(rows, query) }
    val light = LocalPageLight.current
    val before = remember { light?.item }
    LitBy(best ?: before)
    if (found == null && answer == null && browsing != null) BackHandler { vm.browseGenre.value = null }

    // The field sits where your thumb is: above the navigation, or above the keyboard while you type.
    val lift = contentPadding.calculateBottomPadding() - 14.dp + if (PlayerSession.active && !PlayerSession.covering) 76.dp else 0.dp
    val dock = LocalDockField.current
    val bottom = lift + (if (dock == null) FIELD else 0.dp) + 16.dp
    val hint = if (canAsk) "Titles, or what you're in the mood for" else "Anime, films and shows"
    val field: @Composable () -> Unit = { SearchField(query, hint, onChange = { vm.closeAnswer(); vm.query.value = it }, onDone = vm::commit, onVoice = startVoice, clear = dock != null) }
    // In the Liquid glass style the bar at the bottom opens into it.
    if (dock != null) { SideEffect { dock.field = field }; DisposableEffect(dock) { onDispose { dock.field = null } } }
    Box(Modifier.fillMaxSize()) {
        when {
            answer != null -> Column(Modifier.statusBarsPadding()) {
                BackHandler { vm.closeAnswer() }
                ScreenTitle("Suggestions", Modifier.padding(horizontal = 16.dp), onBack = vm::closeAnswer)
                AnswerPage(answer!!, bottom, onRetry = vm::ask, onOpen = onOpen)
            }
            found != null && found.isNotEmpty() -> { NoTitle(); Found(
                best, rows, SearchFilters.kinds(found), SearchFilters.genres(found.flatMap { it.items }, kind), kind, genre, bottom,
                saved = watchlist.any { it.id == best?.id },
                onKind = { vm.kindFilter.value = it; vm.genreFilter.value = null }, onGenre = { vm.genreFilter.value = it },
                onSave = { item, on -> container.appScope.launch { container.setWatchlisted(item, on) } },
                onPlay = { PlayOnOpen.ask(it); open(it) }, onOpen = open,
            ) }
            results == null && browsing == null && (recent.isNotEmpty() || trending != null || genres.isNotEmpty()) -> BrowsePage(
                recent, trending, genres, posters, bottom,
                onPick = { vm.query.value = it }, onForget = vm::forget, onClear = vm::clearRecent, onGenre = { vm.browseGenre.value = it }, onOpen = onOpen,
            )
            else -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                ScreenTitle(browsing ?: "Search", Modifier.padding(horizontal = 16.dp), onBack = browsing?.let { { vm.browseGenre.value = null } })
                when (val r = results) {
                    null -> if (browsing != null) GenrePage(browsing, browse, bottom, onRetry = vm::retry, onOpen = onOpen)
                    else SearchHint("Search the catalogs of your addons.")
                    UiState.Loading -> PosterRowsPlaceholder(Modifier.padding(top = 8.dp), rows = 2)
                    is UiState.Error -> ErrorBox(r, onRetry = vm::retry)
                    is UiState.Ready -> EmptyState(Icons.Rounded.SearchOff, "No results", "Nothing in your addons' catalogs matches \"${query.trim()}\". Try a different spelling or a shorter name.")
                }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets(bottom = lift).union(WindowInsets.ime.add(WindowInsets(bottom = if (dock == null) 12.dp else 12.dp + LiquidDockBar + LiquidDockMargin)))).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (canAsk && answer == null && query.trim().length >= 3) Row(
                (if (dock != null) Modifier.clearGlass().clip(CircleShape) else Modifier.clip(CircleShape).background(light?.tones?.lit ?: glassTint())).clickable(role = Role.Button, onClick = vm::ask).padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = glowColour())
                Text("Ask AI about “${query.trim()}”", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (dock == null) field()
        }
    }
}

private val FIELD = 58.dp

@Composable
private fun SearchField(query: String, hint: String, onChange: (String) -> Unit, onDone: () -> Unit, onVoice: () -> Unit, /** On glass that's there already. */ clear: Boolean = false) {
    val solid by animateColorAsState(LocalPageLight.current?.tones?.lit ?: MaterialTheme.colorScheme.surfaceContainerHigh, label = "field")
    val ground = if (clear) Color.Transparent else solid
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.padding(start = 6.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear") }
            else IconButton(onClick = onVoice) { Icon(Icons.Rounded.Mic, "Voice search") }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone(); keyboard?.hide() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = ground, unfocusedContainerColor = ground,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth().height(if (clear) LiquidDockBar else FIELD),
    )
}

/** Lets something outside the page search for a title there. */
object SearchOnOpen { var text by mutableStateOf<String?>(null) }
