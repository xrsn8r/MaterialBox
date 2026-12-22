package app.materialbox.tv

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.UiState
import app.materialbox.ui.screens.HomeViewModel
import coil3.compose.AsyncImage
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.rememberTmdbArt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.text.style.TextAlign

/** What the hero shows: the focused title, with optional extra line (e.g. the episode) and a note in place of the description. */
data class TvFeature(val item: MediaItem, val subtitle: String? = null, val note: String? = null)

@Composable
fun TvHome(onOpen: (MediaItem) -> Unit, onPlay: (PlaybackRequest) -> Unit) {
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

    // The hero follows focus, but waits a moment so scrolling quickly doesn't load every backdrop.
    var focused by remember { mutableStateOf<TvFeature?>(null) }
    var shown by remember { mutableStateOf<TvFeature?>(null) }
    LaunchedEffect(focused) {
        delay(if (shown == null) 0 else 350)
        shown = focused
    }
    LaunchedEffect(continueWatching.firstOrNull(), catalogRows.firstOrNull()) {
        if (focused == null) {
            focused = continueWatching.firstOrNull()?.let { TvFeature(it.item, it.episodeLabel) }
                ?: catalogRows.firstOrNull()?.items?.firstOrNull()?.let { TvFeature(it) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        TvBackdrop(shown?.item, artHeight = HeroHeight)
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
                            TvRow("Continue watching", continueWatching, key = { it.item.id },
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

private val HeroHeight = 196.dp

/** Lets the list ignore focus scroll requests; TvRow restores normal scrolling for its own row. */
@OptIn(ExperimentalFoundationApi::class)
private val NoVerticalNudge = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * Backdrop of the focused title across the top right, faded into the background on the left and
 * bottom. Uses TMDB's wide backdrop when there is one (addon backgrounds are sometimes posters).
 */
@Composable
fun TvBackdrop(item: MediaItem?, dim: Float = 0f, artHeight: Dp? = null) {
    val bg = MaterialTheme.colorScheme.background
    val art = item?.let { rememberTmdbArt(it) }
    val url = art?.backdrop ?: item?.background ?: item?.poster
    // With artHeight the artwork stays in that band (Home's hero) and fades out at its bottom edge,
    // so none of it shows behind the rows below.
    val area = if (artHeight != null) Modifier.fillMaxWidth(0.78f).height(artHeight) else Modifier.fillMaxWidth(0.78f).fillMaxHeight(0.8f)
    Box(Modifier.fillMaxSize()) {
        Crossfade(url, animationSpec = tween(400), label = "backdrop", modifier = Modifier.fillMaxSize()) { u ->
            Box(Modifier.fillMaxSize()) {
                if (u != null) {
                    AsyncImage(
                        u, null,
                        contentScale = ContentScale.Crop,
                        alignment = if (artHeight != null) BiasAlignment(0f, -0.3f) else Alignment.TopCenter,
                        modifier = area.align(Alignment.TopEnd),
                        alpha = 1f - dim,
                    )
                    if (artHeight != null) Box(
                        area.align(Alignment.TopEnd)
                            .background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to bg)),
                    )
                    // Soft top edge: the artwork fades in under the tab bar instead of a hard line.
                    Box(
                        area.align(Alignment.TopEnd)
                            .background(Brush.verticalGradient(0f to bg, 0.22f to bg.copy(alpha = 0.55f), 0.42f to Color.Transparent)),
                    )
                }
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to bg, 0.22f to bg, 0.55f to bg.copy(alpha = 0.6f), 0.85f to Color.Transparent),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 0.8f to bg),
            ),
        )
    }
}

@Composable
private fun TvHeroText(feature: TvFeature?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = TvSideMargin, top = 12.dp)) {
        val item = feature?.item ?: return@Column
        // Stylized title: the addon's logo, else TMDB's, else text.
        val art = rememberTmdbArt(item)
        TitleLogo(
            item, item.logo ?: art?.logo,
            maxHeight = 92.dp,
            textStyle = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Start,
            alignment = Alignment.CenterStart,
            modifier = Modifier.width(400.dp),
        )
        val meta = listOfNotNull(feature.subtitle, item.year, item.genres.take(3).joinToString(" · ").ifBlank { null })
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(meta.joinToString("  •  "), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        (feature.note ?: item.description)?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(460.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
