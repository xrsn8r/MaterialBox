package app.materialbox.common

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult.AcceptedResultBuilder
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What a car can browse, search and play. Everything is called on the main thread. */
@OptIn(UnstableApi::class)
interface CarShelves {
    /** What's on a shelf, or null when there's no such shelf. The first one is [CarId.ROOT], with at most four, which become tabs. */
    suspend fun shelf(id: CarId): List<MediaItem>?
    suspend fun search(words: String): List<MediaItem>
    /** Readies [player] for something that was tapped, and says what to play. Null when it isn't there any more. */
    suspend fun play(id: CarId, player: Player): MediaItemsWithStartPosition?
    /** The same for something that was asked for by voice. No words means "just play something". */
    suspend fun ask(words: String, player: Player): MediaItemsWithStartPosition?
    /** What played last, for when play is pressed and nothing is there. */
    suspend fun last(player: Player): MediaItemsWithStartPosition?
}

/** The name of something on a shelf. [item] is what to begin with when it's played; empty, it's up to the shelf. */
data class CarId(val kind: String, val what: String = "", val item: String? = null) {
    override fun toString() = PREFIX + listOfNotNull(kind, what, item).joinToString("/") { Uri.encode(it) }

    companion object {
        private const val PREFIX = "car/"
        val ROOT = CarId("root")
        fun parse(text: String): CarId? {
            if (!text.startsWith(PREFIX)) return null
            val p = text.removePrefix(PREFIX).split('/').map { Uri.decode(it) }
            return if (p.size in 2..3) CarId(p[0], p[1], p.getOrNull(2)) else null
        }
    }
}

/** Something to open. [grid] shows what's in it as large covers. */
@OptIn(UnstableApi::class)
fun carFolder(id: CarId, title: String, subtitle: String? = null, cover: Uri? = null, group: String? = null, grid: Boolean = false): MediaItem = item(id, title, subtitle, cover, false, extras(group).apply {
    val style = if (grid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
    putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, style); putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, style)
})

/** Something that plays when it's tapped. [done] is how far you are in it, from 0 to 1. */
@OptIn(UnstableApi::class)
fun carItem(id: CarId, title: String, subtitle: String? = null, cover: Uri? = null, group: String? = null, done: Float? = null): MediaItem = item(id, title, subtitle, cover, true, extras(group).apply {
    if (done != null) {
        putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, if (done <= 0f) MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED else if (done >= 1f) MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED else MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED)
        putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, done.toDouble().coerceIn(0.0, 1.0))
    }
})

@OptIn(UnstableApi::class)
private fun extras(group: String?) = Bundle().apply { group?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) } }
private fun item(id: CarId, title: String, subtitle: String?, cover: Uri?, plays: Boolean, extras: Bundle) = MediaItem.Builder().setMediaId(id.toString()).setMediaMetadata(
    MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setArtworkUri(cover).setIsPlayable(plays).setIsBrowsable(!plays).setExtras(extras).build(),
).build()

/** "Play … on …", said to the phone's assistant, which opens the app with it. [service] answers it as if a car had asked. True if [intent] was that. */
@OptIn(UnstableApi::class)
fun askedByVoice(context: Context, intent: Intent, service: Class<out MediaLibraryService>): Boolean {
    if (intent.action != MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) return false
    val app = context.applicationContext
    val words = intent.getStringExtra(SearchManager.QUERY).orEmpty()
    val coming = MediaController.Builder(app, SessionToken(app, ComponentName(app, service))).buildAsync()
    coming.addListener({
        runCatching { coming.get() }.getOrNull()?.run {
            setMediaItem(MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(words).build()).build()); prepare(); play()
            // Finding it can take a moment, and the service has to stay for that.
            Handler(Looper.getMainLooper()).postDelayed({ release() }, 30_000)
        }
    }, ContextCompat.getMainExecutor(app))
    return true
}

/**
 * Lets Android Auto and Assistant browse [shelves]. Other apps get what media3 gives them, but not what you have.
 * [commands] are the app's own buttons beside play, and what they do.
 */
