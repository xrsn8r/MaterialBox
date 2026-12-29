package app.materialbox.data.ai

import app.materialbox.data.get
import app.materialbox.common.attempt
import app.materialbox.data.ContentRepository
import app.materialbox.data.LibraryRepository
import app.materialbox.data.PrefStore
import app.materialbox.data.booleanKey
import app.materialbox.data.model.MediaItem
import app.materialbox.data.set
import app.materialbox.data.stringKey
import app.materialbox.data.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException

/**
 * Suggestions from a model of the user's choice, through their own OpenRouter account. Nothing is
 * sent until there is both a key and a model. The key, model and
 * suggestions sync through the user's own server; backups only hold the key when API keys are included.
 */
class SuggestionsRepository(
    private val store: PrefStore,
    private val client: OpenRouterClient,
    private val content: ContentRepository,
    private val library: LibraryRepository,
    private val dir: File,
    private val json: Json,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val keyPref = stringKey(KEY_PREF)
    private val modelPref = stringKey("openrouter_model")
    private val homePref = booleanKey("ai_on_home")
    private val autoPref = booleanKey("ai_auto_refresh")
    private val savedPref = stringKey("ai_suggestions")
    private val profilePref = stringKey("sync_profile")

    /** Each profile has its own suggestions. */
    @Serializable
    data class Saved(
        val rows: List<PickRow> = emptyList(),
        val at: Long = 0,
        val modelName: String = "",
        val cost: Double? = null,
        val fingerprint: Int = 0,
        val declined: List<MediaItem> = emptyList(),
    )

    sealed interface Status {
        data object Idle : Status
        data object Working : Status
        data class Failed(val message: String) : Status
    }

    val key: Flow<String> = store.value(keyPref).map { it.orEmpty() }
    val model: Flow<AiModel?> = store.value(modelPref).map { raw ->
        raw?.let { runCatching { json.decodeFromString(AiModel.serializer(), it) }.getOrNull() }
    }
    val ready: Flow<Boolean> = combine(key, model) { k, m -> k.isNotBlank() && m != null }
    val onHome: Flow<Boolean> = store.value(homePref).map { it ?: true }
    val autoRefresh: Flow<Boolean> = store.value(autoPref).map { it ?: true }

    /** The current profile's suggestions; null until they've been read. They sync, so one refresh serves every device. */
    val saved: StateFlow<Saved?> = store.value(savedPref).map { decode(it) }.stateIn(scope, SharingStarted.Lazily, null)

    init {
        // 1.15.0 kept each profile's suggestions in a file on the phone.
        scope.launch { store.value(profilePref).collect(::adoptFile) }
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status
    private var lastFailure = 0L

    /** Saves the key once OpenRouter accepts it (blank removes it, on every device). Throws with the reason if not. */
    suspend fun saveKey(key: String) {
        val k = key.trim()
        if (k.isNotEmpty()) client.checkKey(k)
        store.edit { it[keyPref] = k }
        _status.value = Status.Idle
    }

    suspend fun models(): List<AiModel> = client.models()

    suspend fun setModel(model: AiModel) {
        store.edit { it[modelPref] = json.encodeToString(AiModel.serializer(), model) }
        _status.value = Status.Idle
        lastFailure = 0
    }

    suspend fun setOnHome(on: Boolean) = store.edit { it[homePref] = on }
    suspend fun setAutoRefresh(on: Boolean) = store.edit { it[autoPref] = on }

    /** Gets a new set in the background; does nothing while one is already on its way. */
    @Synchronized
    fun refresh() {
        if (_status.value is Status.Working) return
        _status.value = Status.Working
        scope.launch {
            _status.value = try {
                generate()
                Status.Idle
            } catch (e: CancellationException) {
                _status.value = Status.Idle
                throw e
            } catch (e: Exception) {
                lastFailure = now()
                Status.Failed(reason(e))
            }
        }
    }

    /** For when Home is showing: refreshes at most once a day, and only if there's something new to go on. */
    suspend fun refreshIfDue() {
        if (!ready.first() || !onHome.first() || now() - lastFailure < RETRY_AFTER) return
        val taste = taste()
        if (!taste.enough) return
        val last = stored()
        val due = last.at == 0L || (autoRefresh.first() && now() - last.at >= DAY && taste.fingerprint != last.fingerprint)
        if (due) refresh()
    }

    /** Titles for something described in the user's own words. */
    suspend fun ask(question: String): List<Pick> {
        val taste = taste()
        val (rows, _) = query(SuggestionPrompt.ASK_SYSTEM, SuggestionPrompt.ask(question, taste, now()), taste)
        return rows.flatMap { it.picks }.distinctBy { it.item.id }
    }

    /** "Not interested": gone from the list, and the model is told next time. */
    suspend fun decline(item: MediaItem) = change { s ->
        s.copy(
            rows = s.rows.map { r -> r.copy(picks = r.picks.filterNot { it.item.id == item.id }) }.filter { it.picks.isNotEmpty() },
            declined = (s.declined.filterNot { it.id == item.id } + MediaItem(item.id, item.type, item.kind, item.title, year = item.year)).takeLast(MAX_DECLINED),
        )
    }

    fun reason(e: Throwable): String = when (e) {
        is AiException -> e.message!!
        is IOException -> "Couldn't reach OpenRouter or your addons. Check your connection."
        else -> "Something went wrong. Try again."
    }

    private suspend fun generate() {
        val profile = profile()
        val taste = taste()
        if (!taste.enough) throw AiException("Watch or save a few titles first, so there's something to go on.")
        val model = model.first()
        val (rows, cost) = query(SuggestionPrompt.HOME_SYSTEM, SuggestionPrompt.home(taste, now()), taste)
        val seen = mutableSetOf<String>()
        val shown = rows.map { r -> r.copy(picks = r.picks.filter { seen.add(it.item.id) }) }.filter { it.picks.size >= MIN_ROW }
            .mapIndexed { i, r -> if (i == 0) r.copy(heading = "For you") else r.copy(heading = r.heading.trim().take(40).ifEmpty { "More for you" }) }
        if (shown.isEmpty()) throw AiException("Your addons didn't have enough of the suggested titles. Try again, or choose another model.")
        // Another profile may have been opened meanwhile; these aren't theirs.
        if (profile() == profile) change { it.copy(rows = shown, at = now(), modelName = model?.name.orEmpty(), cost = cost, fingerprint = taste.fingerprint) }
    }

    private suspend fun query(system: String, user: String, taste: Taste): Pair<List<PickRow>, Double?> {
        val key = key.first().ifBlank { throw AiException("Add your OpenRouter key in Settings first.") }
        val model = upToDate(model.first() ?: throw AiException("Choose a model in Settings first."))
        val answer = client.ask(key, model, system, user, SuggestionPrompt.schema)
        val known = taste.known.map { TitleMatch.normalize(it.title) }.toSet()
        val ids = taste.known.map { it.id }.toSet()
        // A few lookups at a time, so an addon isn't flooded.
        val gate = Semaphore(LOOKUPS)
        val rows = coroutineScope {
            SuggestionPrompt.parse(answer.text, json).take(4).map { row ->
                async {
                    val picks = row.picks.take(MAX_PICKS).filterNot { TitleMatch.isKnown(it, known) }.map { raw ->
                        async { gate.withPermit { content.find(raw) }?.let { Pick(it.copy(description = null), raw.reason.trim().take(160)) } }
                    }.awaitAll().filterNotNull().filter { it.item.id !in ids }.distinctBy { it.item.id }
                    PickRow(row.heading, picks)
                }
            }.awaitAll()
        }
        return rows to answer.cost
    }

    /** A model chosen in an older version lacks facts needed to ask it properly; looks them up once. */
    private suspend fun upToDate(model: AiModel): AiModel {
        if (model.maxAnswer != null) return model
        val found = attempt { client.models() }.getOrNull()?.firstOrNull { it.id == model.id } ?: return model
        store.edit { it[modelPref] = json.encodeToString(AiModel.serializer(), found) }
        return found
    }

    private suspend fun taste() = Taste(library.log.first(), library.watchlist.first(), library.continueHidden.first(), stored().declined)

    private suspend fun stored(): Saved = decode(store.value(savedPref).first())

    private suspend fun profile(): String? = store.value(profilePref).first()

    private fun decode(raw: String?): Saved = raw?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: Saved()

    /** What's stored, kept under the sync server's limit for one value. */
    private fun encode(s: Saved): String {
        var fit = s
        while (true) {
            val text = json.encodeToString(Saved.serializer(), fit)
            if (JsonPrimitive(text).toString().length <= MAX_STORED || fit.rows.isEmpty()) return text
            fit = if (fit.declined.size > 20) fit.copy(declined = fit.declined.drop(20)) else fit.copy(rows = fit.rows.dropLast(1))
        }
    }

    private suspend fun change(block: (Saved) -> Saved) = store.edit { it[savedPref] = encode(block(decode(it[savedPref]))) }

    private suspend fun adoptFile(profile: String?) = withContext(Dispatchers.IO) {
        val file = File(dir, "suggestions_${(profile ?: "local").filter { it.isLetterOrDigit() || it == '-' }}.json")
        val old = runCatching { file.readText() }.getOrNull() ?: return@withContext
        val read = decode(old)
        if (read.at > 0) store.edit { if (it[savedPref] == null) it[savedPref] = encode(read) }
        file.delete()
    }

    companion object {
        const val KEY_PREF = "openrouter_key"
        const val ABOUT = "Get suggestions from an AI model you choose, through your own OpenRouter account. They're based on what " +
            "you've watched and saved, and only titles your addons have are shown."
        const val PRIVACY = "Each refresh and each question sends the titles you've watched, saved and turned down to OpenRouter and the " +
            "model's provider. Your name, profiles and addons aren't sent. Every profile uses this key. With a MaterialBox account, the key, " +
            "model and suggestions sync to your other devices through your own server."
        const val KEYS_URL = "https://openrouter.ai/settings/keys"
        private const val MAX_STORED = 56_000
        private const val DAY = 24 * 60 * 60 * 1000L
        private const val RETRY_AFTER = 60 * 60 * 1000L
        private const val LOOKUPS = 4
        private const val MAX_PICKS = 14
        private const val MIN_ROW = 3
        private const val MAX_DECLINED = 100
    }
}
