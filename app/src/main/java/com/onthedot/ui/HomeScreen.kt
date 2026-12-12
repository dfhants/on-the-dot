package com.onthedot.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.onthedot.OnTheDotApp
import com.onthedot.domain.Format
import com.onthedot.domain.LineStatus
import com.onthedot.domain.Lines
import com.onthedot.domain.Preset
import com.onthedot.domain.Timetabled
import com.onthedot.domain.Train
import com.onthedot.domain.Trips
import com.onthedot.live.LiveService
import com.onthedot.live.currentLocation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Favourite trips, each with its trains (swipe across for later ones) and a live notification bell.
 * Each starts from the end you are nearer, and the ones starting nearest to you come first. Tap one to edit or delete it.
 */
@Composable
fun HomeScreen(
    app: OnTheDotApp,
    deleted: Preset?,
    onUndoDelete: () -> Unit,
    onDeleteFinal: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Preset) -> Unit,
    onSettings: () -> Unit,
) {
    val live = app.live
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val favourites by app.repo.presets.collectAsStateWithLifecycle(null)
    val selected by app.repo.selectedPreset.collectAsStateWithLifecycle(null)
    // A fresh fix each time the app is opened.
    val location by remember { currentLocation(context.applicationContext) }.collectAsStateWithLifecycle(null)
    val settings by live.settings.collectAsStateWithLifecycle()
    val board by live.board.collectAsStateWithLifecycle()
    val serviceRunning by live.serviceRunning.collectAsStateWithLifecycle()
    val elapsed = rememberElapsedTicker()
    val serverNow = live.clock.serverNowMs(elapsed, System.currentTimeMillis())
    // Checked every 2 s, so the bell recovers soon after notifications are allowed.
    val notificationsOn = remember(elapsed / 2_000) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    // The notification takes over from here. Waits until it is up, as Android may refuse to start it from a
    // closed app, and stays open if notifications are off, to show that.
    fun closeOnceLive() = scope.launch {
        val up = withTimeoutOrNull(3_000) { live.serviceRunning.first { it } } != null
        if (up && NotificationManagerCompat.from(context).areNotificationsEnabled()) (context as? Activity)?.moveTaskToBack(true)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        LiveService.start(context)
        closeOnceLive()
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(deleted) {
        val trip = deleted ?: return@LaunchedEffect
        val result = snackbar.showSnackbar("${trip.stationName} → ${trip.destinationName}", "Undo", duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onUndoDelete()
        onDeleteFinal()
    }

    LaunchedEffect(favourites, location) {
        val saved = favourites ?: return@LaunchedEffect
        val here = location ?: return@LaunchedEffect
        saved.forEach { trip ->
            // The notification is for a train you may already be on, so its trip stays as it is.
            if (live.serviceRunning.value && trip.id == selected?.id) return@forEach
            val facing = Trips.facingYou(app.network, trip, saved, here)
            if (facing != trip) app.repo.replacePreset(trip.id, facing)
        }
    }

    val owner = LocalLifecycleOwner.current
    // Settling a direction doesn't need new trains.
    LaunchedEffect(favourites?.map { it.copy(nearEnd = null) }, owner) {
        val trips = favourites?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { live.pollBoard(trips) }
    }

    PillScreen(
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(
                    action = { TextButton(onClick = data::performAction) { Text("Undo", color = MaterialTheme.colorScheme.inversePrimary) } },
                    modifier = Modifier.padding(12.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.Delete, "Deleted", Modifier.size(20.dp))
                        Text(data.visuals.message, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        pill = {
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
            favourites?.takeIf { it.isNotEmpty() }?.let { trips ->
                RefreshButton(bad = board.error != null || board.isStale(trips, elapsed, settings)) { live.refreshBoard() }
            }
            PillDot(Icons.Default.Add, "Add favourite", onClick = onAdd)
        },
    ) { padding ->
        val saved = favourites ?: return@PillScreen
        val trips = remember(saved, location) { Trips.nearestFirst(saved, location) }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = PILL_SPACE),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            board.error?.let { item { Text(it, color = StaleRed, style = MaterialTheme.typography.bodySmall) } }
            items(trips, key = { it.id }) { p ->
                FavouriteCard(
                    trip = p,
                    // Null until the first answer from TfL.
                    trains = board.trips[p.id]?.trains?.let { Timetabled.shown(it, board.statuses.values, serverNow, settings.keepMs) },
                    disrupted = p.effectiveLineIds.mapNotNull { board.statuses[it] }.filterNot { it.isGoodService },
                    live = serviceRunning && selected?.id == p.id,
                    serverNow = serverNow,
                    notificationsOn = notificationsOn,
                    onBell = { on ->
                        when {
                            !on -> LiveService.stop(context)
                            // Already running for another card: it follows the selection.
                            serviceRunning -> scope.launch {
                                app.repo.select(p)
                                closeOnceLive()
                            }
                            else -> scope.launch {
                                app.repo.select(p)
                                permissionLauncher.launch(
                                    buildList {
                                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                                    }.toTypedArray(),
                                )
                            }
                        }
                    },
                    onFlip = remember(p, saved) { Trips.flipped(app.network, p, saved) }?.let { { scope.launch { app.repo.replacePreset(p.id, it) } } },
                    onEdit = { onEdit(p) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

private fun openNotificationSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FavouriteCard(
    trip: Preset,
    trains: List<Train>?,
    disrupted: List<LineStatus>,
    live: Boolean,
    notificationsOn: Boolean,
    serverNow: Long,
    onBell: (Boolean) -> Unit,
    /** Null if it can't be turned round. */
    onFlip: (() -> Unit)?,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Edit", onClick = onEdit)
                .padding(start = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TripName(trip, Modifier.weight(1f))
                if (live && !notificationsOn) {
                    IconButton(onClick = { openNotificationSettings(context) }) {
                        Icon(Icons.Default.NotificationsOff, "Notifications are off. Open settings", tint = StaleRed)
                    }
                }
                onFlip?.let {
                    IconButton(onClick = it) {
                        Icon(Icons.Default.SwapHoriz, "Reverse direction", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconToggleButton(checked = live, onCheckedChange = onBell) {
                    Icon(
                        if (live) Icons.Default.NotificationsActive else Icons.Outlined.Notifications,
                        if (live) "Stop live notification" else "Start live notification",
                    )
                }
            }
            when {
                trains == null -> Text("–", color = MaterialTheme.colorScheme.onSurfaceVariant)
                trains.isEmpty() -> Text("No trains", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    val scroll = rememberLazyListState()
                    LazyRow(Modifier.fadingEdges(scroll), state = scroll, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(trains, key = { it.key }) {
                            NextTrain(it, Math.floorDiv(it.expectedArrivalMs - serverNow, 1000L), Modifier.width(104.dp))
                        }
                    }
                }
            }
            if (disrupted.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    disrupted.forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            LineDot(s.lineId)
                            val colour = if (s.isSevere) StaleRed else Amber
                            Icon(Icons.Default.Warning, s.lineName, Modifier.size(16.dp), tint = colour)
                            Text(s.shortDescription, color = colour, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NextTrain(train: Train, secondsLeft: Long, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.clip(MaterialTheme.shapes.extraSmall)) {
            train.lineIds.forEach { Box(Modifier.width(4.dp).height((36 / train.lineIds.size).dp).background(Color(Lines.colour(it)))) }
        }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Format.countdown(secondsLeft), fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    color = if (secondsLeft < 0) StaleRed else Color.Unspecified,
                )
                if (train.scheduled) {
                    Icon(Icons.Default.Schedule, "From the timetable", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (!train.certain) {
                    // As tall as the capitals beside it, and centred on them: they sit a little above the middle of the line.
                    Icon(Icons.AutoMirrored.Filled.HelpOutline, "May not go to your destination", Modifier.offset(y = (-0.5).dp).size(12.dp), tint = Amber)
                }
                Text(
                    // "Hammersmith (H&C Line)" doesn't fit; the line colour says which.
                    train.destination.substringBefore(" ("), Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
