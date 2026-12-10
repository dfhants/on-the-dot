package com.tubetimes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.tubetimes.TubeApp

/** Screens: "home", "presets", "settings", "edit:" (new) or "edit:<id>". */
@Composable
fun AppRoot(app: TubeApp) {
    var screen by rememberSaveable { mutableStateOf("home") }
    BackHandler(enabled = screen != "home") {
        screen = if (screen.startsWith("edit:")) "presets" else "home"
    }
    when {
        screen == "home" -> HomeScreen(
            app = app,
            onManagePresets = { screen = "presets" },
            onAddPreset = { screen = "edit:" },
            onSettings = { screen = "settings" },
        )
        screen == "presets" -> PresetsScreen(
            app = app,
            onBack = { screen = "home" },
            onEdit = { id -> screen = "edit:$id" },
        )
        screen.startsWith("edit:") -> EditPresetScreen(
            app = app,
            presetId = screen.removePrefix("edit:").ifBlank { null },
            onDone = { screen = "presets" },
        )
        screen == "settings" -> SettingsScreen(app = app, onBack = { screen = "home" })
    }
}
