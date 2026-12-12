package com.onthedot.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.onthedot.OnTheDotApp
import com.onthedot.domain.Preset
import com.onthedot.domain.Trips
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Screens: "home" (favourites), "trip" (add or edit one), "settings". */
@Composable
fun AppRoot(app: OnTheDotApp) {
    var screen by rememberSaveable { mutableStateOf("home") }
    /** The favourite being changed, its stations and its lines, or nothing when adding one. */
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var from by rememberSaveable { mutableStateOf<String?>(null) }
    var to by rememberSaveable { mutableStateOf<String?>(null) }
    var lines by rememberSaveable { mutableStateOf(emptyList<String>()) }
    /** The favourite just deleted and its place in the list, while it can still be undone. */
    var deleted by remember { mutableStateOf<IndexedValue<Preset>?>(null) }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = screen != "home") { screen = "home" }
    when (screen) {
        "trip" -> TripScreen(
            app = app,
            initialFrom = from,
            initialTo = to,
            initialLines = lines,
            onDone = { newFrom, newTo, newLines ->
                scope.launch {
                    val old = editing
                    Trips.of(app.network, app.repo.presets.first(), newFrom, newTo, newLines)?.let {
                        if (old == null) app.repo.savePreset(it) else app.repo.replacePreset(old, it)
                    }
                    app.repo.addRecentStations(newFrom, newTo)
                    screen = "home"
                }
            },
            onDelete = editing?.let { id ->
                {
                    scope.launch {
                        deleted = app.repo.presets.first().withIndex().firstOrNull { it.value.id == id }
                        app.repo.deletePreset(id)
                        screen = "home"
                    }
                }
            },
            onBack = { screen = "home" },
        )
        "settings" -> SettingsScreen(app = app, onBack = { screen = "home" })
        // Also covers a screen name restored from an older version.
        else -> HomeScreen(
            app = app,
            deleted = deleted?.value,
            onUndoDelete = { deleted?.let { (index, trip) -> scope.launch { app.repo.restorePreset(trip, index) } } },
            onDeleteFinal = { deleted = null },
            onAdd = { deleted = null; editing = null; from = null; to = null; lines = emptyList(); screen = "trip" },
            onEdit = {
                deleted = null
                editing = it.id
                from = it.stationId
                to = it.destinationId
                lines = ArrayList(it.effectiveLineIds)
                screen = "trip"
            },
            onSettings = { deleted = null; screen = "settings" },
        )
    }
}
