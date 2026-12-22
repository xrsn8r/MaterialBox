package app.materialbox.data

import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.ShowTracks
import app.materialbox.player.TrackChoice
import app.materialbox.player.TrackType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** App appearance: follow the system, or force light or dark. */
enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

enum class PlayerEngine(val label: String) { MPV("mpv"), EXOPLAYER("ExoPlayer") }

/** Everything a player needs from settings when it starts. */
data class PlayerPrefs(
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    val mpvConfig: String = "",
    /** Glow the picture's colours into the black bars around it, like YouTube's ambient mode. */
    val ambient: Boolean = true,
)

/**
 * Settings, the same on every platform: the names and formats here are what syncs between devices
 * (see SyncCodec), so they must not differ from one app to another.
 */
open class SettingsRepository(protected val store: PrefStore) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun <T> decode(serializer: KSerializer<T>, raw: String?): T? =
        raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    protected fun flag(key: PrefKey<Boolean>, default: Boolean): Flow<Boolean> = store.value(key).map { it ?: default }
    protected fun text(key: PrefKey<String>, default: String = ""): Flow<String> = store.value(key).map { it ?: default }
    private fun <T> stored(key: PrefKey<String>, serializer: KSerializer<T>): Flow<T?> = store.value(key).map { decode(serializer, it) }
    private fun strings(key: PrefKey<Set<String>>): Flow<Set<String>> = store.value(key).map { it.orEmpty() }
    private inline fun <reified E : Enum<E>> choice(key: PrefKey<String>, default: E): Flow<E> =
        store.value(key).map { name -> enumValues<E>().firstOrNull { it.name == name } ?: default }

    protected suspend fun <T : Any> put(key: PrefKey<T>, value: T) = store.edit { it[key] = value }
    private suspend fun <T> put(key: PrefKey<String>, serializer: KSerializer<T>, value: T) = put(key, json.encodeToString(serializer, value))

    /** Sets hold what's hidden, so catalogs added later show up by default. */
    private suspend fun setShown(key: PrefKey<Set<String>>, catalogKey: String, shown: Boolean) = store.edit {
        val hidden = it[key].orEmpty()
        it[key] = if (shown) hidden - catalogKey else hidden + catalogKey
    }

    // Appearance

    private val themeModeKey = stringKey("theme_mode")
    val themeMode: Flow<ThemeMode> = choice(themeModeKey, ThemeMode.SYSTEM)
    suspend fun setThemeMode(mode: ThemeMode) = put(themeModeKey, mode.name)

    private val pureBlackKey = booleanKey("pure_black")
    /** AMOLED black backgrounds whenever the app is dark (Dark, or System while the device is dark). */
    val pureBlack: Flow<Boolean> = flag(pureBlackKey, false)
    suspend fun setPureBlack(on: Boolean) = put(pureBlackKey, on)

    // Home

    private val rowOrderKey = stringKey("home_row_order")
    /** Catalog keys in the order the user arranged Home's rows; empty means the addons' order. */
    val rowOrder: Flow<List<String>> = store.value(rowOrderKey).map { it?.split('\n')?.filter(String::isNotEmpty).orEmpty() }
    suspend fun setRowOrder(keys: List<String>) = put(rowOrderKey, keys.joinToString("\n"))

    private val rowsHiddenKey = stringSetKey("home_rows_hidden")
    /** Catalog keys whose rows are hidden from Home (they can still feed the banner). */
    val rowsHidden: Flow<Set<String>> = strings(rowsHiddenKey)
    suspend fun setRowShown(catalogKey: String, shown: Boolean) = setShown(rowsHiddenKey, catalogKey, shown)

    private val heroHiddenKey = stringSetKey("hero_hidden_catalogs")
    /** Catalog keys left out of the Home banner. */
    val heroHidden: Flow<Set<String>> = strings(heroHiddenKey)
    suspend fun setInHero(catalogKey: String, shown: Boolean) = setShown(heroHiddenKey, catalogKey, shown)

    private val heroTrailersKey = booleanKey("hero_trailers")
    val heroTrailers: Flow<Boolean> = flag(heroTrailersKey, false)
    suspend fun setHeroTrailers(on: Boolean) = put(heroTrailersKey, on)

    // Search

    private val recentSearchesKey = stringKey("recent_searches")
    val recentSearches: Flow<List<String>> = store.value(recentSearchesKey).map(::decodeSearches)

    /** A JSON list. Windows used to save plain lines, and sync could mix the two, so both are read. */
    private fun decodeSearches(raw: String?): List<String> = raw?.lines().orEmpty()
        .flatMap { line -> (if (line.startsWith("[")) decode(searchList, line) else null) ?: listOf(line) }
        .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        // "de" and "demo" were only on the way to "demon".
        .let { all -> all.filterIndexed { i, q -> all.take(i).none { it.startsWith(q, ignoreCase = true) } } }
        .take(MAX_RECENT_SEARCHES)
    private val searchList = ListSerializer(String.serializer())

    private suspend fun editSearches(change: (List<String>) -> List<String>) = store.edit {
        it[recentSearchesKey] = json.encodeToString(searchList, change(decodeSearches(it[recentSearchesKey])))
    }

    suspend fun addRecentSearch(query: String) {
        val q = query.trim().takeIf { it.length >= 2 } ?: return
        editSearches { list -> (listOf(q) + list.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_RECENT_SEARCHES) }
    }
    suspend fun removeRecentSearch(query: String) = editSearches { it - query }
    suspend fun clearRecentSearches() = editSearches { emptyList() }

    // Streams

    private val streamPrefsKey = stringKey("stream_prefs")
    /** Stream list filters and one-tap play. */
    val streamPrefs: Flow<StreamPrefs> = stored(streamPrefsKey, StreamPrefs.serializer()).map { it ?: StreamPrefs() }
    suspend fun setStreamPrefs(value: StreamPrefs) = put(streamPrefsKey, StreamPrefs.serializer(), value)

    private val streamHabitKey = stringKey("stream_habit")
    /** The kind of stream last picked by hand (one-tap play leans towards it). */
    val streamHabit: Flow<StreamHabit?> = stored(streamHabitKey, StreamHabit.serializer())
    suspend fun rememberStreamChoice(option: StreamOption) {
        if (option.addonName == "Downloaded") return
        val facts = StreamFacts.of(option)
        put(streamHabitKey, StreamHabit.serializer(), StreamHabit(option.addonName, facts.quality, facts.source))
    }

    // Playback

    private fun engineKey(kind: MediaKind) = stringKey("player_${kind.name.lowercase()}")
    /** Defaults: mpv for anime (better subtitle/ASS and codec support), ExoPlayer for the rest. */
    fun defaultEngine(kind: MediaKind) = if (kind == MediaKind.ANIME) PlayerEngine.MPV else PlayerEngine.EXOPLAYER
    val engines: Flow<Map<MediaKind, PlayerEngine>> = store.data.map { prefs ->
        MediaKind.entries.associateWith { kind ->
            PlayerEngine.entries.firstOrNull { it.name == prefs[engineKey(kind)] } ?: defaultEngine(kind)
        }
    }.distinctUntilChanged()
    suspend fun setEngine(kind: MediaKind, engine: PlayerEngine) = put(engineKey(kind), engine.name)

    private val askResumeKey = booleanKey("ask_resume")
    /** Ask "Resume or start over" when opening something part-watched. */
    val askResume: Flow<Boolean> = flag(askResumeKey, true)
    suspend fun setAskResume(on: Boolean) = put(askResumeKey, on)

    private val autoplayKey = booleanKey("autoplay_next")
    /** Play the next episode automatically when one ends. */
    val autoplayNext: Flow<Boolean> = flag(autoplayKey, true)
    suspend fun setAutoplayNext(on: Boolean) = put(autoplayKey, on)

    private val skipModeKey = stringKey("skip_mode")
    val skipMode: Flow<SkipMode> = choice(skipModeKey, SkipMode.BUTTON)
    suspend fun setSkipMode(mode: SkipMode) = put(skipModeKey, mode.name)

    private val animeSkipIdKey = stringKey("anime_skip_client_id")
    /** anime-skip.com client ID; blank uses their public shared one. */
    val animeSkipClientId: Flow<String> = text(animeSkipIdKey)
    suspend fun setAnimeSkipClientId(id: String) = put(animeSkipIdKey, id.trim())

    private val subtitleStyleKey = stringKey("subtitle_style")
    val subtitleStyle: Flow<SubtitleStyle> = stored(subtitleStyleKey, SubtitleStyle.serializer()).map { it ?: SubtitleStyle() }
    suspend fun setSubtitleStyle(style: SubtitleStyle) = put(subtitleStyleKey, SubtitleStyle.serializer(), style)

    private val mpvConfigKey = stringKey("mpv_config")
    val mpvConfig: Flow<String> = text(mpvConfigKey)
    suspend fun setMpvConfig(text: String) = put(mpvConfigKey, text)

    private val ambientKey = booleanKey("ambient_mode")
    suspend fun setAmbient(on: Boolean) = put(ambientKey, on)

    val playerPrefs: Flow<PlayerPrefs> = combine(subtitleStyle, mpvConfig, flag(ambientKey, true), ::PlayerPrefs)

    // Languages

    private val defaultLanguagesKey = stringKey("default_languages")
    val defaultLanguages: Flow<DefaultLanguages> = stored(defaultLanguagesKey, DefaultLanguages.serializer()).map { it ?: DefaultLanguages() }
    suspend fun setDefaultLanguages(value: DefaultLanguages) = put(defaultLanguagesKey, DefaultLanguages.serializer(), value)

    private val showTracksKey = stringKey("show_tracks")
    private val showTracksMap = MapSerializer(String.serializer(), ShowTracks.serializer())

    /** The audio and subtitle picks remembered for a show (or film), if any. */
    suspend fun showTracks(id: String): ShowTracks? = decode(showTracksMap, store.data.first()[showTracksKey])?.get(id)

    suspend fun rememberTrack(id: String, type: TrackType, choice: TrackChoice) = store.edit { prefs ->
        val shows = LinkedHashMap(decode(showTracksMap, prefs[showTracksKey]).orEmpty())
        val current = shows.remove(id) ?: ShowTracks()
        shows[id] = current.with(type, choice) // most recent last
        while (shows.size > MAX_REMEMBERED_SHOWS) shows.remove(shows.keys.first())
        prefs[showTracksKey] = json.encodeToString(showTracksMap, shows)
    }

    private companion object {
        const val MAX_REMEMBERED_SHOWS = 500
        const val MAX_RECENT_SEARCHES = 12
    }
}
