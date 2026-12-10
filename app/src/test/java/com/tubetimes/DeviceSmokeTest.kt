package com.tubetimes

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.tubetimes.live.LiveService
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * Opt-in (./gradlew test -PtflLive=true): runs the real activity and service under Robolectric
 * against live TfL data. Writes screenshots to app/build/ui/. Not a substitute for a phone:
 * Robolectric does not render notifications or provide location.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeviceSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun live() = assumeTrue(System.getProperty("tfl.live") == "true")

    @Test
    fun homeScreenShowsLiveArrivals() {
        live()
        val deadline = System.currentTimeMillis() + 30_000
        var ok = false
        while (!ok && System.currentTimeMillis() < deadline) {
            Thread.sleep(250)
            compose.mainClock.advanceTimeBy(250)
            shadowOf(Looper.getMainLooper()).idle()
            ok = compose.onAllNodesWithText("Updated", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText(":", substring = true).fetchSemanticsNodes().size > 2
        }
        save("home.png")
        assertTrue("home screen never showed live data", ok)

        // Simulate the service's location fix ~500 m north of Stockwell to render walk verdicts.
        val app = ApplicationProvider.getApplicationContext<TubeApp>()
        app.live.location.value = com.tubetimes.domain.LatLon(51.4767, -0.1226)
        repeat(4) {
            Thread.sleep(100)
            compose.mainClock.advanceTimeBy(250)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(compose.onAllNodesWithText("away", substring = true).fetchSemanticsNodes().isNotEmpty())
        save("home_walk.png")
    }

    @Test
    fun serviceNotificationText() {
        live()
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val controller = Robolectric.buildService(LiveService::class.java).create().startCommand(0, 1)
        val nm = app.getSystemService(NotificationManager::class.java)
        var title: String? = null
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            Thread.sleep(200)
            val n = shadowOf(nm).allNotifications.firstOrNull() ?: continue
            title = n.extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString()
            if (title != null && title.contains("min") || title?.contains("Due") == true) break
        }
        println("Notification title: $title")
        val n = shadowOf(nm).allNotifications.first()
        println("Notification text: ${n.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)}")
        println("Actions: ${n.actions?.joinToString { it.title }}")
        assertTrue(title!!, Regex("^Stockwell, Northern & Victoria: ((Due|\\d+)(, )?)+( min)?( · .*)?$").matches(title))
        assertTrue(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.actions.any { it.title == "Stop" })
        controller.destroy()
    }

    private fun save(name: String) {
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        val dir = File("build/ui").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
