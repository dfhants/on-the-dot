package com.tubetimes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.tubetimes.BuildConfig
import com.tubetimes.TubeApp
import com.tubetimes.domain.WalkSpeeds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: TubeApp, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var normal by remember { mutableStateOf("") }
    var fast by remember { mutableStateOf("") }
    var run by remember { mutableStateOf("") }
    var bypass by remember { mutableStateOf(true) }
    var saved by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val s = app.repo.settings.first()
        key = s.apiKey
        normal = s.speeds.normal.toString()
        fast = s.speeds.fast.toString()
        run = s.speeds.run.toString()
        bypass = s.bypassCache
        loaded = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("TfL API key", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim(); saved = false },
                label = { Text("app_key (optional)") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                buildString {
                    append("Optional. Without a key TfL applies a lower anonymous rate limit; a key allows 500 requests a minute. ")
                    append("The app makes about 5 a minute. ")
                    append(
                        if (BuildConfig.TFL_APP_KEY.isNotBlank()) "A build-time key is set and is used when this is blank."
                        else "No build-time key is set.",
                    )
                },
                style = MaterialTheme.typography.bodySmall,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bypass TfL cache", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "TfL's CDN can serve arrivals up to 60 s old. This adds a unique parameter to each poll so every request gets fresh data.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = bypass, onCheckedChange = { bypass = it; saved = false })
            }

            Text("Walking speeds (metres per second)", style = MaterialTheme.typography.titleMedium)
            SpeedField("Normal", normal) { normal = it; saved = false }
            SpeedField("Fast", fast) { fast = it; saved = false }
            SpeedField("Running", run) { run = it; saved = false }
            Text(
                "Walking time = straight-line distance × 1.3 ÷ speed + the station's allowance.",
                style = MaterialTheme.typography.bodySmall,
            )

            Button(onClick = {
                val d = WalkSpeeds()
                fun parse(s: String, def: Double) = s.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.3..10.0 } ?: def
                scope.launch {
                    app.repo.updateSettings {
                        it.copy(
                            apiKey = key,
                            bypassCache = bypass,
                            speeds = WalkSpeeds(parse(normal, d.normal), parse(fast, d.fast), parse(run, d.run)),
                        )
                    }
                    saved = true
                }
            }) { Text("Save") }
            if (saved) Text("Saved.", color = GoodGreen)
        }
    }
}

@Composable
private fun SpeedField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }.take(5)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
