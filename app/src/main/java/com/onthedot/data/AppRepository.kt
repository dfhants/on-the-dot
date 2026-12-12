package com.onthedot.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.onthedot.domain.Preset
import com.onthedot.domain.WalkSpeeds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonArray

data class AppSettings(
    /** Key pasted on the phone. Blank falls back to the build-time key, which may also be blank. */
    val apiKey: String = "",
    val speeds: WalkSpeeds = WalkSpeeds(),
    val bypassCache: Boolean = true,
    /** Time between polls of TfL. */
    val refreshSeconds: Int = 15,
    /** How long a train stays listed past its time, counting below zero. */
    val keepSeconds: Int = 15,
) {
    /** Two missed polls, and never under a minute. */
    val staleAfterMs: Long get() = maxOf(60_000L, refreshSeconds * 2_000L)

    val keepMs: Long get() = keepSeconds * 1_000L

    companion object {
        val REFRESH_CHOICES = listOf(10, 15, 30, 60)
        val KEEP_CHOICES = listOf(0, 15, 30, 60)
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "on_the_dot")

class AppRepository(private val context: Context) {
    private object K {
        val presets = stringPreferencesKey("presets_json")
        val selected = stringPreferencesKey("selected_preset")
        val trip = stringPreferencesKey("trip_json")
        val recent = stringPreferencesKey("recent_stations")
        val apiKey = stringPreferencesKey("api_key")
        val normal = doublePreferencesKey("speed_normal")
        val fast = doublePreferencesKey("speed_fast")
        val run = doublePreferencesKey("speed_run")
        val bypass = booleanPreferencesKey("bypass_cache")
        val refresh = intPreferencesKey("refresh_seconds")
        val keep = intPreferencesKey("keep_seconds")
    }

    private val serializer = ListSerializer(Preset.serializer())

    val presets: Flow<List<Preset>> = context.dataStore.data.map { p ->
        decode(p[K.presets])
    }.distinctUntilChanged()

    /** The trip the live notification shows. */
    val selectedPreset: Flow<Preset?> = combine(
        presets,
        context.dataStore.data.map { it[K.selected] to it[K.trip] }.distinctUntilChanged(),
    ) { list, (id, tripJson) ->
        // A saved trip wins over the stored copy, so edits to it take effect straight away.
        list.firstOrNull { it.id == id }
            ?: tripJson?.let { runCatching { TflJson.decodeFromString(Preset.serializer(), it) }.getOrNull() }
            ?: list.firstOrNull()
    }.distinctUntilChanged()

    /** IDs of stations used in favourites, latest first. Starts as the ones in the current favourites. */
    val recentStations: Flow<List<String>> = context.dataStore.data.map(::recentOf).distinctUntilChanged()

    private fun recentOf(p: Preferences): List<String> = p[K.recent]?.split(',')
        ?: decode(p[K.presets]).flatMap { listOf(it.stationId, it.destinationId) }.distinct()

    suspend fun addRecentStations(vararg ids: String) {
        context.dataStore.edit { p -> p[K.recent] = (ids.toList() + recentOf(p)).distinct().take(MAX_RECENT).joinToString(",") }
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = WalkSpeeds()
        AppSettings(
            apiKey = p[K.apiKey].orEmpty(),
            speeds = WalkSpeeds(p[K.normal] ?: d.normal, p[K.fast] ?: d.fast, p[K.run] ?: d.run),
            bypassCache = p[K.bypass] ?: true,
            refreshSeconds = p[K.refresh] ?: 15,
            keepSeconds = p[K.keep] ?: 15,
        )
    }.distinctUntilChanged()

    private suspend fun editPresets(transform: (List<Preset>) -> List<Preset>) {
        context.dataStore.edit { p ->
            p[K.presets] = TflJson.encodeToString(serializer, transform(decode(p[K.presets])))
        }
    }

    suspend fun savePreset(preset: Preset) = editPresets { list ->
        if (list.any { it.id == preset.id }) list.map { if (it.id == preset.id) preset else it } else list + preset
    }

    /** Swaps one favourite for another in the same place. The live notification follows if it was showing the old one. */
    suspend fun replacePreset(oldId: String, new: Preset) {
        // One edit, so being cancelled can't leave the notification on the old trip.
        context.dataStore.edit { p ->
            val list = decode(p[K.presets]).filter { it.id == oldId || it.id != new.id }.map { if (it.id == oldId) new else it }
            p[K.presets] = TflJson.encodeToString(serializer, list)
            if (p[K.selected] == oldId) {
                p[K.selected] = new.id
                p[K.trip] = TflJson.encodeToString(Preset.serializer(), new)
            }
        }
    }

    suspend fun deletePreset(id: String) = editPresets { list -> list.filterNot { it.id == id } }

    /** Puts a deleted favourite back where it was. */
    suspend fun restorePreset(preset: Preset, index: Int) = editPresets { list ->
        if (list.any { it.id == preset.id }) list else list.toMutableList().apply { add(index.coerceIn(0, size), preset) }
    }

    suspend fun select(trip: Preset) {
        context.dataStore.edit {
            it[K.selected] = trip.id
            it[K.trip] = TflJson.encodeToString(Preset.serializer(), trip)
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val d = WalkSpeeds()
            val cur = AppSettings(
                apiKey = p[K.apiKey].orEmpty(),
                speeds = WalkSpeeds(p[K.normal] ?: d.normal, p[K.fast] ?: d.fast, p[K.run] ?: d.run),
                bypassCache = p[K.bypass] ?: true,
                refreshSeconds = p[K.refresh] ?: 15,
                keepSeconds = p[K.keep] ?: 15,
            )
            val n = transform(cur)
            p[K.apiKey] = n.apiKey.trim()
            p[K.normal] = n.speeds.normal
            p[K.fast] = n.speeds.fast
            p[K.run] = n.speeds.run
            p[K.bypass] = n.bypassCache
            p[K.refresh] = n.refreshSeconds
            p[K.keep] = n.keepSeconds
        }
    }

    companion object {
        private const val MAX_RECENT = 10

        /** Skips favourites that can't be read, such as ones from older versions with no destination. */
        internal fun decode(json: String?): List<Preset> {
            val items = json?.let { runCatching { TflJson.parseToJsonElement(it).jsonArray }.getOrNull() }.orEmpty()
            return items.mapNotNull { runCatching { TflJson.decodeFromJsonElement(Preset.serializer(), it) }.getOrNull() }
        }
    }
}
