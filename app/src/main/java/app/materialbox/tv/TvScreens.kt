package app.materialbox.tv

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import app.materialbox.data.sync.SyncException
import app.materialbox.ui.PASSKEY_WHY
import app.materialbox.ui.ProfilePickerTrigger
import app.materialbox.data.attempt
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import app.materialbox.ui.components.UiState
import app.materialbox.data.ai.Pick
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.ui.unit.sp
import app.materialbox.data.sync.SignInCode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.materialbox.data.live.LiveStatus
import app.materialbox.data.live.RoomMessage
import app.materialbox.player.PlaybackLauncher

// ---------- Search ----------

@Composable
fun TvSearch(onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<HomeRow>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val recent by container.settings.recentSearches.collectAsStateWithLifecycle(initialValue = emptyList())
    // No automatic focus on the box: that would pop up the keyboard. Select it and press OK to type.
    val focus = LocalFocusManager.current
    val suggestions = container.suggestions
    val canAsk by suggestions.ready.collectAsStateWithLifecycle(initialValue = false)
    var answer by remember { mutableStateOf<UiState<List<Pick>>?>(null) }
    var asking by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    fun ask() {
        asking?.cancel()
        answer = UiState.Loading
        asking = scope.launch {
            answer = try { UiState.Ready(suggestions.ask(query.trim())) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { UiState.Error(suggestions.reason(e)) }
        }
    }
    if (answer != null) BackHandler { asking?.cancel(); answer = null }
    // Searches a moment after typing stops: the TV keyboard is slow, so this avoids a search per letter.
    LaunchedEffect(query) {
        asking?.cancel()
        answer = null
        if (query.isBlank()) { results = null; return@LaunchedEffect }
        delay(700)
        error = null
        attempt { container.content.search(query.trim()) }
            .onSuccess { results = it; container.settings.addRecentSearch(query.trim()) }
            .onFailure { error = it.message ?: "Search failed" }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp)) {
        item {
            Text("Search", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = TvSideMargin, bottom = 12.dp))
            TextField(
                query, { query = it },
                placeholder = { Text(if (canAsk) "Titles, or what you're in the mood for" else "Movies, shows and anime") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // Down always leaves the box; some remotes would only move the text cursor.
                modifier = Modifier.padding(horizontal = TvSideMargin).width(560.dp).onPreviewKeyEvent {
                    it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown && focus.moveFocus(FocusDirection.Down)
                },
            )
            Spacer(Modifier.height(20.dp))
        }
        if (query.isBlank() && recent.isNotEmpty()) {
            item {
                TvRow("Recent searches", recent, key = { it }) { q ->
                    TvButton(q) { query = q }
                }
            }
        }
        // Stays put (only its label changes), so focus isn't lost while the answer is on its way.
        if (canAsk && query.trim().length >= 3) item(key = "ask") {
            val label = when (answer) { UiState.Loading -> "Finding titles that fit…"; null -> "Ask AI for “${query.trim()}”"; else -> "Ask again" }
            Row(Modifier.padding(start = TvSideMargin, bottom = 20.dp)) { TvButton(label, Icons.Rounded.AutoAwesome) { if (answer != UiState.Loading) ask() } }
        }
        when (val a = answer) {
            is UiState.Error -> item { Text(a.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = TvSideMargin)) }
            is UiState.Ready -> {
                if (a.data.isEmpty()) item { Text("Your addons don't have the titles the model suggested. Try describing it another way.", modifier = Modifier.padding(horizontal = TvSideMargin)) }
                items(a.data, key = { "pick:${it.item.id}" }) { p ->
                    Box(Modifier.padding(horizontal = TvSideMargin, vertical = 6.dp)) { TvPickCard(p) { onOpen(p.item) } }
                }
            }
            else -> Unit
        }
        if (answer != null) return@LazyColumn
        error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = TvSideMargin)) } }
        results?.let { rows ->
            if (rows.all { it.items.isEmpty() }) item { Text("Nothing found for \"$query\"", modifier = Modifier.padding(horizontal = TvSideMargin)) }
            items(rows.filter { it.items.isNotEmpty() }, key = { it.key }) { row ->
                TvRow(row.title, row.items, key = { it.id }) { item -> TvPosterCard(item, onFocus = {}, onClick = { onOpen(item) }) }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

// ---------- Library ----------

@Composable
fun TvLibrary(onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val history by container.library.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val hidden by container.library.continueHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(initialValue = emptyList())
    val continueWatching = history.filter { it.progress <= 0.95f && it.item.id !in hidden }
    if (continueWatching.isEmpty() && watchlist.isEmpty()) {
        TvMessage("Your library is empty", "Titles you watch and add to your watchlist show up here.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp)) {
        if (continueWatching.isNotEmpty()) item {
            TvRow("Continue watching", continueWatching, key = { it.item.id }) { e -> TvContinueCard(e, onFocus = {}, onClick = { onOpen(e.item) }) }
            Spacer(Modifier.height(24.dp))
        }
        for (kind in listOf(MediaKind.ANIME, MediaKind.SERIES, MediaKind.MOVIE)) {
            val list = watchlist.filter { it.kind == kind }
            if (list.isEmpty()) continue
            val title = when (kind) { MediaKind.ANIME -> "Watchlist · Anime"; MediaKind.SERIES -> "Watchlist · Shows"; MediaKind.MOVIE -> "Watchlist · Movies" }
            item(key = kind.name) {
                TvRow(title, list, key = { it.id }) { item -> TvPosterCard(item, onFocus = {}, onClick = { onOpen(item) }) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ---------- Sign in ----------

@Composable
fun SignInForm(onDone: () -> Unit = {}) {
    val sync = LocalAppContainer.current.sync
    val state by sync.state.collectAsStateWithLifecycle()
    var server by rememberSaveable { mutableStateOf(state.server?.removePrefix("https://") ?: "") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val passwordFocus = remember { FocusRequester() }
    // Signing in with a code (approved on the phone) is the default: no password typing on a remote.
    var usePassword by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf<SignInCode?>(null) }
    LaunchedEffect(code) {
        val c = code ?: return@LaunchedEffect
        val result = attempt { sync.awaitCodeSignIn(c) }
        code = null
        result.fold({ onDone() }, { error = it.message })
    }
    fun getCode() {
        if (busy || server.isBlank()) return
        busy = true
        error = null
        scope.launch {
            attempt { sync.startCodeSignIn(server) }
                .onSuccess { code = it }
                .onFailure { error = it.message ?: "Couldn't reach the server" }
            busy = false
        }
    }
    code?.let { c ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("On your phone, open Settings → Accounts → Sign in a device and enter:", style = MaterialTheme.typography.bodyLarge)
            Text(
                c.code, style = MaterialTheme.typography.displayMedium,
                letterSpacing = 6.sp,
            )
            Text(
                "You can also enter it on your server's web page. Waiting for approval…",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TvButton("Cancel") { code = null }
        }
        return
    }
    fun submit() {
        if (busy || server.isBlank() || password.isBlank()) return
        busy = true
        error = null
        scope.launch {
            attempt { sync.signIn(server, password) }
                .onSuccess { password = ""; onDone() }
                .onFailure { error = it.message ?: "Couldn't sign in"; if ((it as? SyncException)?.code == 403) usePassword = false }
            busy = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            server, { server = it.trim() },
            label = { Text("Server") },
            placeholder = { Text("sync.example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { if (usePassword) runCatching { passwordFocus.requestFocus() } else getCode() }),
            modifier = Modifier.width(460.dp),
        )
        if (!usePassword) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(if (busy) "Getting a code…" else "Sign in with a code", primary = true) { getCode() }
                TvButton("Use password") { error = null; usePassword = true }
            }
            return@Column
        }
        OutlinedTextField(
            password, { password = it },
            label = { Text("Account password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.width(460.dp).focusRequester(passwordFocus),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(if (busy) "Signing in…" else "Sign in", primary = true) { submit() }
            TvButton("Use a code instead") { error = null; usePassword = false }
        }
    }
}

/** First launch with nothing set up: sign in to get profiles, addons and progress from the server. */
@Composable
fun TvWelcome(onSkip: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Welcome to MaterialBox", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Sign in to your MaterialBox server to bring your profiles, addons, watchlist and progress to this TV.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            SignInForm()
            Spacer(Modifier.height(6.dp))
            TvButton("Not now") { onSkip() }
        }
    }
}

/** Once a week until the account has a passkey: says where to set one up, as a TV can't open the page. */
@Composable
internal fun TvPasskeyNotice() {
    val container = LocalAppContainer.current
    val ask by container.sync.askForPasskey.collectAsStateWithLifecycle(initialValue = false)
    val news by container.updates.whatsNew.collectAsStateWithLifecycle()
    val server = container.sync.state.collectAsStateWithLifecycle().value.server ?: return
    if (!ask || news != null || ProfilePickerTrigger.showing) return
    TvPasskeyDialog(server) { container.appScope.launch { container.sync.askForPasskeyLater() } }
}

@Composable
internal fun TvPasskeyDialog(server: String, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.width(520.dp).padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Switch to a passkey", style = MaterialTheme.typography.headlineSmall)
                Text(PASSKEY_WHY, style = MaterialTheme.typography.bodyLarge)
                Text("On your phone or computer, open", style = MaterialTheme.typography.bodyLarge)
                Text(server.removePrefix("https://"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text("This TV stays signed in.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TvButton("Got it", modifier = Modifier.focusRequester(focus), primary = true) { onClose() }
            }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** Start or join a Watch Together room from the TV. The phone remote can join with the code shown. */
@Composable
internal fun TvWatchTogether() {
    val live = LocalAppContainer.current.live
    val room by live.room.collectAsStateWithLifecycle()
    val status by live.status.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { live.errors.collect { error = it } }
    LaunchedEffect(room != null) { if (room != null) live.retain("room") else live.release("room") }
    LaunchedEffect(room?.code) {
        if (room != null && PlaybackLauncher.activePlayers == 0) {
            live.sendRoom(RoomMessage("hello", sentAt = System.currentTimeMillis()))
        }
    }
    val r = room
    when {
        status == LiveStatus.UNSUPPORTED ->
            Line("Your sync server needs updating", "On the VPS, run update.sh in its server folder.")
        r == null -> {
            Line("Watch in step with other devices", "Play, pause and seeking stay matched. Each device plays through its own addons.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton("Start a room", primary = true) { error = null; live.createRoom() }
                OutlinedTextField(
                    code, { v -> code = v.uppercase().filter { it.isLetterOrDigit() }.take(6) },
                    label = { Text("Room code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (code.length == 6) { error = null; live.joinRoom(code) } }),
                    modifier = Modifier.width(240.dp),
                )
                TvButton("Join") { if (code.length == 6) { error = null; live.joinRoom(code) } }
            }
        }
        else -> {
            Text("Room ${r.code.chunked(3).joinToString(" ")}", style = MaterialTheme.typography.displaySmall)
            Line("In the room", r.members.joinToString { it.name })
            TvButton("Leave room") { live.leaveRoom() }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
