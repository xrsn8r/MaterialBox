package app.materialbox.data

import app.materialbox.data.stremio.StremioClient
import android.content.Context
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The last Home rows, kept on disk so Home appears instantly on launch while fresh rows load in the
 * background. Tied to the installed addons: a different set of addons ignores the cached rows.
 */
class HomeCache(context: Context, private val json: Json) {
    private val file = File(context.filesDir, "home_cache.json")

    @Serializable
    private data class Row(val title: String, val key: String, val items: List<MediaItem>)

    @Serializable
    private data class Snapshot(val addons: List<String>, val rows: List<Row>)

    suspend fun read(addons: List<String>): List<HomeRow>? = withContext(Dispatchers.IO) {
        runCatching {
            val snap = json.decodeFromString(Snapshot.serializer(), file.readText())
            if (snap.addons != addons) return@runCatching null
            snap.rows.map { r -> HomeRow(r.title, r.items.filterNot { StremioClient.isRefusal(it.id) }, r.key) }.filter { it.items.isNotEmpty() }.ifEmpty { null }
        }.getOrNull()
    }

    suspend fun write(addons: List<String>, rows: List<HomeRow>) = withContext(Dispatchers.IO) {
        runCatching {
            file.writeAtomically(json.encodeToString(Snapshot.serializer(), Snapshot(addons, rows.map { Row(it.title, it.key, it.items) })))
        }
        Unit
    }
}
