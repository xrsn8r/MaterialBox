package app.materialbox.tv

import androidx.compose.ui.unit.sp
import app.materialbox.data.sync.SyncManager
import app.materialbox.data.sync.SignInCode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.BuildConfig
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import app.materialbox.update.UpdateState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------- Search ----------

@Composable
fun TvSearch(onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<HomeRow>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val recent by container.settings.recentSearches.collectAsStateWithLifecycle(initialValue = emptyList())
    // No automatic focus on the box: that would pop up the keyboard. Select it and press OK to type.
    // Searches a moment after typing stops: the TV keyboard is slow, so this avoids a search per letter.
    LaunchedEffect(query) {
        if (query.isBlank()) { results = null; return@LaunchedEffect }
        delay(700)
        error = null
        runCatching { container.content.search(query.trim()) }
            .onSuccess { results = it; container.settings.addRecentSearch(query.trim()) }
            .onFailure { error = it.message ?: "Search failed" }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp)) {
        item {
            OutlinedTextField(
                query, { query = it },
                placeholder = { Text("Search movies, shows and anime") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.padding(horizontal = TvSideMargin).width(560.dp),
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

// ---------- Settings ----------

@Composable
fun TvSettings() {
    val container = LocalAppContainer.current
    val account by container.sync.state.collectAsStateWithLifecycle()
    val engines by container.settings.engines.collectAsStateWithLifecycle(initialValue = emptyMap())
    val autoplay by container.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val skipMode by container.settings.skipMode.collectAsStateWithLifecycle(initialValue = SkipMode.BUTTON)
    val addons by container.addons.addons.collectAsStateWithLifecycle(initialValue = emptyList())
    val update by container.updates.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = TvSideMargin, end = TvSideMargin, top = 16.dp, bottom = 60.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

        Section("Account") {
            if (account.signedIn) {
                Line("Signed in to ${account.server?.removePrefix("https://")}", "Profile: ${account.profileName ?: "—"}")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Sync now") { container.sync.requestSync() }
                    TvButton("Switch profile") { app.materialbox.ui.ProfilePickerTrigger.request() }
                    TvButton("Sign out") { scope.launch { container.sync.signOut() } }
                }
            } else {
                SignInForm()
            }
        }

        if (account.signedIn) Section("Watch Together") { TvWatchTogether() }

        Section("Addons") {
            if (addons.isEmpty()) Line("No addons", "Addons come from your profile once you sign in. Manage them on your server's web page.")
            else addons.forEach { Line(it.manifest.name, it.manifestUrl.substringAfter("://").substringBefore('/')) }
        }

        Section("Playback") {
            for (kind in listOf(MediaKind.ANIME, MediaKind.SERIES, MediaKind.MOVIE)) {
                val engine = engines[kind] ?: container.settings.defaultEngine(kind)
                val label = when (kind) { MediaKind.ANIME -> "Anime player"; MediaKind.SERIES -> "Shows player"; MediaKind.MOVIE -> "Movies player" }
                Choice(label, PlayerEngine.entries.map { it.label }, PlayerEngine.entries.indexOf(engine)) { i ->
                    scope.launch { container.settings.setEngine(kind, PlayerEngine.entries[i]) }
                }
            }
            Choice("Autoplay next episode", listOf("On", "Off"), if (autoplay) 0 else 1) { i -> scope.launch { container.settings.setAutoplayNext(i == 0) } }
            Choice("Skip openings (anime)", SkipMode.entries.map { it.label }, SkipMode.entries.indexOf(skipMode)) { i ->
                scope.launch { container.settings.setSkipMode(SkipMode.entries[i]) }
            }
            val langs by container.settings.defaultLanguages.collectAsStateWithLifecycle(initialValue = app.materialbox.player.DefaultLanguages())
            val lo = app.materialbox.player.LanguageOptions
            Choice("Anime audio", lo.audio.map(lo::name), lo.audio.indexOf(langs.animeAudio).coerceAtLeast(0)) { i ->
                scope.launch { container.settings.setDefaultLanguages(langs.copy(animeAudio = lo.audio[i])) }
            }
            Choice("Anime subtitles", lo.subtitles.map(lo::name), lo.subtitles.indexOf(langs.animeSubs).coerceAtLeast(0)) { i ->
                scope.launch { container.settings.setDefaultLanguages(langs.copy(animeSubs = lo.subtitles[i])) }
            }
            Choice("Shows & movies audio", lo.audio.map(lo::name), lo.audio.indexOf(langs.otherAudio).coerceAtLeast(0)) { i ->
                scope.launch { container.settings.setDefaultLanguages(langs.copy(otherAudio = lo.audio[i])) }
            }
            Choice("Shows & movies subtitles", lo.subtitles.map(lo::name), lo.subtitles.indexOf(langs.otherSubs).coerceAtLeast(0)) { i ->
                scope.launch { container.settings.setDefaultLanguages(langs.copy(otherSubs = lo.subtitles[i])) }
            }
        }

        Section("Updates") {
            val text = when (val u = update) {
                is UpdateState.Checking -> "Checking…"
                is UpdateState.UpToDate -> "You're up to date"
                is UpdateState.Available -> "Version ${u.info.version} is available"
                is UpdateState.Downloading -> "Downloading… ${(u.progress * 100).toInt()}%"
                is UpdateState.NeedsPermission -> "Allow MaterialBox to install apps, then come back"
                is UpdateState.Installing -> "Installing…"
                is UpdateState.Failed -> u.message
                else -> "Version ${BuildConfig.VERSION_NAME}"
            }
            Line(text, null)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val u = update
                // One button whose label changes, so focus stays on it when an update turns up.
                TvButton(
                    if (u is UpdateState.Available) "Install ${u.info.version}" else "Check for updates",
                    primary = u is UpdateState.Available,
                ) {
                    if (u is UpdateState.Available) container.updates.install(u.info) else container.updates.check(manual = true)
                }
            }
        }
        Line("MaterialBox ${BuildConfig.VERSION_NAME} for TV", null)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
private fun Line(title: String, subtitle: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A label with segmented options; the selected one is filled. */
@Composable
private fun Choice(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(260.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            options.forEachIndexed { i, o -> TvButton(o, primary = i == selected) { onSelect(i) } }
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
        while (true) {
            delay(c.intervalMs)
            val result = runCatching { sync.pollCodeSignIn(c) }
            result.onFailure { if (it.message == SyncManager.CODE_EXPIRED) { error = it.message; code = null; return@LaunchedEffect } }
            if (result.getOrNull() != null) { code = null; onDone(); return@LaunchedEffect }
        }
    }
    fun getCode() {
        if (busy || server.isBlank()) return
        busy = true
        error = null
        scope.launch {
            runCatching { sync.startCodeSignIn(server) }
                .onSuccess { code = it }
                .onFailure { error = it.message ?: "Couldn't reach the server" }
            busy = false
        }
    }
    code?.let { c ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("On your phone, open Settings → Accounts → Sign in a device and enter:", style = MaterialTheme.typography.bodyLarge)
            Text(
                c.code, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold,
                letterSpacing = 6.sp, color = MaterialTheme.colorScheme.primary,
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
            runCatching { sync.signIn(server, password) }
                .onSuccess { password = ""; onDone() }
                .onFailure { error = it.message ?: "Couldn't sign in" }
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
            Text("Welcome to MaterialBox", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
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

/** Start or join a Watch Together room from the TV. The phone remote can join with the code shown. */
@Composable
private fun TvWatchTogether() {
    val live = LocalAppContainer.current.live
    val room by live.room.collectAsStateWithLifecycle()
    val status by live.status.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { live.errors.collect { error = it } }
    LaunchedEffect(room != null) { if (room != null) live.retain("room") else live.release("room") }
    LaunchedEffect(room?.code) {
        if (room != null && app.materialbox.player.PlaybackLauncher.activePlayers == 0) {
            live.sendRoom(app.materialbox.data.live.RoomMessage("hello", sentAt = System.currentTimeMillis()))
        }
    }
    val r = room
    when {
        status == app.materialbox.data.live.LiveStatus.UNSUPPORTED ->
            Line("Your sync server needs updating", "On the VPS: git pull, then docker compose up -d --build.")
        r == null -> {
            Line("Watch in step with other devices", "Play, pause and seeking stay matched. Each device plays through its own addons.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton("Start a room", primary = true) { error = null; live.createRoom() }
                OutlinedTextField(
                    code, { v -> code = v.uppercase().filter { it.isLetterOrDigit() }.take(6) },
                    label = { Text("Room code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (code.length == 6) { error = null; live.joinRoom(code) } }),
                    modifier = Modifier.width(240.dp),
                )
                TvButton("Join") { if (code.length == 6) { error = null; live.joinRoom(code) } }
            }
        }
        else -> {
            Text("Room ${r.code.chunked(3).joinToString(" ")}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Line("In the room", r.members.joinToString { it.name })
            TvButton("Leave room") { live.leaveRoom() }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
