package app.materialbox.desktop

import app.materialbox.data.sync.offerCode
import app.materialbox.data.sync.awaitTyped
import app.materialbox.data.sync.signInWithCode
import androidx.compose.foundation.layout.padding
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import androidx.compose.foundation.layout.fillMaxSize
import app.materialbox.data.model.EpisodeItem
import androidx.compose.ui.unit.dp
import app.materialbox.update.Releases
import app.materialbox.data.TmdbRepository
import app.materialbox.data.ThemeMode
import app.materialbox.data.LibraryRepository
import okhttp3.ResponseBody.Companion.toResponseBody
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.player.ShowTracks
import app.materialbox.player.TrackChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTest {
    private fun tmp() = Files.createTempDirectory("mbdesk").toFile()
    private val show = MediaItem("tvdb:1", "series", MediaKind.ANIME, "Test Show")

    @Test fun prefsSurviveARestartWithTheirTypes() = runBlocking {
        val dir = tmp()
        val a = JsonPrefStore(dir.resolve("prefs.json"))
        a.edit { it["s"] = "123"; it["b"] = true; it["l"] = 42L; it["set"] = setOf("x", "y") }
        val b = JsonPrefStore(dir.resolve("prefs.json")).data.first()
        assertEquals("123", b["s"]); assertEquals(true, b["b"]); assertEquals(42L, b["l"]); assertEquals(setOf("x", "y"), b["set"])
        a.edit { it.remove("s") }
        assertFalse("s" in JsonPrefStore(dir.resolve("prefs.json")).data.first())
    }

    @Test fun recordingProgressFollowsThePhonesRules() = runBlocking {
        val lib = LibraryRepository(JsonPrefStore(tmp().resolve("p.json")), Json)
        assertFalse(lib.record(WatchEntry(show, "tvdb:1:1:1", "S1 · E1", 60_000, 1_400_000, 1)))
        assertEquals(1, lib.history.first().size)
        assertEquals(60_000, lib.resumePosition(show.id, "tvdb:1:1:1"))
        // Past 90% it counts as watched (once); past 95% it leaves Continue watching.
        assertTrue(lib.record(WatchEntry(show, "tvdb:1:1:1", "S1 · E1", 1_390_000, 1_400_000, 2)))
        assertFalse(lib.record(WatchEntry(show, "tvdb:1:1:1", "S1 · E1", 1_395_000, 1_400_000, 3)))
        assertEquals(setOf("tvdb:1|tvdb:1:1:1"), lib.watched.first())
        assertTrue(lib.history.first().isEmpty())
        assertEquals(1, lib.log.first().size)
        assertTrue(lib.toggleWatchlist(show)); assertEquals(listOf(show.id), lib.watchlist.first().map { it.id })
        assertFalse(lib.toggleWatchlist(show)); assertTrue(lib.watchlist.first().isEmpty())
    }

    @Test fun mpvTracksMapLikeThePhone() {
        val t = MpvSession.trackInfo(buildJsonObject { put("id", JsonPrimitive(2)); put("lang", JsonPrimitive("jpn")); put("codec", JsonPrimitive("aac")) })
        assertEquals("2", t.id); assertEquals(java.util.Locale.forLanguageTag("ja").displayLanguage, t.language)
    }

    @Test fun updaterReadsVersionsAndChecksums() {
        assertTrue(Releases.versionCode("v0.20.0")!! > Releases.versionCode("0.19.9")!!)
        assertEquals("abc", Releases.expectedChecksum("def  MaterialBox-0.20.0.apk\nabc  MaterialBox-0.20.0.msi\n", "MaterialBox-0.20.0.msi"))
    }

    /** Drives a real mpv (skipped when mpv isn't installed): plays a 3 s test clip to the end. */
    @Test fun mpvPlaysAndReportsProgressOverIpc() = runBlocking {
        val mpv = MpvLocator.find("") ?: return@runBlocking
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = MpvSession(mpv, scope)
        val done = CompletableFuture<MpvState>()
        session.start(
            url = "av://lavfi:testsrc=duration=3:size=320x240:rate=25,format=yuv420p",
            title = "Test", startMs = 0, subtitles = emptyList(),
            tracks = ShowTracks(subtitle = TrackChoice(off = true)),
            extraConfig = "vo=null\nao=null\nforce-window=no\n", fullscreen = false,
        ) { done.complete(it) }
        val end = done.get(30, TimeUnit.SECONDS)
        assertTrue(end.ended, "ended: $end")
        assertTrue(end.durationMs in 2_500..3_500, "duration: $end")
        assertTrue(end.positionMs >= 2_000, "position: $end")
        assertTrue(end.subtitlesOff)
    }

    @Test fun signingInAsksForThePhonesCode() {
        val c = AppContainer(tmp())
        val scene = androidx.compose.ui.ImageComposeScene(900, 640) {
            androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides c) {
                app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { androidx.compose.material3.Surface { app.materialbox.desktop.ui.Welcome {} } }
            }
        }
        val image = scene.render()
        System.getenv("MB_SHOTS")?.let { java.io.File(it, "pc-signin.png").writeBytes(image.encodeToData()!!.bytes) }
        scene.close()
    }

    /** Two desktop installs signed in to a real server (MB_E2E_SERVER) share progress. */
    @Test fun twoComputersShareProgressThroughTheServer(): Unit = runBlocking {
        val server = RealServer.url ?: return@runBlocking
        withTimeout(60_000) {
            val a = AppContainer(tmp())
            a.addons.let { } // no addons needed
            a.library.record(WatchEntry(show, "tvdb:1:1:3", "S1 · E3", 300_000, 1_400_000, System.currentTimeMillis()))
            a.settings.setThemeMode(ThemeMode.DARK)
            a.sync.signInWithCode(server, RealServer.code())
            a.sync.syncNow()

            // The second computer signs in with a code that the first shows. It works once.
            val b = AppContainer(tmp())
            val code = a.sync.offerCode()
            assertTrue("wrong" in runCatching { b.sync.signInWithCode(server, "AAAA-AAAA") }.exceptionOrNull()!!.message!!)
            assertTrue(b.sync.signInWithCode(server, code.code.lowercase().replace("-", "")).isNotEmpty())
            assertTrue(a.sync.awaitTyped(code).isNotBlank())
            assertTrue("wrong" in runCatching { b.sync.signInWithCode(server, code.code) }.exceptionOrNull()!!.message!!)
            b.sync.syncNow()
            assertEquals(300_000, b.library.resumePosition(show.id, "tvdb:1:1:3"))
            assertEquals(ThemeMode.DARK, b.settings.themeMode.first())

            // A character chosen on one shows on the other, and in its settings.
            val me = a.sync.profiles().first()
            a.sync.updateProfile(me.id, me.name, me.color, "robot")
            a.sync.createProfile("Guest", 0xFFC2410C, "bunny")
            assertEquals("robot", b.sync.profiles().single { it.id == me.id }.avatar)
            val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
                androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides b) {
                    app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                        androidx.compose.material3.Surface { app.materialbox.desktop.ui.SettingsScreen(app.materialbox.desktop.ui.SettingsCategory.ACCOUNTS) }
                    }
                }
            }
            repeat(20) { scene.render(it * 100_000_000L); kotlinx.coroutines.delay(60) }
            val image = scene.render(3_000_000_000L); scene.close()
            System.getenv("MB_SHOTS")?.let { d -> java.io.File(d, "desk-account.png").writeBytes(image.encodeToData()!!.bytes) }
            // The other test on this server signs in to an account with a single profile.
            val guest = a.sync.profiles().single { it.name == "Guest" }.id
            val url = (if ("://" in server) server else "https://$server") + "/api/profiles/$guest"
            val token = a.prefs.data.first()["sync_token"] as String
            val deleted = okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url(url).header("Authorization", "Bearer $token").delete().build()).execute().use { it.code }
            assertEquals(204, deleted)
        }
    }

    /** The "Who's watching?" screen draws its colour background (it was plain black). */
    @Test fun profilePickerHasItsColourBackground() {
        val container = AppContainer(tmp())
        val profiles = listOf(
            app.materialbox.data.sync.SyncProfile("a", "Alex", 0xFFE57373, avatar = "fox"),
            app.materialbox.data.sync.SyncProfile("b", "Guest", 0xFF64B5F6, avatar = "ghost"),
        )
        val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
            androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = false) {
                    app.materialbox.desktop.ui.ProfilePicker(profiles, current = "a") {}
                }
            }
        }
        val image = scene.render(2_000_000_000L)
        scene.close()
        val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
        System.getenv("MB_SHOTS")?.let { dir ->
            java.io.File(dir, "desk-picker.png").writeBytes(image.encodeToData()!!.bytes)
        }
        // A colourful pixel near the top light, which a plain background wouldn't have.
        val colourful = (480 until 880 step 20).any { x -> (0 until 300 step 20).any { y ->
            val c = bitmap.getColor(x, y)
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            maxOf(r, g, b) - minOf(r, g, b) > 12
        } }
        assertTrue(colourful, "expected the profile's light")
    }

    /** The PIN page takes the keyboard, says when a PIN is wrong, and opens on the right one. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun pinPageTakesTheKeyboard() {
        val profile = app.materialbox.data.sync.SyncProfile("a", "Alex", 0xFF3B82F6, locked = true)
        val tried = mutableListOf<String>()
        var unlocked = false
        var cancelled = false
        val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
            app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface {
                    app.materialbox.common.ProfileHaze(listOf(androidx.compose.ui.graphics.Color(profile.color)))
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), androidx.compose.ui.Alignment.Center) {
                        app.materialbox.desktop.ui.PinPage(profile, isCurrent = true, check = {
                            tried += it
                            if (it == "1234") app.materialbox.data.sync.SyncManager.PinResult.OK else app.materialbox.data.sync.SyncManager.PinResult.WRONG
                        }, onCancel = { cancelled = true }) { unlocked = true }
                    }
                }
            }
        }
        var now = 0L
        fun frames(n: Int = 20) = repeat(n) { now += 50_000_000L; scene.render(now) }
        fun type(keys: String) = keys.forEach { c ->
            val key = androidx.compose.ui.input.key.Key(java.awt.event.KeyEvent.VK_0 + (c - '0'))
            for (t in listOf(androidx.compose.ui.input.key.KeyEventType.KeyDown, androidx.compose.ui.input.key.KeyEventType.KeyUp))
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, t, codePoint = c.code))
            frames(1)
        }
        frames()
        type("12"); frames()
        System.getenv("MB_SHOTS")?.let { dir -> java.io.File(dir, "desk-pin.png").writeBytes(scene.render(now).encodeToData()!!.bytes) }
        type("99"); frames(60)
        assertEquals(listOf("1299"), tried)
        assertTrue(!unlocked)
        type("1234"); frames()
        assertTrue(unlocked)
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Escape, androidx.compose.ui.input.key.KeyEventType.KeyDown))
        assertTrue(cancelled)
        scene.close()
    }

    @Test fun everySettingsCategoryDraws() {
        val container = AppContainer(tmp())
        app.materialbox.desktop.ui.SettingsCategory.entries.forEach { cat ->
            val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
                androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                    app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = false) {
                        androidx.compose.material3.Surface { app.materialbox.desktop.ui.SettingsScreen(cat) }
                    }
                }
            }
            val image = scene.render(1_000_000_000L)
            scene.close()
            System.getenv("MB_SHOTS")?.let { dir -> java.io.File(dir, "desk-settings-${cat.name.lowercase()}.png").writeBytes(image.encodeToData()!!.bytes) }
        }
    }

    @Test fun sideRailDraws() {
        val container = AppContainer(tmp())
        val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
            androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = false) {
                    androidx.compose.material3.Surface { app.materialbox.desktop.ui.Main() }
                }
            }
        }
        val image = scene.render(1_000_000_000L)
        scene.close()
        System.getenv("MB_SHOTS")?.let { dir -> java.io.File(dir, "desk-rail.png").writeBytes(image.encodeToData()!!.bytes) }
    }

    @Test fun recentSearchesReadBothOldFormats() = runBlocking {
        val prefs = JsonPrefStore(tmp().resolve("p.json"))
        val settings = DesktopSettings(prefs)
        // Windows' old plain lines on top of a list synced from the phone.
        prefs.edit { it["recent_searches"] = "dune\n[\"frieren\",\"Dune\",\"oshi no ko\"]" }
        assertEquals(listOf("dune", "frieren", "oshi no ko"), settings.recentSearches.first())
        settings.addRecentSearch("Suzume")
        assertEquals("[\"Suzume\",\"dune\",\"frieren\",\"oshi no ko\"]", prefs.data.first()["recent_searches"])
        // Half-typed words on the way to a search are dropped, already saved ones too.
        prefs.edit { it["recent_searches"] = "[\"demon\",\"demo\",\"De\",\"dune\"]" }
        assertEquals(listOf("demon", "dune"), settings.recentSearches.first())
    }

    @Test fun savingProgressDoesNotReloadUnrelatedSettings() = runBlocking {
        val prefs = JsonPrefStore(tmp().resolve("p.json"))
        var emissions = 0
        val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) { DesktopSettings(prefs).streamPrefs.collect { emissions++ } }
        repeat(5) { n -> prefs.edit { it["watch_history"] = "[$n]" } }
        job.cancel()
        assertEquals(1, emissions)
    }

    @Test fun bannerRotatesThroughTitlesAndWraps() {
        val container = AppContainer(tmp())
        val items = (1..3).map { MediaItem("tt930001$it", "movie", MediaKind.MOVIE, "Title $it", description = "About title $it", background = "https://example.invalid/$it.jpg") }
        val home = app.materialbox.desktop.ui.HomeState
        home.heroId = null; home.picked = null
        // Skips the 7 second waits: delays run on a virtual clock.
        val scheduler = kotlinx.coroutines.test.TestCoroutineScheduler()
        val scene = androidx.compose.ui.ImageComposeScene(1200, 600, coroutineContext = kotlinx.coroutines.test.StandardTestDispatcher(scheduler)) {
            androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = false) {
                    androidx.compose.material3.Surface { app.materialbox.desktop.ui.HomeBanner(items) {} }
                }
            }
        }
        var nanos = 0L
        fun step(ms: Long) = repeat((ms / 100).toInt()) {
            scheduler.advanceTimeBy(100); scheduler.runCurrent()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            nanos += 100_000_000L; scene.render(nanos)
        }
        step(1_000)
        val seen = mutableListOf<String?>()
        repeat(3) { step(7_500); seen += home.heroId }
        val image = scene.render(nanos)
        scene.close()
        System.getenv("MB_SHOTS")?.let { dir -> java.io.File(dir, "desk-hero.png").writeBytes(image.encodeToData()!!.bytes) }
        home.heroId = null
        assertEquals(listOf<String?>(items[1].id, items[2].id, items[0].id), seen)
    }

    @Test fun bannerLogoFollowsTheTitle() {
        val container = AppContainer(tmp())
        val first = MediaItem("tt9300001", "movie", MediaKind.MOVIE, "First", logo = "https://example.invalid/first.png")
        val second = MediaItem("tt9300002", "series", MediaKind.SERIES, "Second")
        val shown = androidx.compose.runtime.mutableStateOf(first)
        var logo: String? = null
        val scene = androidx.compose.ui.ImageComposeScene(100, 100) {
            androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                logo = app.materialbox.desktop.ui.rememberHeroLogo(shown.value)
            }
        }
        scene.render(0L)
        assertEquals(first.logo, logo)
        shown.value = second
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        scene.render(100_000_000L)
        scene.close()
        assertEquals(null, logo, "the first title's logo must not stay on the second")
    }

    @Test fun bannersAskForTheLargeArtwork() {
        assertEquals("https://images.metahub.space/background/large/tt1/img",
            app.materialbox.data.HiResArt.backdrop("https://images.metahub.space/background/medium/tt1/img"))
        assertEquals("https://image.tmdb.org/t/p/original/abc.jpg",
            app.materialbox.data.HiResArt.backdrop("https://image.tmdb.org/t/p/w780/abc.jpg"))
        assertEquals("https://media.kitsu.app/x.jpg", app.materialbox.data.HiResArt.backdrop("https://media.kitsu.app/x.jpg"))
    }

    /** An anime with a Kitsu ID gets TMDB's full-size, text-free backdrop via ARM → IMDb → TMDB. */
    @Test fun tmdbArtFindsFullSizeBackdropsForAnime() = runBlocking {
        val seen = mutableListOf<String>()
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            seen += url.encodedPath
            val body = when {
                url.host == "arm.haglund.dev" -> """{"imdb":"tt9335498","thetvdb":348545,"themoviedb":85937,"media":"TV"}"""
                url.encodedPath.endsWith("/find/tt9335498") -> """{"movie_results":[],"tv_results":[{"id":85937}]}"""
                url.encodedPath.endsWith("/tv/85937/images") -> """{"backdrops":[
                    {"file_path":"/titled.jpg","iso_639_1":"en","vote_average":9.0},
                    {"file_path":"/clean.jpg","iso_639_1":null,"vote_average":5.0}],
                    "logos":[{"file_path":"/logo.png","iso_639_1":"en","vote_average":5.0}]}"""
                else -> error("unexpected $url")
            }
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val prefs = JsonPrefStore(java.io.File(tmp(), "prefs.json"))
        prefs.edit { it["tmdb_key"] = "abc123" }
        val art = TmdbRepository(prefs, http, app.materialbox.data.AnimeMapping(http), "original").art(MediaItem("kitsu:47635", "anime", MediaKind.ANIME, "Demon Slayer"))
        assertEquals("https://image.tmdb.org/t/p/original/clean.jpg", art?.backdrop)
        assertEquals("https://image.tmdb.org/t/p/w500/logo.png", art?.logo)
        // Without a key nothing is fetched.
        prefs.edit { it.remove("tmdb_key") }
        assertEquals(null, TmdbRepository(prefs, http, app.materialbox.data.AnimeMapping(http), "original").art(MediaItem("tt1", "movie", MediaKind.MOVIE, "X")))
    }

    private val picks = listOf("Frieren", "Dandadan", "Severance", "Silo", "Andor").map {
        app.materialbox.data.ai.Pick(MediaItem("id-$it", "series", MediaKind.SERIES, it, year = "2023", genres = listOf("Drama")), "Quiet, bittersweet storytelling like the shows you keep finishing.")
    }
    private val saved = app.materialbox.data.ai.SuggestionsRepository.Saved(
        listOf(app.materialbox.data.ai.PickRow("For you", picks), app.materialbox.data.ai.PickRow("Because you liked Silo", picks.take(3))), 1_760_000_000_000, "Some model", 0.002,
    )

    @Test fun pagesShareOneDesign() = runBlocking {
        val container = AppContainer(tmp())
        val model = app.materialbox.data.ai.AiModel("~a/one-latest", "Maker: One Latest", 1e-7, 5e-7)
        container.library.record(WatchEntry(show, "tvdb:1:1:1", "S1 · E1", 600_000, 1_400_000, 1))
        container.library.toggleWatchlist(show)
        container.settings.addRecentSearch("frieren")
        container.prefs.edit { it["openrouter_key"] = "sk-test" }
        container.suggestions.setModel(model)
        val idle = app.materialbox.data.ai.SuggestionsRepository.Status.Idle
        val pages: Map<String, @androidx.compose.runtime.Composable () -> Unit> = mapOf(
            "foryou" to { app.materialbox.desktop.ui.ForYouPage(saved, idle, {}, {}, {}, {}) },
            "search" to { app.materialbox.desktop.ui.SearchScreen(app.materialbox.desktop.ui.Nav()) },
            "library" to { app.materialbox.desktop.ui.LibraryScreen(app.materialbox.desktop.ui.Nav()) },
            "suggestions" to { app.materialbox.desktop.ui.SettingsScreen(app.materialbox.desktop.ui.SettingsCategory.SUGGESTIONS) },
            "models" to { app.materialbox.desktop.ui.ModelList(listOf(model), model.id) {} },
        )
        pages.forEach { (name, page) ->
            val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
                androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                    app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { androidx.compose.material3.Surface { page() } }
                }
            }
            repeat(8) { scene.render(it * 200_000_000L); Thread.sleep(40) }
            val image = scene.render(3_000_000_000L)
            scene.close()
            System.getenv("MB_SHOTS")?.let { dir -> java.io.File(dir, "desk-$name.png").writeBytes(image.encodeToData()!!.bytes) }
        }
    }

    /** The calendar, downloads and an episode's menu, drawn with real data. */
    @Test fun libraryTabsAndEpisodeCardsDraw() = runBlocking {
        val dir = tmp()
        val eps = (1..4).map { EpisodeItem("tvdb:1:1:$it", 1, it, "Part $it", released = java.time.LocalDate.now().plusDays(it - 2L).toString()) }
        val details = app.materialbox.data.model.Details(show, "series", null, null, null, "2024", null, emptyList(), null, listOf(app.materialbox.data.model.Season(1, "Season 1", eps)), null)
        fun entry(n: Int, extra: String) = """{"record":{"id":$n,"item":{"id":"tvdb:1","type":"series","kind":"ANIME","title":"Test Show"},"videoId":"tvdb:1:1:$n","episodeLabel":"Episode $n","episodeTitle":"Part $n","fileName":"Test Show - Episode $n.mkv","addedAt":$n},"path":"${dir.invariantSeparatorsPath}/$n.mkv","url":"http://127.0.0.1:9/x",$extra}"""
        dir.resolve("1.mkv").writeBytes(ByteArray(2_000_000))
        dir.resolve("downloads.json").writeText("[${entry(1, "\"done\":true")},${entry(2, "\"done\":true")},${entry(3, "\"failure\":\"The link no longer works (error 403). Delete it and download again.\"")},${entry(4, "\"total\":900000000")}]")
        val container = AppContainer(dir)
        assertEquals(4, container.downloads.records.value.size)
        fun shot(name: String, page: @androidx.compose.runtime.Composable () -> Unit) {
            val scene = androidx.compose.ui.ImageComposeScene(1360, 860) {
                androidx.compose.runtime.CompositionLocalProvider(app.materialbox.desktop.ui.LocalContainer provides container) {
                    app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { androidx.compose.material3.Surface { page() } }
                }
            }
            repeat(8) { scene.render(it * 200_000_000L); Thread.sleep(40) }
            val image = scene.render(3_000_000_000L)
            scene.close()
            System.getenv("MB_SHOTS")?.let { d -> java.io.File(d, "desk-$name.png").writeBytes(image.encodeToData()!!.bytes) }
        }
        val nav = app.materialbox.desktop.ui.Nav()
        val now = System.currentTimeMillis()
        container.library.record(WatchEntry(show, "tvdb:1:1:1", "S1 · E1", 1_390_000, 1_400_000, now - 40L * 86_400_000))
        container.library.record(WatchEntry(show, "tvdb:1:1:2", "S1 · E2", 1_390_000, 1_400_000, now - 86_400_000))
        container.library.record(WatchEntry(show, "tvdb:1:1:3", "S1 · E3", 300_000, 1_400_000, now))
        nav.libraryTab = app.materialbox.desktop.ui.LibraryTab.HISTORY
        shot("history") { app.materialbox.desktop.ui.LibraryScreen(nav) }
        nav.libraryTab = app.materialbox.desktop.ui.LibraryTab.DOWNLOADS
        shot("downloads") { app.materialbox.desktop.ui.LibraryScreen(nav) }
        val coming = app.materialbox.data.CalendarRepository.select(listOf(details), java.time.LocalDate.now(), java.time.ZoneId.of("UTC"))
        assertEquals(4, coming.size)
        shot("calendar") { app.materialbox.desktop.ui.CalendarList(coming) {} }
        shot("episodes") {
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                eps.forEach { e ->
                    app.materialbox.desktop.ui.EpisodeCard(e, details, e.number == 1, if (e.number == 2) 0.4f else null, container.downloads.statuses.value[e.number.toLong()], app.materialbox.data.episodeMarks(e, eps, setOf(eps[0].videoId)), {}) {}
                }
            }
        }
    }

    @Test fun historyIsGroupedByDay() {
        val zone = java.time.ZoneId.of("UTC"); val today = java.time.LocalDate.of(2026, 3, 10)
        fun at(day: String, time: String) = java.time.Instant.parse("${day}T$time:00Z").toEpochMilli()
        val list = listOf(
            WatchEntry(show, "3", "S1 · E3", 300_000, 1_200_000, at("2026-03-10", "21:40")), WatchEntry(show, "2", "S1 · E2", 1_190_000, 1_200_000, at("2026-03-10", "00:05")),
            WatchEntry(show, "1", "Movie", 1_190_000, 1_200_000, at("2026-03-09", "23:59")), WatchEntry(show, "0", "", 0, 0, at("2025-12-31", "12:00")),
        )
        val days = app.materialbox.data.historyDays(list, zone, today)
        assertEquals(listOf(2, 1, 1), days.map { it.second.size })
        assertEquals(listOf("Today", "Yesterday"), days.map { it.first }.take(2))
        assertTrue("2025" in days.last().first)
        assertEquals(listOf("S1 · E3 · 25% · 21:40", "S1 · E2 · Finished · 00:05", "Finished · 23:59", "0% · 12:00"), list.map { app.materialbox.data.historyLine(it, zone) })
    }

    /** The web pages draw the same characters as the apps. */
    @Test fun charactersMatchTheWebPages() {
        val js = java.io.File("../server/src/main/resources/web/characters.js").readText()
        val web = Json.parseToJsonElement("[" + js.substringAfter("CHARACTERS = [").substringBefore("\n];") + "]").jsonArray.map { it.jsonObject }
        val apps = app.materialbox.common.ProfileCharacters.all
        assertEquals(apps.map { it.id to it.name }, web.map { it["id"]!!.jsonPrimitive.content to it["name"]!!.jsonPrimitive.content })
        apps.zip(web).forEach { (a, w) ->
            assertEquals(a.shapes.map { Triple(it.tone.toString(), it.path, it.width) }, w["shapes"]!!.jsonArray.map { s -> s.jsonArray.let { Triple(it[0].jsonPrimitive.content, it[1].jsonPrimitive.content, it[2].jsonPrimitive.content.toFloat()) } }, a.id)
        }
        // The server only keeps short plain names.
        val faces = app.materialbox.common.ProfilePortraits.all; val ids = apps.map { it.id } + faces.map { it.id }
        assertTrue(ids.all { it.matches(Regex("[a-z]{1,20}")) } && ids.toSet().size == ids.size)
        val webFaces = Json.parseToJsonElement("[" + js.substringAfter("PORTRAITS = [").substringBefore("\n];") + "]").jsonArray.map { it.jsonObject }
        assertEquals(faces.size, webFaces.size)
        faces.zip(webFaces).forEach { (a, w) ->
            fun text(k: String) = w[k]!!.jsonPrimitive.content
            assertEquals(listOf(a.id, a.name, a.from, a.url, "#%06x".format(a.color and 0xFFFFFF), a.anime.toString()), listOf("id", "name", "from", "url", "color", "anime").map(::text))
            assertEquals(listOf(a.aspect, a.x, a.y, a.r), listOf("aspect", "x", "y", "r").map { text(it).toFloat() }, a.id)
            // The circle stays inside of the picture.
            assertTrue(a.x - a.r > -0.001f && a.x + a.r < 1.001f && a.y - a.r * a.aspect > -0.001f && a.y + a.r * a.aspect < 1.001f, a.id)
        }
        val colors = java.io.File("../server/src/main/resources/web/app.js").readText().substringAfter("const COLORS = [").substringBefore("]").split(",").map { it.trim().removePrefix("0x").toLong(16) }
        assertEquals(app.materialbox.common.PROFILE_COLORS, colors)
    }

    /** The characters to choose from. */
    @Test fun profileLooksDraw() {
        val scene = androidx.compose.ui.ImageComposeScene(460, 760) {
            app.materialbox.desktop.ui.MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                androidx.compose.material3.Surface {
                    app.materialbox.common.ProfileLookPicker("Alex", 0xFF2563EB, "ninja", {}, {}, androidx.compose.ui.Modifier.padding(30.dp))
                }
            }
        }
        val image = scene.render(1_000_000_000L); scene.close()
        System.getenv("MB_SHOTS")?.let { d -> java.io.File(d, "desk-looks.png").writeBytes(image.encodeToData()!!.bytes) }
        val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
        val white = (0 until 460 step 4).sumOf { x -> (0 until 760 step 4).count { y -> bitmap.getColor(x, y) == 0xFFFFFFFF.toInt() } }
        assertTrue(white > 200, "expected the characters' white bodies, found $white")
    }

    /** Marking from the menu fills in the episodes and clears them again. */
    @Test fun episodesCanBeMarkedWatched() = runBlocking {
        val c = AppContainer(tmp())
        val eps = (1..3).map { EpisodeItem("tvdb:1:1:$it", 1, it, "Part $it") }
        suspend fun watched() = eps.filter { LibraryRepository.watchedKey(show.id, it.videoId) in c.library.watched.first() }.map { it.number }
        val upTo = app.materialbox.data.episodeMarks(eps[1], eps, emptySet()).first { it.label == "Mark watched up to here" }
        c.progress.setWatched(show, upTo.episodes, upTo.watched)
        assertEquals(listOf(1, 2), watched())
        val none = app.materialbox.data.episodeMarks(eps[1], eps, setOf(eps[0].videoId, eps[1].videoId)).first { it.label == "Mark season unwatched" }
        c.progress.setWatched(show, none.episodes, none.watched)
        assertEquals(emptyList(), watched())
    }

    /** API keys and suggestions reach other devices, and one still on 1.15.0 can't delete them for everyone. */
    @Test fun keysSyncAndSurviveAnOutdatedDevice() = runBlocking {
        val server = RealServer.url ?: return@runBlocking
        withTimeout(60_000) {
            val a = AppContainer(tmp())
            a.prefs.edit { it["openrouter_key"] = "sk-a"; it["ai_suggestions"] = "{\"at\":7,\"modelName\":\"M\"}" }
            a.sync.signInWithCode(server, RealServer.code()); a.sync.syncNow()
            val b = AppContainer(tmp())
            b.sync.signInWithCode(server, RealServer.code()); b.sync.syncNow()
            assertEquals("sk-a", b.suggestions.key.first())
            assertEquals(7L, b.suggestions.saved.first { it != null && it.at > 0 }!!.at)
            // What 1.15.0 sends for a setting it doesn't know.
            val token = a.prefs.data.first()["sync_token"] as String
            val at = System.currentTimeMillis() + 1
            val body = """{"profile":"_account","since":0,"changes":[{"kind":"setting","key":"openrouter_key","updatedAt":$at,"deleted":true}]}"""
            val url = (if ("://" in server) server else "https://$server") + "/api/sync"
            val code = okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url(url).header("Authorization", "Bearer $token")
                .post(okhttp3.RequestBody.create(null, body.toByteArray())).header("Content-Type", "application/json").build()).execute().use { it.code }
            assertEquals(200, code)
            Thread.sleep(5)
            b.sync.syncNow()
            assertEquals("sk-a", b.suggestions.key.first(), "kept here")
            b.sync.syncNow()
            val c = AppContainer(tmp())
            c.sync.signInWithCode(server, RealServer.code()); c.sync.syncNow()
            assertEquals("sk-a", c.suggestions.key.first(), "and put back for everyone")
            // A device that skipped the key before updating gets it once it knows the setting.
            // (It updates between syncs, so let the one that signing in started finish.)
            kotlinx.coroutines.delay(1_500)
            c.prefs.edit { it.remove("openrouter_key"); it["sync_codec"] = 1L }
            c.sync.syncNow()
            assertEquals("sk-a", c.suggestions.key.first())
            // Removing it really removes it everywhere.
            a.suggestions.saveKey(""); a.sync.syncNow(); b.sync.syncNow()
            assertEquals("", b.suggestions.key.first())
        }
    }
}
