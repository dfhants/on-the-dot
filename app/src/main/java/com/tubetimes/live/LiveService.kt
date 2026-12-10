package com.tubetimes.live

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tubetimes.MainActivity
import com.tubetimes.R
import com.tubetimes.TubeApp
import com.tubetimes.domain.ArrivalProcessor
import com.tubetimes.domain.Format
import com.tubetimes.domain.LatLon
import com.tubetimes.domain.Preset
import com.tubetimes.domain.WalkAdvice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service behind the live notification.
 *
 * The notification is re-rendered every second but only re-posted when its text changes, so it
 * updates the moment a whole minute ticks over (not up to a minute late) and never more often
 * than once every [MIN_POST_GAP_MS]. In practice that is a few posts a minute.
 */
class LiveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickJob: Job? = null
    private var locationListener: LocationListener? = null
    private lateinit var app: TubeApp

    private var lastPosted: Rendered? = null
    private var lastPostElapsed = 0L

    private data class Rendered(val title: String, val text: String, val chip: String, val stale: Boolean)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = application as TubeApp
        createChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        val hasLocation = hasLocationPermission(this)
        val placeholder = baseBuilder().setContentTitle("Tube Times").setContentText("Fetching arrivals…").build()
        var types = 0
        if (Build.VERSION.SDK_INT >= 34) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (hasLocation && Build.VERSION.SDK_INT >= 29) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, placeholder, types)
        } catch (e: Exception) {
            // E.g. ForegroundServiceStartNotAllowedException if started from the background.
            stopSelf()
            return START_NOT_STICKY
        }
        app.live.acquire(TAG)
        app.live.serviceRunning.value = true
        if (hasLocation) startLocation()
        if (tickJob == null) tickJob = scope.launch { tickLoop() }
        app.live.refreshNow()
        return START_NOT_STICKY
    }

    private suspend fun tickLoop() {
        while (scope.isActive) {
            val preset = app.repo.selectedPreset.first()
            if (preset != null) maybePost(render(preset))
            // Wake just after the next whole second of server time so minute changes are prompt.
            val now = app.live.serverNowMs()
            delay(1000 - Math.floorMod(now, 1000L) + 20)
        }
    }

    private fun render(preset: Preset): Rendered {
        val live = app.live
        val st = live.state.value
        val nowElapsed = SystemClock.elapsedRealtime()
        val serverNow = live.serverNowMs()
        val trains = if (st.presetId == preset.id) st.trains.filter { it.expectedArrivalMs - serverNow >= -ArrivalProcessor.EXPIRED_GRACE_MS } else emptyList()
        val secs = trains.map { (it.expectedArrivalMs - serverNow) / 1000 }
        val title = Format.notificationText(preset, secs.take(3), st.statuses)
        val advice = WalkAdvice.evaluate(preset, trains, live.location.value, live.settings.value.speeds, serverNow)
        val stale = st.isStale(nowElapsed)
        val text = buildString {
            when {
                advice == null && live.location.value == null && !hasLocationPermission(this@LiveService) ->
                    append("Location off: no walk advice")
                advice == null -> append("Finding your location…")
                advice.firstCatchable >= 0 -> {
                    val i = advice.firstCatchable
                    append(Format.verdictText(advice.verdicts[i], secs[i]))
                }
                trains.isNotEmpty() -> append("No train you can catch walking")
            }
            if (stale) {
                if (isNotEmpty()) append(" · ")
                // Whole minutes, so the text (and therefore the post) changes at most once a minute.
                append(st.lastSuccessElapsedMs?.let { "Stale: last update ${(nowElapsed - it) / 60_000} min ago" } ?: "Waiting for data")
            }
        }
        val chip = secs.firstOrNull()?.let { if (it < 60) "Due" else "${it / 60} min" } ?: "–"
        return Rendered(title, text, chip, stale)
    }

    private fun maybePost(r: Rendered) {
        val now = SystemClock.elapsedRealtime()
        if (r == lastPosted) return
        if (lastPosted != null && now - lastPostElapsed < MIN_POST_GAP_MS) return
        lastPosted = r
        lastPostElapsed = now
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, build(r))
    }

    private fun build(r: Rendered): Notification {
        val b = baseBuilder()
            .setContentTitle(r.title)
            .setContentText(r.text.ifBlank { null })
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.text.ifBlank { null }).setBigContentTitle(r.title))
            .setSubText(if (r.stale) "Stale" else null)
        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 live updates: ignored by systems that don't support promotion.
            b.setRequestPromotedOngoing(true)
            b.setShortCriticalText(r.chip)
        }
        return b.build()
    }

    private fun baseBuilder(): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LiveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_train)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (locationListener != null) return
        val lm = getSystemService(LocationManager::class.java) ?: return
        val listener = LocationListener { loc: Location -> app.live.location.value = LatLon(loc.latitude, loc.longitude) }
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER)) {
                add(LocationManager.FUSED_PROVIDER)
            } else {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            }
        }
        try {
            // Seed with a recent fix so advice appears straight away.
            providers.mapNotNull { lm.getLastKnownLocation(it) }
                .filter { System.currentTimeMillis() - it.time < 2 * 60_000 }
                .maxByOrNull { it.time }
                ?.let { app.live.location.value = LatLon(it.latitude, it.longitude) }
            providers.forEach { lm.requestLocationUpdates(it, 5_000L, 5f, listener, Looper.getMainLooper()) }
            locationListener = listener
        } catch (e: SecurityException) {
            locationListener = null
        }
    }

    private fun stopLocation() {
        val l = locationListener ?: return
        getSystemService(LocationManager::class.java)?.removeUpdates(l)
        locationListener = null
        app.live.location.value = null
    }

    private fun stopEverything() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopLocation()
        app.live.release(TAG)
        app.live.serviceRunning.value = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "service"
        const val CHANNEL_ID = "live"
        const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "com.tubetimes.STOP"
        const val MIN_POST_GAP_MS = 2_000L

        fun hasLocationPermission(ctx: Context): Boolean =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun createChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Live arrivals", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Ongoing countdown for the selected station"
                    setShowBadge(false)
                },
            )
        }

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, LiveService::class.java))
        fun stop(ctx: Context) = ctx.startService(Intent(ctx, LiveService::class.java).setAction(ACTION_STOP))
    }
}
