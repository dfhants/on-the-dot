package com.tubetimes.ui

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubetimes.TubeApp
import com.tubetimes.domain.Advice
import com.tubetimes.domain.ArrivalProcessor
import com.tubetimes.domain.Format
import com.tubetimes.domain.LineStatus
import com.tubetimes.domain.Lines
import com.tubetimes.domain.Preset
import com.tubetimes.domain.Train
import com.tubetimes.domain.Verdict
import com.tubetimes.domain.WalkAdvice
import com.tubetimes.live.LiveService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun rememberElapsedTicker(periodMs: Long = 200): Long {
    val v by produceState(SystemClock.elapsedRealtime()) {
        while (true) {
            delay(periodMs)
            value = SystemClock.elapsedRealtime()
        }
    }
    return v
}

fun presetLabel(p: Preset): String = buildString {
    append(Lines.shortStationName(p.stationName))
    if (p.lineIds.isNotEmpty() && p.lineIds.size < p.stationLineIds.size) {
        append(" · ").append(p.lineIds.joinToString("/") { Lines.name(it) })
    }
    p.filter?.let { append(" · ").append(it.label()) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: TubeApp, onManagePresets: () -> Unit, onAddPreset: () -> Unit, onSettings: () -> Unit) {
    val live = app.live
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val presets by app.repo.presets.collectAsStateWithLifecycle(emptyList())
    val selected by app.repo.selectedPreset.collectAsStateWithLifecycle(null)
    val state by live.state.collectAsStateWithLifecycle()
    val settings by live.settings.collectAsStateWithLifecycle()
    val location by live.location.collectAsStateWithLifecycle()
    val serviceRunning by live.serviceRunning.collectAsStateWithLifecycle()
    val elapsed = rememberElapsedTicker()
    val serverNow = live.clock.serverNowMs(elapsed, System.currentTimeMillis())

    var permissionNote by remember { mutableStateOf<String?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val notesDenied = Build.VERSION.SDK_INT >= 33 && result[Manifest.permission.POST_NOTIFICATIONS] == false
        val locDenied = result[Manifest.permission.ACCESS_FINE_LOCATION] == false
        permissionNote = listOfNotNull(
            if (notesDenied) "Notifications are off, so the live countdown won't show. Turn them on in system settings." else null,
            if (locDenied) "Location is off, so there's no walk advice." else null,
        ).joinToString(" ").ifBlank { null }
        LiveService.start(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tube Times") },
                actions = {
                    IconButton(onClick = { live.refreshNow() }) { Icon(Icons.Default.Refresh, "Refresh") }
                    IconButton(onClick = onManagePresets) { Icon(Icons.Default.Edit, "Manage presets") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
    ) { padding ->
        val preset = selected
        val trains = if (preset != null && state.presetId == preset.id) {
            state.trains.filter { it.expectedArrivalMs - serverNow >= -ArrivalProcessor.EXPIRED_GRACE_MS }
        } else {
            emptyList()
        }
        val advice = preset?.let { WalkAdvice.evaluate(it, trains, location, settings.speeds, serverNow) }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(presets, key = { it.id }) { p ->
                        FilterChip(
                            selected = p.id == preset?.id,
                            onClick = { scope.launch { app.repo.select(p.id) } },
                            label = { Text(presetLabel(p)) },
                        )
                    }
                    item {
                        AssistChip(onClick = onAddPreset, label = { Text("Add") }, leadingIcon = { Icon(Icons.Default.Add, null) })
                    }
                }
            }
            if (preset == null) {
                item { Text("Add a preset to get started.", Modifier.padding(16.dp)) }
                return@LazyColumn
            }
            item { StatusBanner(preset, state.statuses) }
            item {
                FreshnessRow(
                    fetchAgeMs = state.fetchAgeMs(elapsed),
                    stale = state.isStale(elapsed),
                    error = state.error,
                    loading = state.loading,
                    cacheAge = state.cacheAgeSeconds,
                    driftMs = live.clock.phoneDriftMs(elapsed, System.currentTimeMillis()),
                )
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (serviceRunning) {
                        OutlinedButton(onClick = { LiveService.stop(context) }) { Text("Stop live notification") }
                    } else {
                        Button(onClick = {
                            val perms = buildList {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            permissionLauncher.launch(perms.toTypedArray())
                        }) { Text("Start live notification") }
                    }
                }
                permissionNote?.let {
                    Text(it, Modifier.padding(horizontal = 16.dp), color = Amber, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { WalkSummary(advice, serviceRunning, location != null) }
            if (trains.isEmpty() && !state.loading) {
                item {
                    Text(
                        if (state.error != null) "No data yet." else "No trains predicted.",
                        Modifier.padding(16.dp),
                    )
                }
            }
            itemsIndexed(trains, key = { _, t -> t.key }) { i, t ->
                TrainRow(
                    train = t,
                    secondsLeft = Math.floorDiv(t.expectedArrivalMs - serverNow, 1000L),
                    verdict = advice?.verdicts?.getOrNull(i),
                    highlight = advice != null && advice.firstCatchable == i,
                )
            }
        }
    }
}

@Composable
private fun StatusBanner(preset: Preset, statuses: List<LineStatus>) {
    val relevant = statuses.filter { it.lineId in preset.effectiveLineIds }
    if (relevant.isEmpty()) return
    val bad = relevant.filterNot { it.isGoodService }
    val colour = if (bad.isEmpty()) GoodGreen else Amber
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = colour.copy(alpha = 0.12f)),
    ) {
        Column(Modifier.padding(12.dp)) {
            if (bad.isEmpty()) {
                Text("Good service on ${Format.linesLabel(relevant.map { it.lineId })}", color = colour, fontWeight = FontWeight.SemiBold)
            } else {
                bad.forEach { s ->
                    Text("${s.lineName}: ${s.description}", color = colour, fontWeight = FontWeight.SemiBold)
                    s.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(4.dp))
                }
                val good = relevant.filter { it.isGoodService }
                if (good.isNotEmpty()) {
                    Text("Good service on ${Format.linesLabel(good.map { it.lineId })}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun FreshnessRow(fetchAgeMs: Long?, stale: Boolean, error: String?, loading: Boolean, cacheAge: Long?, driftMs: Long?) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        val text = when {
            fetchAgeMs == null && loading -> "Fetching…"
            fetchAgeMs == null -> "Not updated yet"
            else -> "Updated ${fetchAgeMs / 1000}s ago" + (cacheAge?.takeIf { it > 0 }?.let { " (TfL cache ${it}s)" } ?: "")
        }
        Text(
            if (stale && fetchAgeMs != null) "Stale: $text" else text,
            color = if (stale && fetchAgeMs != null) StaleRed else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (stale) FontWeight.SemiBold else FontWeight.Normal,
            style = MaterialTheme.typography.bodyMedium,
        )
        error?.let { Text(it, color = StaleRed, style = MaterialTheme.typography.bodySmall) }
        driftMs?.let {
            if (kotlin.math.abs(it) >= 500) {
                val dir = if (it > 0) "fast" else "slow"
                Text(
                    "Phone clock is %.1f s %s; countdowns are corrected.".format(kotlin.math.abs(it) / 1000.0, dir),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WalkSummary(advice: Advice?, serviceRunning: Boolean, hasLocation: Boolean) {
    val text = when {
        advice != null -> "${Format.distance(advice.distanceM)} away · walk ${Format.duration(advice.times.normalSeconds)}" +
            " · fast ${Format.duration(advice.times.fastSeconds)} · run ${Format.duration(advice.times.runSeconds)}"
        serviceRunning && !hasLocation -> "Waiting for your location…"
        else -> "Walk advice uses your location only while the live notification is running."
    }
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
}

private fun verdictColour(v: Verdict): Color = when (v) {
    Verdict.STROLL -> GoodGreen
    Verdict.WALK_FAST -> Amber
    Verdict.RUN_OR_WAIT -> StaleRed
    Verdict.MISSED -> Color.Gray
}

@Composable
private fun TrainRow(train: Train, secondsLeft: Long, verdict: Verdict?, highlight: Boolean) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .then(if (highlight) Modifier.border(2.dp, verdictColour(verdict!!), shape) else Modifier)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), shape)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            train.lineIds.forEach { id ->
                Box(Modifier.width(6.dp).height((36 / train.lineIds.size).dp).background(Color(Lines.colour(id))))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(train.destination, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(
                train.lineIds.joinToString(" / ") { Lines.name(it) },
                train.platformName.ifBlank { null },
                train.towards?.takeIf { it.contains(" via ") }?.substringAfter(" via ")?.let { "via $it" },
            ).joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (verdict != null) {
                Text(
                    if (highlight) "${verdict.label} ← catch this one" else verdict.label,
                    color = verdictColour(verdict),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                Format.appCountdown(secondsLeft),
                fontFamily = FontFamily.Monospace,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(Format.clockTime(train.expectedArrivalMs), style = MaterialTheme.typography.bodySmall)
        }
    }
}
