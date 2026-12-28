package app.materialbox.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import app.materialbox.ui.veil
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.ai.AiModel
import app.materialbox.data.ai.Pick
import app.materialbox.data.ai.SuggestionsRepository
import app.materialbox.data.ai.SuggestionsRepository.Saved
import app.materialbox.data.ai.SuggestionsRepository.Status
import app.materialbox.data.ai.costLabel
import app.materialbox.data.ai.modelSections
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI
import java.text.DateFormat
import java.util.Date

/** The For you rows on Home, under Continue watching. Their titles open the page with the reasons. */
internal fun LazyListScope.suggestionRows(saved: Saved?, status: Status, onOpen: (MediaItem) -> Unit, onRest: (Pick) -> Unit, onMore: () -> Unit) {
    val rows = saved?.rows.orEmpty()
    if (rows.isEmpty() && status !is Status.Idle) item(key = "ai:status") {
        NoteCard(
            if (status is Status.Failed) "Couldn't get suggestions" else "Finding titles for you",
            (status as? Status.Failed)?.message ?: "This can take a minute.",
            Modifier.padding(horizontal = PageMargin).widthIn(max = 640.dp), onClick = onMore,
        )
    }
    rows.forEachIndexed { i, row ->
        item(key = "ai:$i") {
            ScrollRow(row.heading, row.picks, key = { it.item.id }, onTitle = onMore) { p -> PosterCard(p.item, titled = false, onRest = { onRest(p) }) { onOpen(p.item) } }
        }
    }
}

/** Suggestions with why each was picked. */
@Composable
internal fun ForYouScreen(nav: Nav) {
    val c = LocalContainer.current
    val saved by c.suggestions.saved.collectAsState()
    val status by c.suggestions.status.collectAsState()
    ForYouPage(
        saved ?: return, status, onOpen = nav::open, onBack = { nav.back() }, onRefresh = c.suggestions::refresh,
        onDecline = { c.scope.launch { c.suggestions.decline(it) } },
    )
}

@Composable
internal fun ForYouPage(
    saved: Saved, status: Status, onOpen: (MediaItem) -> Unit, onBack: () -> Unit, onRefresh: () -> Unit, onDecline: (MediaItem) -> Unit,
) {
    PickGrid(PaddingValues(start = PageMargin, end = PageMargin, top = TopBarHeight, bottom = 120.dp)) {
        full { ScreenTitle("For you", onBack = onBack) }
        full { RefreshLine(saved, status, onRefresh, Modifier.widthIn(max = 640.dp)) }
        saved.rows.forEachIndexed { i, row ->
            // The page itself is already called For you.
            if (i > 0) full { SectionTitle(row.heading, Modifier.padding(top = 12.dp)) }
            items(row.picks, key = { "$i:${it.item.id}" }) { p -> PickCard(p, onClick = { onOpen(p.item) }, onDecline = { onDecline(p.item) }) }
        }
    }
}

private fun LazyGridScope.full(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
internal fun PickGrid(padding: PaddingValues, content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(380.dp), Modifier.fillMaxSize(), contentPadding = padding,
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
)

/** Who picked these and when, with a button for a new set. */
@Composable
internal fun RefreshLine(saved: Saved, status: Status, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val working = status is Status.Working
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            when {
                working -> "Finding titles for you. This can take a minute."
                status is Status.Failed -> status.message
                saved.at == 0L -> "Nothing picked yet"
                else -> "Picked by ${saved.modelName}\n" + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(saved.at)) +
                    saved.cost?.takeIf { it > 0 }?.let { "  ·  cost ${costLabel(it)}" }.orEmpty()
            },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = if (status is Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (working) CircularProgressIndicator(Modifier.size(32.dp)) else PageButton("Refresh", Icons.Rounded.Refresh, onClick = onRefresh)
    }
}

