package app.materialbox.data

import androidx.datastore.preferences.preferencesDataStore
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "materialbox")

/** The phone's DataStore seen as a [PrefStore]; only entries an edit changed are rewritten. */
class DataStorePrefStore(private val ds: DataStore<Preferences>) : PrefStore {
    override val data: Flow<Map<String, Any>> = ds.data.map { p -> p.asMap().mapKeys { it.key.name } }

    override suspend fun edit(block: (MutableMap<String, Any>) -> Unit) {
        ds.edit { p ->
            val before = p.asMap().mapKeys { it.key.name }
            val after = before.toMutableMap().also(block)
            fun drop(name: String) {
                p.asMap().keys.filter { it.name == name }.forEach { @Suppress("UNCHECKED_CAST") p.remove(it as Preferences.Key<Any>) }
            }
            for (name in before.keys - after.keys) drop(name)
            for ((name, v) in after) {
                if (before[name] == v) continue
                drop(name)
                when (v) {
                    is String -> p[stringPreferencesKey(name)] = v
                    is Boolean -> p[booleanPreferencesKey(name)] = v
                    is Long -> p[longPreferencesKey(name)] = v
                    is Int -> p[intPreferencesKey(name)] = v
                    is Float -> p[floatPreferencesKey(name)] = v
                    is Double -> p[doublePreferencesKey(name)] = v
                    is Set<*> -> p[stringSetPreferencesKey(name)] = v.map { it.toString() }.toSet()
                }
            }
        }
    }
}
