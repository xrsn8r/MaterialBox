package app.materialbox.tv

import app.materialbox.ui.LocalPageLight
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.UiState
import app.materialbox.ui.screens.HomeViewModel
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.rememberTmdbArt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign

/** What the hero shows: the focused title, with optional extra line (e.g. the episode) and a note in place of the description. */
data class TvFeature(val item: MediaItem, val subtitle: String? = null, val note: String? = null)

@Composable
fun TvHome(onOpen: (MediaItem) -> Unit, onPlay: (PlaybackRequest) -> Unit) {
    val light = LocalPageLight.current
    val container = LocalAppContainer.current
    val vm = viewModel { HomeViewModel(container) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val hiddenContinue by container.library.continueHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val order by vm.rowOrder.collectAsStateWithLifecycle()
    val hidden by vm.rowsHidden.collectAsStateWithLifecycle()
    val needsAddon by vm.needsAddon.collectAsStateWithLifecycle()

    val continueWatching = remember(history, hiddenContinue) {
        history.filter { it.progress <= 0.95f && it.item.id !in hiddenContinue }.take(20) // anything started, like the phone
    }
    // AI suggestions, under Continue watching like on the phone.
    val suggestions = container.suggestions
    val aiReady by suggestions.ready.collectAsStateWithLifecycle(initialValue = false)
    val aiOnHome by suggestions.onHome.collectAsStateWithLifecycle(initialValue = false)
    val aiSaved by suggestions.saved.collectAsStateWithLifecycle()
    val aiRows = if (aiReady && aiOnHome) aiSaved?.rows.orEmpty() else emptyList()
    if (aiReady && aiOnHome) LifecycleStartEffect(Unit) {
        val check = lifecycleScope.launch { delay(8_000); suggestions.refreshIfDue() }
        onStopOrDispose { check.cancel() }
    }
    val catalogRows = when (val s = rows) {
        is UiState.Ready -> {
            val byKey = s.data.associateBy { it.key }
            val ordered = order.mapNotNull { byKey[it] } + s.data.filter { it.key !in order }
            ordered.filter { it.key !in hidden && it.items.isNotEmpty() }
        }
        else -> emptyList()
    }

    // The colour follows focus at once. The text waits a moment, so scrolling quickly doesn't load every logo.
    var focused by remember { mutableStateOf<TvFeature?>(null) }
    var shown by remember { mutableStateOf<TvFeature?>(null) }
    LaunchedEffect(focused) {
        focused?.let { light?.item = it.item }
        delay(if (shown == null) 0 else 150)
        shown = focused
    }
    LaunchedEffect(continueWatching.firstOrNull(), catalogRows.firstOrNull()) {
        if (focused == null) {
            focused = continueWatching.firstOrNull()?.let { TvFeature(it.item, it.episodeLabel) }
                ?: catalogRows.firstOrNull()?.items?.firstOrNull()?.let { TvFeature(it) }
        }
    }

    // The app opens on the first title to continue, or the first of the catalogs when there's none.
    val place = LocalTvPlace.current
    LaunchedEffect(place, continueWatching.firstOrNull()?.item?.id, catalogRows.firstOrNull()?.key) {
        if (place?.settling != true) return@LaunchedEffect
        val first = continueWatching.firstOrNull()
        if (first != null) place.startAt(TvPlace.id(CONTINUE, first.item.id))
        else if (container.library.history.first().none { it.progress <= 0.95f && it.item.id !in container.library.continueHidden.first() }) {
            catalogRows.firstOrNull()?.let { place.startAt(TvPlace.id(it.title, it.items.first().id)) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            needsAddon && continueWatching.isEmpty() -> TvMessage(
                "No addons yet",
                "Sign in under Settings to get your profile's addons, or add them on your server's web page.",
            )
            rows is UiState.Loading && catalogRows.isEmpty() && continueWatching.isEmpty() -> TvMessage("Loading…")
            rows is UiState.Error && catalogRows.isEmpty() && continueWatching.isEmpty() ->
                TvMessage("Couldn't load Home", (rows as UiState.Error).message)
            else -> Column(Modifier.fillMaxSize()) {
                TvHeroText(shown, Modifier.height(HeroHeight))
                val listState = rememberLazyListState()
                val scope = rememberCoroutineScope()
                // Rows load at different times, and the list would stay on whichever came first, leaving later
                // ones out of sight above it. Until you press something here, stay at the top
                // (focus alone doesn't count: Android gives it to the first poster by itself).
                var moved by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(moved) {
                    if (!moved) snapshotFlow { listState.firstVisibleItemIndex }.collect { if (it > 0) listState.requestScrollToItem(0) }
                }
                // Rows move only when a row gains focus (it scrolls to the top), never by the small
                // "bring into view" nudges focus makes, which left the row above half cut off. The
                // bottom padding lets even the last row reach the top.
                BoxWithConstraints(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides NoVerticalNudge) {
                LazyColumn(
                    Modifier.fillMaxSize().onPreviewKeyEvent { moved = true; false },
                    state = listState,
                    contentPadding = PaddingValues(bottom = (maxHeight - 250.dp).coerceAtLeast(120.dp)),
                ) {
                    if (continueWatching.isNotEmpty()) {
                        item(key = "continue") {
                            TvRow(CONTINUE, continueWatching, key = { it.item.id },
                                onRowFocus = { scope.launch { listState.animateScrollToItem(0) } }) { entry ->
                                // Opens the title, whose first button is Resume.
                                TvContinueCard(entry, onFocus = { focused = TvFeature(entry.item, entry.episodeLabel) }) { onOpen(entry.item) }
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                    val first = if (continueWatching.isNotEmpty()) 1 else 0
                    itemsIndexed(aiRows, key = { i, _ -> "ai:$i" }) { i, row ->
                        TvRow(row.heading, row.picks, key = { it.item.id },
                            onRowFocus = { scope.launch { listState.animateScrollToItem(i + first) } }) { pick ->
                            TvPosterCard(pick.item, onFocus = { focused = TvFeature(pick.item, note = pick.reason.ifBlank { null }) }, onClick = { onOpen(pick.item) })
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    val offset = first + aiRows.size
                    itemsIndexed(catalogRows, key = { _, r -> r.key }) { i, row ->
                        TvRow(row.title, row.items, key = { it.id },
                            onRowFocus = { scope.launch { listState.animateScrollToItem(i + offset) } }) { item ->
                            TvPosterCard(item, onFocus = { focused = TvFeature(item) }, onClick = { onOpen(item) })
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }
                }
                }
            }
        }
    }
}

private const val CONTINUE = "Continue watching"
internal val HeroHeight = 244.dp

/** Lets the list ignore focus scroll requests; TvRow restores normal scrolling for its own row. */
@OptIn(ExperimentalFoundationApi::class)
private val NoVerticalNudge = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

@Composable
private fun TvHeroText(feature: TvFeature?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = TvSideMargin, top = TvTopMargin)) {
        val item = feature?.item ?: return@Column
        // Stylized title: the addon's logo, else TMDB's, else text.
        val art = rememberTmdbArt(item)
        TitleLogo(
            item, item.logo ?: art?.logo,
            maxHeight = 100.dp,
            textStyle = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Start,
            alignment = Alignment.CenterStart,
            modifier = Modifier.width(400.dp),
        )
        val meta = listOfNotNull(feature.subtitle, item.year, item.genres.take(3).joinToString(" · ").ifBlank { null })
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            val glow = LocalPageLight.current?.tones?.glow ?: MaterialTheme.colorScheme.primary
            Text(
                buildAnnotatedString {
                    meta.forEachIndexed { i, part ->
                        if (i > 0) append("  •  ")
                        // Where you are in the show stands out.
                        if (part == feature.subtitle) withStyle(SpanStyle(glow)) { append(part) } else append(part)
                    }
                },
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            )
        }
        (feature.note ?: item.description)?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(440.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f))
        }
    }
}
