package com.tubetimes.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tubetimes.domain.Preset
import com.tubetimes.domain.Seeds
import com.tubetimes.domain.WalkSpeeds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer

data class AppSettings(
    /** Key pasted on the phone. Blank falls back to the build-time key, which may also be blank. */
    val apiKey: String = "",
    val speeds: WalkSpeeds = WalkSpeeds(),
    val bypassCache: Boolean = true,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "tube_times")

class AppRepository(private val context: Context) {
    private object K {
        val presets = stringPreferencesKey("presets_json")
        val selected = stringPreferencesKey("selected_preset")
        val apiKey = stringPreferencesKey("api_key")
        val normal = doublePreferencesKey("speed_normal")
        val fast = doublePreferencesKey("speed_fast")
        val run = doublePreferencesKey("speed_run")
        val bypass = booleanPreferencesKey("bypass_cache")
    }

    private val serializer = ListSerializer(Preset.serializer())

    val presets: Flow<List<Preset>> = context.dataStore.data.map { p ->
        p[K.presets]?.let { runCatching { TflJson.decodeFromString(serializer, it) }.getOrNull() } ?: Seeds.all
    }.distinctUntilChanged()

    val selectedPreset: Flow<Preset?> = combine(
        presets,
        context.dataStore.data.map { it[K.selected] }.distinctUntilChanged(),
    ) { list, id -> list.firstOrNull { it.id == id } ?: list.firstOrNull() }.distinctUntilChanged()

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = WalkSpeeds()
        AppSettings(
            apiKey = p[K.apiKey].orEmpty(),
            speeds = WalkSpeeds(p[K.normal] ?: d.normal, p[K.fast] ?: d.fast, p[K.run] ?: d.run),
            bypassCache = p[K.bypass] ?: true,
        )
    }.distinctUntilChanged()

    private suspend fun editPresets(transform: (List<Preset>) -> List<Preset>) {
        context.dataStore.edit { p ->
            val current = p[K.presets]?.let { runCatching { TflJson.decodeFromString(serializer, it) }.getOrNull() }
                ?: Seeds.all
            p[K.presets] = TflJson.encodeToString(serializer, transform(current))
        }
    }

    suspend fun savePreset(preset: Preset) = editPresets { list ->
        if (list.any { it.id == preset.id }) list.map { if (it.id == preset.id) preset else it } else list + preset
    }

    suspend fun deletePreset(id: String) = editPresets { list -> list.filterNot { it.id == id } }

    suspend fun movePreset(id: String, delta: Int) = editPresets { list ->
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) list else list.toMutableList().apply { add(j, removeAt(i)) }
    }

    suspend fun select(id: String) {
        context.dataStore.edit { it[K.selected] = id }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val d = WalkSpeeds()
            val cur = AppSettings(
                apiKey = p[K.apiKey].orEmpty(),
                speeds = WalkSpeeds(p[K.normal] ?: d.normal, p[K.fast] ?: d.fast, p[K.run] ?: d.run),
                bypassCache = p[K.bypass] ?: true,
            )
            val n = transform(cur)
            p[K.apiKey] = n.apiKey.trim()
            p[K.normal] = n.speeds.normal
            p[K.fast] = n.speeds.fast
            p[K.run] = n.speeds.run
            p[K.bypass] = n.bypassCache
        }
    }
}
