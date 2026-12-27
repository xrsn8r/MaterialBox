package app.materialbox.data

import android.content.Context
import app.materialbox.data.model.Details
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * The last successfully loaded details for each title, so a details page (and its downloaded
 * episodes) still opens without a connection. Keeps the [MAX] most recently opened titles.
 */
class DetailsCache(context: Context, private val json: Json) {
    private val dir = File(context.filesDir, "details_cache")

    private fun fileFor(id: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.json")
    }

    suspend fun read(id: String): Details? = withContext(Dispatchers.IO) {
        runCatching {
            val f = fileFor(id)
            if (!f.exists()) return@runCatching null
            f.setLastModified(System.currentTimeMillis())
            json.decodeFromString(Details.serializer(), f.readText())
                // Up to 1.29.1 an addon's error could be saved as if it were the title.
                .takeUnless { it.item.title.startsWith("[❌]") }
        }.getOrNull()
    }

    suspend fun write(details: Details) = withContext(Dispatchers.IO) {
        runCatching {
            dir.mkdirs()
            val f = fileFor(details.item.id)
            f.writeAtomically(json.encodeToString(Details.serializer(), details))
            val all = dir.listFiles { x -> x.name.endsWith(".json") }.orEmpty()
            if (all.size > MAX) all.sortedBy { it.lastModified() }.take(all.size - MAX).forEach { it.delete() }
        }
        Unit
    }

    companion object { const val MAX = 300 }
}