@OptIn(UnstableApi::class)
open class CarCallback(private val scope: CoroutineScope, private val shelves: CarShelves, private val commands: Map<SessionCommand, (Player) -> Unit> = emptyMap()) : MediaLibrarySession.Callback {
    private var found: Pair<String, List<MediaItem>>? = null

    private fun mayLook(session: MediaSession, who: MediaSession.ControllerInfo) =
        who.isTrusted || session.isAutoCompanionController(who) || session.isAutomotiveController(who) || who.uid == android.os.Process.myUid() || who.packageName in HELPERS

    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
        // Left to itself, media3 may not count a car among those it trusts.
        val usual = (if (mayLook(session, controller)) AcceptedResultBuilder(session) else AcceptedResultBuilder(session, controller)).build()
        return AcceptedResultBuilder(session).setAvailablePlayerCommands(usual.availablePlayerCommands)
            .setAvailableSessionCommands(if (mayLook(session, controller) || session.isMediaNotificationController(controller)) usual.availableSessionCommands.buildUpon().addSessionCommands(commands.keys).build() else usual.availableSessionCommands).build()
    }

    override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
        val does = commands[command] ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        does(session.player)
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
        answer(session, browser) { LibraryResult.ofItem(carFolder(CarId.ROOT, "Home"), LibraryParams.Builder().setExtras(Bundle().apply { putBoolean(SEARCH, true) }).build()) }

    override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?) =
        answer(session, browser) { CarId.parse(parentId)?.let { shelves.shelf(it) }?.let { LibraryResult.ofItemList(it.page(page, pageSize), params) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) }

    override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String) = answer(session, browser) {
        val id = CarId.parse(mediaId)
        when {
            id == null || id.item != null -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            // The name isn't shown anywhere: this is only asked before following a shelf's changes.
            shelves.shelf(id) != null -> LibraryResult.ofItem(carFolder(id, id.what.ifEmpty { id.kind }), null)
            else -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }
    }

    override fun onSearch(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> = answer(session, browser) {
        val all = shelves.search(query); found = query to all
        session.notifySearchResultChanged(browser, query, all.size, params)
        LibraryResult.ofVoid()
    }

    override fun onGetSearchResult(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?) =
        answer(session, browser) { LibraryResult.ofItemList((found?.takeIf { it.first == query }?.second ?: shelves.search(query)).page(page, pageSize), params) }

    /** What the car asks to play, or null when [items] come from the app itself. */
    protected fun fromCar(session: MediaSession, items: List<MediaItem>): ListenableFuture<MediaItemsWithStartPosition>? {
        val one = items.singleOrNull() ?: return null
        val id = CarId.parse(one.mediaId); val words = one.requestMetadata.searchQuery
        if (id == null && words == null) return null
        return later { (if (id != null) shelves.play(id, session.player) else shelves.ask(words!!.trim(), session.player)) ?: throw UnsupportedOperationException("Nothing to play") }
    }

    override fun onPlaybackResumption(session: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaItemsWithStartPosition> =
        later { shelves.last(session.player) ?: throw UnsupportedOperationException("Nothing to go on with") }

    private fun <T : Any> answer(session: MediaSession, who: MediaSession.ControllerInfo, block: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> =
        later { if (mayLook(session, who)) block() else LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED) }

    protected fun <T> later(block: suspend () -> T): ListenableFuture<T> = SettableFuture.create<T>().also { f ->
        scope.launch { try { f.set(block()) } catch (e: CancellationException) { f.cancel(false); throw e } catch (e: Exception) { f.setException(e) } }
    }

    private companion object {
        /** Makes the car show its search button. */
        const val SEARCH = "android.media.browse.SEARCH_SUPPORTED"
        /** Google's app, Assistant in the car, and watches. */
        val HELPERS = setOf("com.google.android.googlequicksearchbox", "com.google.android.carassistant", "com.google.android.wearable.app")
        fun List<MediaItem>.page(page: Int, size: Int): ImmutableList<MediaItem> = ImmutableList.copyOf(drop((page.toLong() * size).coerceAtMost(this.size.toLong()).toInt()).take(size))
    }
}
