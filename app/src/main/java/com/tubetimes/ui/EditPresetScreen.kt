package com.tubetimes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tubetimes.TubeApp
import com.tubetimes.data.SearchMatchDto
import com.tubetimes.domain.ArrivalProcessor
import com.tubetimes.domain.Lines
import com.tubetimes.domain.PlatformFilter
import com.tubetimes.domain.Preset
import com.tubetimes.domain.Station
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditPresetScreen(app: TubeApp, presetId: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val client = app.live.client

    var loaded by remember { mutableStateOf(presetId == null) }
    var station by remember { mutableStateOf<Station?>(null) }
    val chosenLines = remember { mutableStateListOf<String>() }
    var filter by remember { mutableStateOf<PlatformFilter?>(null) }
    var allowance by remember { mutableStateOf("90") }
    var platforms by remember { mutableStateOf<List<String>>(emptyList()) }

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchMatchDto>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(presetId) {
        if (presetId != null) {
            app.repo.presets.first().firstOrNull { it.id == presetId }?.let { p ->
                station = Station(p.stationId, p.stationName, p.lat, p.lon, p.stationLineIds)
                chosenLines.clear(); chosenLines.addAll(p.effectiveLineIds)
                filter = p.filter
                allowance = p.allowanceSeconds.toString()
            }
            loaded = true
        }
    }

    // Platforms come from live arrivals so the filter options match TfL's naming exactly.
    LaunchedEffect(station?.id) {
        val s = station ?: return@LaunchedEffect
        platforms = try {
            ArrivalProcessor.platforms(client.arrivals(s.id).body)
        } catch (e: IOException) {
            emptyList()
        }
    }

    fun search() {
        val q = query.trim()
        if (q.length < 2) return
        scope.launch {
            busy = true; error = null
            try {
                results = client.search(q).matches.filter { it.id.startsWith("940G") }
                if (results.isEmpty()) error = "No tube stations found for \"$q\"."
            } catch (e: IOException) {
                error = e.message ?: "Search failed"
            }
            busy = false
        }
    }

    fun pick(m: SearchMatchDto) {
        scope.launch {
            busy = true; error = null
            try {
                // Coordinates and lines come from /StopPoint/{id}, not from the search result.
                val sp = client.stopPoint(m.id)
                val lines = sp.lineModeGroups.filter { it.modeName == "tube" }.flatMap { it.lineIdentifier }.distinct()
                station = Station(sp.naptanId ?: m.id, Lines.shortStationName(sp.commonName), sp.lat, sp.lon, lines)
                chosenLines.clear(); chosenLines.addAll(lines)
                filter = null
                results = emptyList()
            } catch (e: IOException) {
                error = e.message ?: "Could not load station"
            }
            busy = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (presetId == null) "New preset" else "Edit preset") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val s = station
            if (s == null) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search tube stations") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
                Button(onClick = { search() }, enabled = !busy) { Text(if (busy) "Searching…" else "Search") }
                results.forEach { m ->
                    Text(
                        Lines.shortStationName(m.name),
                        Modifier.fillMaxWidth().clickable { pick(m) }.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    HorizontalDivider()
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = MaterialTheme.typography.titleLarge)
                        Text("${s.id} · %.5f, %.5f".format(s.lat, s.lon), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { station = null; platforms = emptyList() }) { Text("Change") }
                }

                Text("Lines", style = MaterialTheme.typography.titleMedium)
                s.lineIds.forEach { id ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (id in chosenLines) chosenLines.remove(id) else chosenLines.add(id)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = id in chosenLines, onCheckedChange = null)
                        Text(Lines.name(id), Modifier.padding(start = 8.dp))
                    }
                }

                Text("Direction or platform", style = MaterialTheme.typography.titleMedium)
                val directions = platforms.map(PlatformFilter::directionOf).filter { it.isNotBlank() }.distinct()
                val options = buildList<PlatformFilter?> {
                    add(null)
                    directions.forEach { add(PlatformFilter(PlatformFilter.Kind.DIRECTION, it)) }
                    platforms.forEach { add(PlatformFilter(PlatformFilter.Kind.PLATFORM, it)) }
                    // Keep a saved filter selectable even if no train is currently predicted for it.
                    if (filter != null && filter !in this) add(filter)
                }
                options.forEach { opt ->
                    Row(Modifier.fillMaxWidth().clickable { filter = opt }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = filter == opt, onClick = null)
                        Text(
                            when (opt?.kind) {
                                null -> "Any"
                                PlatformFilter.Kind.DIRECTION -> "All ${opt.value.lowercase()}"
                                PlatformFilter.Kind.PLATFORM -> opt.value
                            },
                            Modifier.padding(start = 8.dp),
                        )
                    }
                }
                if (platforms.isEmpty()) {
                    Text(
                        "Platform options appear once TfL is predicting trains here.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                OutlinedTextField(
                    value = allowance,
                    onValueChange = { allowance = it.filter(Char::isDigit).take(4) },
                    label = { Text("Allowance for gates, escalators and platform (seconds)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(8.dp))
                Button(
                    enabled = chosenLines.isNotEmpty(),
                    onClick = {
                        val p = Preset(
                            id = presetId ?: UUID.randomUUID().toString(),
                            stationId = s.id,
                            stationName = s.name,
                            lat = s.lat,
                            lon = s.lon,
                            lineIds = s.lineIds.filter { it in chosenLines },
                            stationLineIds = s.lineIds,
                            filter = filter,
                            allowanceSeconds = allowance.toIntOrNull() ?: 90,
                        )
                        scope.launch {
                            app.repo.savePreset(p)
                            if (presetId == null) app.repo.select(p.id)
                            onDone()
                        }
                    },
                ) { Text("Save") }
            }
            error?.let { Text(it, color = StaleRed) }
        }
    }
}
