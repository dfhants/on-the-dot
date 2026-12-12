package com.onthedot.ui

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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.onthedot.OnTheDotApp
import com.onthedot.data.AppSettings
import com.onthedot.domain.Format
import com.onthedot.domain.WalkSpeeds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: OnTheDotApp, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var normal by remember { mutableStateOf("") }
    var fast by remember { mutableStateOf("") }
    var run by remember { mutableStateOf("") }
    var refresh by remember { mutableStateOf(0) }
    var keep by remember { mutableStateOf(0) }
    var bypass by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val s = app.repo.settings.first()
        key = s.apiKey
        normal = s.speeds.normal.toString()
        fast = s.speeds.fast.toString()
        run = s.speeds.run.toString()
        bypass = s.bypassCache
        refresh = s.refreshSeconds
        keep = s.keepSeconds
        loaded = true
    }

    fun save() = scope.launch {
        val d = WalkSpeeds()
        fun parse(s: String, def: Double) = s.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.3..10.0 } ?: def
        app.repo.updateSettings {
            it.copy(
                apiKey = key,
                bypassCache = bypass,
                refreshSeconds = refresh,
                keepSeconds = keep,
                speeds = WalkSpeeds(parse(normal, d.normal), parse(fast, d.fast), parse(run, d.run)),
            )
        }
        // So a running notification doesn't wait out the old interval.
        app.live.refreshNow()
        onBack()
    }

    PillScreen(
        pill = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            PillDot(Icons.Default.Check, "Save", enabled = loaded) { save() }
        },
    ) { padding ->
        if (!loaded) return@PillScreen
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = PILL_SPACE),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Choices(Icons.Default.Refresh, "Refresh every", AppSettings.REFRESH_CHOICES, refresh, { "$it s" }) { refresh = it }
            // Labelled with the last thing a train's countdown shows before it goes.
            Choices(Icons.Default.DirectionsSubway, "Keep trains until", AppSettings.KEEP_CHOICES, keep, { Format.countdown(-it.toLong()) }) { keep = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedField("Walk", normal, Modifier.weight(1f)) { normal = it }
                SpeedField("Fast", fast, Modifier.weight(1f)) { fast = it }
                SpeedField("Run", run, Modifier.weight(1f)) { run = it }
            }
            // Rarely changed, so last.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bypass TfL cache", Modifier.weight(1f))
                Switch(checked = bypass, onCheckedChange = { bypass = it })
            }
            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim() },
                label = { Text("TfL API key (optional)") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun Choices(icon: ImageVector, description: String, choices: List<Int>, chosen: Int, label: (Int) -> String, onChoose: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, description)
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            choices.forEachIndexed { i, s ->
                SegmentedButton(
                    selected = chosen == s,
                    onClick = { onChoose(s) },
                    shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                    icon = {},
                ) { Text(label(s), maxLines = 1) }
            }
        }
    }
}

@Composable
private fun SpeedField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }.take(5)) },
        label = { Text(label) },
        suffix = { Text("m/s") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}
