package app.materialbox.data

import app.materialbox.common.attempt
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/** The installed Stremio addons: their manifest URLs, with a copy of each manifest. */
class AddonRepository(private val store: PrefStore, private val client: StremioClient) : AddonSource {
    private val urlsKey = stringSetKey("addon_urls")
    private fun manifestKey(url: String) = stringKey(MANIFEST + url)

    override val addons: Flow<List<InstalledAddon>> = store.data
        .map { prefs -> prefs[urlsKey].orEmpty().sorted().map { it to prefs[manifestKey(it)] } }
        .distinctUntilChanged()
        .map { list ->
            list.mapNotNull { (url, raw) ->
                raw?.let { attempt { client.json.decodeFromString(StremioManifest.serializer(), it) }.getOrNull() }
                    ?.let { InstalledAddon(url, it) }
            }
        }

    /** Fetches and validates the manifest, then installs it. Returns the addon's name. */
    suspend fun add(input: String): String {
        val url = StremioClient.normalizeManifestUrl(input)
        val (manifest, raw) = client.manifest(url)
        if (listOf("catalog", "meta", "stream").all { manifest.resource(it) == null }) {
            throw IOException("${manifest.name} provides no catalogs, details or streams" +
                " (if it's configurable, copy the URL from its configuration page)")
        }
        store.edit {
            it[urlsKey] = it[urlsKey].orEmpty() + url
            it[manifestKey(url)] = raw
        }
        return manifest.name
    }

    suspend fun remove(url: String) = store.edit {
        it[urlsKey] = it[urlsKey].orEmpty() - url
        it.remove(manifestKey(url))
    }

    /**
     * After a sync changed the addon list: downloads manifests this device doesn't have yet and
     * forgets ones no longer installed.
     */
    suspend fun syncManifests() {
        val prefs = store.data.first()
        val urls = prefs[urlsKey].orEmpty()
        val stale = prefs.keys.filter { it.startsWith(MANIFEST) && it.removePrefix(MANIFEST) !in urls }
        val fetched = urls.filter { prefs[manifestKey(it)] == null }
            .mapNotNull { url -> attempt { url to client.manifest(url).second }.getOrNull() }
        if (stale.isEmpty() && fetched.isEmpty()) return
        store.edit { p ->
            stale.forEach { p.remove(it) }
            fetched.forEach { (url, raw) -> p[manifestKey(url)] = raw }
        }
    }

    /** Re-downloads manifests so configuration changes on the addon's site are picked up. */
    suspend fun refresh() {
        for (url in store.data.first()[urlsKey].orEmpty()) {
            val raw = attempt { client.manifest(url).second }.getOrNull() ?: continue
            store.edit { it[manifestKey(url)] = raw }
        }
    }

    private companion object { const val MANIFEST = "manifest:" }
}