/** One suggestion as a card: poster, title and the reason for it. */
@Composable
internal fun PickCard(pick: Pick, onClick: () -> Unit, onDecline: (() -> Unit)? = null) {
    Surface(onClick, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = veil(0.1f)) {
        Row(Modifier.heightIn(min = 144.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AsyncImage(
                pick.item.poster, null,
                Modifier.size(width = 80.dp, height = 120.dp).clip(MaterialTheme.shapes.medium).background(veil()),
                filterQuality = FilterQuality.High, contentScale = ContentScale.Crop,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(pick.item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val kind = when (pick.item.kind) { MediaKind.MOVIE -> "Movie"; MediaKind.SERIES -> "Series"; MediaKind.ANIME -> "Anime" }
                Text(
                    listOfNotNull(pick.item.year, pick.item.genres.firstOrNull() ?: kind).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
                if (pick.reason.isNotBlank()) Text(pick.reason, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (onDecline != null) IconButton(onClick = onDecline) {
                Icon(Icons.Rounded.Close, "Not interested in ${pick.item.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A clickable card with an icon, a line of text and a quieter one under it. */
@Composable
internal fun NoteCard(title: String, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = veil(0.1f)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What the model came up with for a question. */
internal sealed interface Answer {
    data object Loading : Answer
    data class Failed(val message: String) : Answer
    data class Ready(val picks: List<Pick>) : Answer
}

@Composable
internal fun AnswerPage(state: Answer, onRetry: () -> Unit, onOpen: (MediaItem) -> Unit) = when (state) {
    Answer.Loading -> Empty("Finding titles that fit", "This can take a minute.") { CircularProgressIndicator() }
    is Answer.Failed -> Empty("Couldn't get suggestions", state.message) { Button(onClick = onRetry) { Text("Try again") } }
    is Answer.Ready ->
        if (state.picks.isEmpty()) Empty("Nothing to show", "Your addons don't have the titles the model suggested. Try describing it another way.")
        else PickGrid(PaddingValues(bottom = 120.dp)) { items(state.picks, key = { it.item.id }) { PickCard(it, onClick = { onOpen(it.item) }) } }
}

/** Settings → Suggestions: the user's own OpenRouter key, the model, and how it's used. */
@Composable
internal fun SuggestionsSection() {
    val s = LocalContainer.current.suggestions
    val key by s.key.collectAsState(null)
    val model by s.model.collectAsState(null)
    val onHome by s.onHome.collectAsState(true)
    val auto by s.autoRefresh.collectAsState(true)
    val saved by s.saved.collectAsState()
    val status by s.status.collectAsState()
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    val hasKey = (key ?: return).isNotBlank()
    Hint(SuggestionsRepository.ABOUT)
    KeyRow(hasKey)
    if (hasKey) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Model"); Hint(model?.let { "${it.name}  ·  ${it.priceLabel}" } ?: "Choose one to get started") }
            FilledTonalButton(onClick = { choosing = true }) { Text(if (model == null) "Choose" else "Change") }
        }
        if (model != null) {
            SwitchRow("Show on Home", "For you rows under Continue watching.", onHome) { scope.launch { s.setOnHome(it) } }
            SwitchRow("Refresh automatically", "At most once a day across your devices, when you open Home and have watched or saved something new.", auto) { scope.launch { s.setAutoRefresh(it) } }
            saved?.let { RefreshLine(it, status, s::refresh) }
        }
    }
    Text(SuggestionsRepository.PRIVACY, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (choosing) ModelDialog(model?.id, onPick = { choosing = false; scope.launch { s.setModel(it) } }) { choosing = false }
}

@Composable
private fun KeyRow(hasKey: Boolean) {
    val s = LocalContainer.current.suggestions
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun save(key: String) {
        if (checking) return
        checking = true; error = null
        scope.launch {
            error = try { s.saveKey(key); text = ""; null } catch (e: CancellationException) { throw e } catch (e: Exception) { s.reason(e) }
            checking = false
        }
    }
    if (hasKey) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("OpenRouter key added", Modifier.weight(1f))
        TextButton(onClick = { save("") }) { Text("Remove") }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).onEnter { if (text.isNotBlank()) save(text) }, label = { Text("OpenRouter API key") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
            )
            Button(onClick = { save(text) }, enabled = text.isNotBlank() && !checking) { Text(if (checking) "Checking…" else "Save") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Hint("You can give the key a spending limit on OpenRouter.")
            TextButton(onClick = { runCatching { Desktop.getDesktop().browse(URI(SuggestionsRepository.KEYS_URL)) } }) { Text("Create a key") }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun ModelDialog(current: String?, onPick: (AiModel) -> Unit, onDismiss: () -> Unit) {
    val s = LocalContainer.current.suggestions
    var tries by remember { mutableIntStateOf(0) }
    var models by remember { mutableStateOf<List<AiModel>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tries) {
        error = null
        try { models = s.models() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = s.reason(e) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a model") },
        text = {
            Box(Modifier.width(520.dp).height(520.dp)) {
                val list = models
                when {
                    list != null -> ModelList(list, current, onPick)
                    error != null -> Empty("Couldn't load models", error!!) { Button(onClick = { tries++ }) { Text("Try again") } }
                    else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
internal fun ModelList(models: List<AiModel>, current: String?, onPick: (AiModel) -> Unit) {
    var query by remember { mutableStateOf("") }
    val sections = remember(models, query) { modelSections(models, query) }
    Column {
        SearchField(query, { query = it }, "Search ${models.size} models", Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize()) {
            if (sections.isEmpty()) item { Text("No model matches that.", Modifier.padding(16.dp)) }
            sections.forEach { (title, list) ->
                item(key = title) { Text(title, Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall) }
                items(list, key = { "$title|${it.id}" }) { m ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { onPick(m) }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.priceLabel, style = MaterialTheme.typography.bodySmall)
                        }
                        if (m.id == current) Icon(Icons.Rounded.Check, "Chosen", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
