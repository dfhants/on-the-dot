package com.onthedot.live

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
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.onthedot.MainActivity
import com.onthedot.R
import com.onthedot.OnTheDotApp
import com.onthedot.domain.ArrivalProcessor
import com.onthedot.domain.Format
import com.onthedot.domain.Preset
import com.onthedot.domain.WalkAdvice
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
 * The notification is re-rendered every second and re-posted when its text changes: every second
 * while the screen is on, for a live countdown, and once a minute while it is off, to save battery.
 */
class LiveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickJob: Job? = null
    private var locationListener: LocationListener? = null
    private lateinit var app: OnTheDotApp

    private var lastPosted: LiveNotificationText? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = application as OnTheDotApp
        createChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        val hasLocation = hasLocationPermission(this)
        val placeholder = baseBuilder().setContentTitle(getString(R.string.app_name)).setContentText("Fetching arrivals…").build()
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
            // Wake just after the next whole second of server time so the countdown is exact.
            val now = app.live.serverNowMs()
            delay(1000 - Math.floorMod(now, 1000L) + 20)
        }
    }

    private fun render(preset: Preset): LiveNotificationText {
        val live = app.live
        val st = live.state.value
        val nowElapsed = SystemClock.elapsedRealtime()
        val serverNow = live.serverNowMs()
        val trains = if (st.presetId == preset.id) {
            st.trains.filter { it.certain && it.expectedArrivalMs - serverNow >= -ArrivalProcessor.EXPIRED_GRACE_MS }
        } else {
            emptyList()
        }
        val disruption = st.statuses.filter { it.lineId in preset.effectiveLineIds && !it.isGoodService }
            .sortedByDescending { it.isSevere }.firstOrNull()
        return LiveNotificationText.of(
            trip = Format.tripLabel(preset),
            trains = trains,
            serverNowMs = serverNow,
            paces = WalkAdvice.evaluate(preset, trains, live.location.value, live.settings.value.speeds, serverNow),
            problem = when {
                st.lastSuccessElapsedMs == null -> st.error?.let { LiveNotificationText.Problem(it, true) }
                st.isStale(nowElapsed, live.settings.value) -> LiveNotificationText.Problem("Out of date", true)
                // Delays are already in the times, so they only matter when there are none.
                trains.isEmpty() -> disruption?.let { LiveNotificationText.Problem("${it.lineName}: ${it.description}", it.isSevere) }
                else -> null
            },
            dark = resources.configuration.isNightModeActive(),
            seconds = getSystemService(PowerManager::class.java).isInteractive,
        )
    }

    private fun Configuration.isNightModeActive() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun maybePost(r: LiveNotificationText) {
        if (r == lastPosted) return
        lastPosted = r
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, build(r))
    }

    internal fun build(r: LiveNotificationText): Notification = baseBuilder()
        .setContentTitle(r.title)
        .setContentText(r.detail)
        .setSubText(r.trip)
        .setCustomContentView(r.views(packageName))
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .build()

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
            .setColor(0xFF0019A8.toInt())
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
        val listener = LocationListener { loc: Location -> app.live.location.value = loc.toLatLon() }
        try {
            // Seed with a recent fix so advice appears straight away.
            lm.recentFix(maxAgeMs = 2 * 60_000)?.let { app.live.location.value = it }
            lm.bestProviders().forEach { lm.requestLocationUpdates(it, 5_000L, 5f, listener, Looper.getMainLooper()) }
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
        const val ACTION_STOP = "com.onthedot.STOP"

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
