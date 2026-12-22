package app.materialbox.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Key/value storage for preferences (String, Boolean, Long, Set<String>), so shared code such as
 * sync works on the phone (DataStore) and on the desktop (a JSON file) alike.
 */
interface PrefStore {
    val data: Flow<Map<String, Any>>
    suspend fun edit(block: (MutableMap<String, Any>) -> Unit)
}

/** A typed name for a preference, in the style of DataStore keys. */
class PrefKey<T>(val name: String)

fun stringKey(name: String) = PrefKey<String>(name)
fun booleanKey(name: String) = PrefKey<Boolean>(name)
fun longKey(name: String) = PrefKey<Long>(name)
fun stringSetKey(name: String) = PrefKey<Set<String>>(name)

@Suppress("UNCHECKED_CAST")
operator fun <T> Map<String, Any>.get(key: PrefKey<T>): T? = when (val v = this[key.name]) {
    is Int -> v.toLong() as T // a whole number may come back as Int from some stores
    else -> v as T?
}

operator fun <T : Any> MutableMap<String, Any>.set(key: PrefKey<T>, value: T) { this[key.name] = value }

fun MutableMap<String, Any>.remove(key: PrefKey<*>) { remove(key.name) }

/**
 * One preference, emitted only when it changes. Stores publish every edit (playback progress is
 * saved every few seconds), so without this each saved second would make every setting and list
 * decode itself again.
 */
fun <T : Any> PrefStore.value(key: PrefKey<T>): Flow<T?> = data.map { it[key] }.distinctUntilChanged()
