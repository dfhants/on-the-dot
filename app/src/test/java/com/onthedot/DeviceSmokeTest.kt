package com.onthedot

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.onthedot.data.AppRepository
import com.onthedot.data.TflJson
import com.onthedot.domain.Preset
import com.onthedot.domain.Train
import com.onthedot.domain.Verdict
import com.onthedot.live.LiveNotificationText
import com.onthedot.live.LiveService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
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

    /** Saved data outlives a test, so start each one from the same trip. */
    @Before
    fun resetTrips() = runBlocking {
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        repo.presets.first().forEach { repo.deletePreset(it.id) }
        repo.savePreset(SampleTrips.barbican)
        repo.select(SampleTrips.stockwell)
    }

    private fun live() = assumeTrue(System.getProperty("tfl.live") == "true")

    @Test
    @Config(qualifiers = "+night")
    fun darkMode() {
        live()
        pumpUntil { shown("Barbican to", substring = true) && compose.onAllNodesWithText("–").fetchSemanticsNodes().isEmpty() && shown(":", substring = true) }
        // Delays come just after the trains, and show below them.
        val board = ApplicationProvider.getApplicationContext<OnTheDotApp>().live.board
        pumpUntil { board.value.statuses.isNotEmpty() }
        repeat(3) { compose.mainClock.advanceTimeBy(250); shadowOf(Looper.getMainLooper()).idle() }
        save("home_dark.png")
    }

    @Test
    fun otherScreens() {
        live()
        pumpUntil { described("Settings") }
        fun darkIcons() = compose.activity.window.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars }
        assertTrue(darkIcons())
        compose.onNodeWithContentDescription("Settings").performClick()
        pumpUntil { shown("Bypass TfL cache") }
        compose.onNodeWithText("15 s").assertIsSelected()
        compose.onNodeWithText("30 s").performClick().assertIsSelected()
        compose.onNodeWithText("-0:15").assertIsSelected()
        compose.onNodeWithText("-0:30").performClick().assertIsSelected()
        save("settings.png")
        assertTrue(darkIcons())
        compose.onNodeWithContentDescription("Save").performClick()
        // Saving goes back home, as it does when editing a favourite.
        pumpUntil { described("Add favourite") }
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        assertEquals(30, runBlocking { repo.settings.first() }.refreshSeconds)
        assertEquals(30, runBlocking { repo.settings.first() }.keepSeconds)
        runBlocking { repo.updateSettings { it.copy(refreshSeconds = 15, keepSeconds = 15) } }
    }

    @Test
    fun favourites() {
        live()
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        pumpUntil { shown("Barbican to", substring = true) }
        compose.onNodeWithContentDescription("Add favourite").performClick()
        pumpUntil { shown("From") && shown("To") }
        search(FROM, "stockw")
        save("trip_from.png")
        pickStation("Stockwell")
        // Choosing the From moves on to the To.
        search(TO, "moor", tap = false)
        pumpUntil { described("Needs a change") }
        save("trip_add.png")
        pickStation("Moorgate")
        tick()
        pumpUntil { shown("Stockwell to Moorgate") && compose.onAllNodesWithText("–").fetchSemanticsNodes().isEmpty() }
        save("home.png")
        // Later trains are reached by swiping a card's trains across.
        val offset = {
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange), useUnmergedTree = true)
                .fetchSemanticsNodes().first().config[SemanticsProperties.HorizontalScrollAxisRange].value()
        }
        assertEquals(0f, offset())
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange), useUnmergedTree = true)[0]
            .performTouchInput { swipeLeft(durationMillis = 400) }
        pumpUntil { offset() > 0f }
        repeat(8) {
            compose.mainClock.advanceTimeBy(250)
            shadowOf(Looper.getMainLooper()).idle()
        }
        save("home_scrolled.png")

        // Changing one end keeps the other, and the card's place.
        fun edit(card: String) {
            compose.onNodeWithText(card).performClick()
            pumpUntil { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
        }
        edit("Stockwell to Moorgate")
        search(TO, "euston")
        pickStation("Euston")
        // Two lines go there. Turn one off; the last one can't be.
        pumpUntil { shown("Victoria") }
        save("trip_edit.png")
        compose.onNodeWithText("Northern").assertIsSelected().performClick()
        compose.onNodeWithText("Northern").assertIsNotSelected()
        compose.onNodeWithText("Victoria").performClick().assertIsSelected()
        save("trip_one_line.png")
        tick()
        pumpUntil { shown("Stockwell to Euston") }
        assertEquals(listOf("victoria"), runBlocking { repo.presets.first() }.last().lineIds)
        // The choice is still there next time.
        edit("Stockwell to Euston")
        compose.onNodeWithText("Northern").assertIsNotSelected()
        search(FROM, "brixton")
        pickStation("Brixton")
        tick()
        pumpUntil { shown("Brixton to Euston") }
        assertEquals(listOf("Barbican", "Brixton"), runBlocking { repo.presets.first() }.map { it.stationName })

        // With no direct train to the old To, it needs a new one. Back leaves the card alone.
        edit("Brixton to Euston")
        search(FROM, "bayswater")
        pickStation("Bayswater")
        compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back").performClick()
        pumpUntil { shown("Brixton to Euston") }

        // Deleting is on the edit screen, and can be undone.
        compose.onNodeWithContentDescription("Add favourite").performClick()
        pumpUntil { shown("From") }
        assertFalse(described("Delete"))
        compose.onNodeWithContentDescription("Back").performClick()
        fun delete(card: String) {
            edit(card)
            compose.onNodeWithContentDescription("Delete").performClick()
            pumpUntil { !shown(card) && shown("Undo") }
        }
        val before = runBlocking { repo.presets.first() }
        val first = "Barbican to King's Cross St. Pancras"
        delete(first)
        repeat(4) { compose.mainClock.advanceTimeBy(250) }
        save("home_deleted.png")
        compose.onNodeWithText("Undo").performClick()
        pumpUntil { shown(first) && !shown("Undo") }
        assertEquals(before, runBlocking { repo.presets.first() })
        delete("Brixton to Euston")
        assertEquals(listOf(SampleTrips.barbican), runBlocking { repo.presets.first() })
    }

    /** Starting the live notification closes the app. Stopping it doesn't. */
    @Test
    fun bellClosesTheApp() {
        live()
        val app = ApplicationProvider.getApplicationContext<OnTheDotApp>()
        shadowOf(app as Application).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        fun closed() = shadowOf(compose.activity).isTaskMovedToBack
        pumpUntil { described("Start live notification") }
        app.live.serviceRunning.value = true
        pumpUntil { described("Start live notification") || described("Stop live notification") }
        assertFalse(closed())
        // Robolectric doesn't run the service, so this stands in for it.
        app.live.serviceRunning.value = false
        pumpUntil { described("Start live notification") }
        compose.onNodeWithContentDescription("Start live notification").performClick()
        repeat(4) { compose.mainClock.advanceTimeBy(250); shadowOf(Looper.getMainLooper()).idle() }
        assertFalse("closed before the notification was up", closed())
        app.live.serviceRunning.value = true
        pumpUntil { closed() }
        app.live.serviceRunning.value = false
    }

    /** The card starting nearest to you comes first, whatever order they were added in. */
    @Test
    fun nearestFavouriteFirst() {
        live()
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        runBlocking { repo.savePreset(SampleTrips.stockwell) }
        fun top(card: String) = compose.onNodeWithText(card, substring = true).fetchSemanticsNode().positionInRoot.y
        pumpUntil { shown("Barbican to", substring = true) && shown("Stockwell to", substring = true) }
        assertTrue(top("Barbican to") < top("Stockwell to"))
        standAt(SampleTrips.stockwell)
        // Leaving and coming back takes a new fix.
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        pumpUntil { top("Stockwell to") < top("Barbican to") }
        pumpUntil { compose.onAllNodesWithText("–").fetchSemanticsNodes().isEmpty() }
        save("home_nearest.png")
    }

    /** Reversing swaps the stations, keeps the chosen lines, and is saved by the tick like any other change. */
    @Test
    fun reverseDirection() {
        live()
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        runBlocking { repo.savePreset(SampleTrips.stockwell) }
        pumpUntil { shown("Stockwell to Moorgate") }
        compose.onNodeWithText("Stockwell to Moorgate").performClick()
        pumpUntil { described("Delete") }
        compose.onNodeWithContentDescription("Reverse direction").performClick()
        fun top(text: String) = compose.onNode(hasText(text) and hasSetTextAction()).fetchSemanticsNode().positionInRoot.y
        pumpUntil { top("Moorgate") < top("Stockwell") }
        repeat(3) { compose.mainClock.advanceTimeBy(250); shadowOf(Looper.getMainLooper()).idle() }
        save("trip_reversed.png")
        tick()
        pumpUntil { shown("Moorgate to Stockwell") }
        val saved = runBlocking { repo.presets.first() }
        assertEquals(listOf("Barbican", "Moorgate"), saved.map { it.stationName })
        assertEquals(listOf("northern"), saved.last().lineIds)
    }

    /** A trip turns round when you are at its other end, but not if you then reverse it yourself. */
    @Test
    fun tripsFaceYou() {
        live()
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        standAt(SampleTrips.stockwell.copy(lat = 51.518176, lon = -0.088322))
        runBlocking { repo.deletePreset(SampleTrips.barbican.id); repo.savePreset(SampleTrips.stockwell) }
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        pumpUntil { shown("Moorgate to Stockwell") && !shown("Stockwell to Moorgate") }
        assertEquals("trip:940GZZLUMGT:940GZZLUSKW", runBlocking { repo.selectedPreset.first() }?.id)
        save("home_facing.png")
        compose.onNodeWithContentDescription("Reverse direction").performClick()
        pumpUntil { shown("Stockwell to Moorgate") }
        repeat(8) { compose.mainClock.advanceTimeBy(250); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(100) }
        assertTrue(shown("Stockwell to Moorgate"))
    }

    /** One stop from the start of the Victoria line, so most of its trains come from the timetable. */
    @Test
    fun timetabledTrains() {
        live()
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        runBlocking { repo.savePreset(SampleTrips.stockwellVictoria) }
        pumpUntil { shown("Stockwell to Euston") && described("From the timetable") }
        repeat(4) { compose.mainClock.advanceTimeBy(250) }
        save("home_timetable.png")
    }

    private fun standAt(trip: Preset) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val lm = app.getSystemService(android.location.LocationManager::class.java)
        val here = android.location.Location("test").apply {
            latitude = trip.lat
            longitude = trip.lon
            time = System.currentTimeMillis()
        }
        lm.allProviders.forEach { shadowOf(lm).setProviderEnabled(it, true); shadowOf(lm).setLastKnownLocation(it, here) }
    }

    /** Nearby stations are offered for the From only. Recent ones are offered for both. */
    @Test
    fun stationSuggestions() {
        live()
        val app = ApplicationProvider.getApplicationContext<OnTheDotApp>()
        standAt(SampleTrips.stockwell)
        runBlocking { app.repo.addRecentStations("940GZZLUEUS", "940GZZLUBXN") }
        pumpUntil { described("Add favourite") }
        compose.onNodeWithContentDescription("Add favourite").performClick()
        pumpUntil { described("Nearby") && described("Recent") }
        save("suggest_from.png")
        pickStation("Stockwell")
        pumpUntil { described("Recent") }
        assertFalse(described("Nearby"))
        save("suggest_to.png")
        search(TO, "e", tap = false)
        pumpUntil { described("Needs a change") || shown("Edgware") }
        save("suggest_typed.png")
    }

    /** All, some or one line can be on. */
    @Test
    fun linesAreMultiSelect() {
        live()
        val repo = ApplicationProvider.getApplicationContext<OnTheDotApp>().repo
        val card = "Barbican to"
        pumpUntil { shown(card, substring = true) }
        compose.onNodeWithText(card, substring = true).performClick()
        pumpUntil { shown("Metropolitan") }
        listOf("Circle", "Hammersmith & City", "Metropolitan").forEach { compose.onNodeWithText(it).assertIsSelected() }
        save("lines_all.png")
        compose.onNodeWithText("Circle").performClick()
        repeat(3) { compose.mainClock.advanceTimeBy(250) }
        save("lines_some.png")
        compose.onNodeWithText("Metropolitan").performClick()
        repeat(3) { compose.mainClock.advanceTimeBy(250) }
        compose.onNodeWithText("Hammersmith & City").assertIsSelected()
        save("lines_one.png")
        compose.onNodeWithText("Circle").performClick().assertIsSelected()
        tick()
        pumpUntil { described("Add favourite") }
        assertEquals(setOf("circle", "hammersmith-city"), runBlocking { repo.presets.first() }.single().lineIds.toSet())
    }

    /** Versions before 2026-12-11 allowed favourites with no destination. They are dropped, and the rest kept. */
    @Test
    fun oldFavouritesWithoutADestinationAreDropped() = runBlocking {
        val good = TflJson.encodeToString(Preset.serializer(), SampleTrips.barbican)
        val old = """{"id":"seed-stockwell","stationId":"940GZZLUSKW","stationName":"Stockwell","lat":51.4,"lon":-0.1,"lineIds":["victoria"]}"""
        val nulls = old.dropLast(1) + ""","destinationId":null,"destinationName":null}"""
        assertEquals(listOf(SampleTrips.barbican), AppRepository.decode("[$old,$good,$nulls]"))
        assertEquals(emptyList<Preset>(), AppRepository.decode(null))
    }

    private fun tick() {
        compose.onNodeWithContentDescription("Save").assertIsEnabled().performClick()
    }

    private fun search(field: Int, text: String, tap: Boolean = true) {
        if (tap) compose.onAllNodes(hasSetTextAction())[field].performClick()
        pumpUntil { compose.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasSetTextAction())[field].assertIsFocused().performTextInput(text)
    }

    private fun pickStation(name: String) {
        val row = hasText(name) and hasClickAction() and hasSetTextAction().not()
        pumpUntil { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(row).performClick()
        repeat(3) { compose.mainClock.advanceTimeBy(250) }
    }

    private fun described(text: String) =
        compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()

    private fun shown(text: String, substring: Boolean = false) =
        compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun pumpUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
            compose.mainClock.advanceTimeBy(250)
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
        }
        save("failure.png")
        throw AssertionError("Timed out; see build/ui/failure.png")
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
            if (title?.contains(Regex("\\d:\\d\\d")) == true) break
        }
        println("Notification title: $title")
        val n = shadowOf(nm).allNotifications.first()
        println("Notification text: ${n.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)}")
        println("Actions: ${n.actions?.joinToString { it.title }}")
        assertEquals("Stockwell → Moorgate", n.extras.getCharSequence(NotificationCompat.EXTRA_SUB_TEXT)?.toString())
        assertTrue(title!!, Regex("^(-?\\d+:\\d\\d( {3})?){1,4}$").matches(title))
        assertTrue(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.actions.any { it.title == "Stop" })
        controller.destroy()
    }

    /** Draws the launcher icon as a circle and a rounded square, as launchers do. */
    @Test
    fun launcherIcon() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("On the Dot", app.packageManager.getApplicationLabel(app.applicationInfo))
        val icon = app.getDrawable(R.mipmap.ic_launcher) as android.graphics.drawable.AdaptiveIconDrawable
        val bmp = Bitmap.createBitmap(900, 380, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(0xFFC9D3DC.toInt())
        listOf(Triple(20f, 340f, 90f), Triple(380f, 340f, 170f), Triple(750f, 130f, 65f)).forEach { (left, size, corner) ->
            val mask = android.graphics.Path().apply {
                addRoundRect(left, 20f, left + size, 20f + size, corner, corner, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(mask)
            // Launchers show the middle 72dp of the 108dp layers.
            val inset = size / 4
            for (layer in listOf(icon.background, icon.foreground)) {
                layer.setBounds((left - inset).toInt(), (20 - inset).toInt(), (left + size + inset).toInt(), (20 + size + inset).toInt())
                layer.draw(canvas)
            }
            canvas.restore()
        }
        write("launcher_icon.png", bmp)
    }

    /** Draws the notification with Android's own templates, filled with sample trains. */
    @Test
    fun notificationLight() {
        val (stroll, fast, run, late) = Verdict.entries
        drawNotification("light", listOf(late, run, fast, stroll, stroll, stroll))
        drawNotification("near", listOf(fast, stroll, stroll, stroll, stroll, stroll))
        drawNotification("no_location", null)
        drawNotification("far", List(6) { late })
        drawNotification("problem", null)
    }

    @Test
    @Config(qualifiers = "+night")
    fun notificationDark() {
        val (stroll, fast, run, late) = Verdict.entries
        drawNotification("dark", listOf(late, run, fast, stroll, stroll, stroll))
    }

    private fun drawNotification(name: String, paces: List<Verdict>?) {
        live()
        val app = ApplicationProvider.getApplicationContext<OnTheDotApp>()
        val service = Robolectric.buildService(LiveService::class.java).create().get()
        val now = 1_800_000_000_000
        fun train(line: String, destination: String, seconds: Int) =
            Train("$line$seconds", listOf(line), "P", destination, null, null, now + seconds * 1000L, scheduled = name == "near" && seconds > 600)
        val text = LiveNotificationText.of(
            trip = "Barbican → Moorgate",
            trains = listOf(
                train("metropolitan", "Aldgate", if (name == "dark" || name == "light") -8 else 228),
                train("circle", "Hammersmith", 528),
                train("hammersmith-city", "Barking", 738),
                train("northern", "Morden", 948),
                train("circle", "Hammersmith", 1128),
                train("metropolitan", "Aldgate", 1308),
            ),
            serverNowMs = now,
            paces = paces,
            problem = if (name == "problem") LiveNotificationText.Problem("Out of date", true) else null,
            dark = name.startsWith("dark"),
            seconds = true,
        )
        val builder = android.app.Notification.Builder.recoverBuilder(app, service.build(text))
        mapOf("collapsed" to builder.createContentView(), "expanded" to builder.createBigContentView()).forEach { (kind, views) ->
            compose.activityRule.scenario.onActivity { activity ->
                val parent = android.widget.FrameLayout(activity)
                parent.addView(views.apply(activity, parent))
                val px = activity.resources.displayMetrics.density
                parent.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec((387 * px).toInt(), android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec((400 * px).toInt(), android.view.View.MeasureSpec.AT_MOST),
                )
                parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
                val bmp = Bitmap.createBitmap(parent.width, parent.height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.drawColor(if (name.startsWith("dark")) 0xFF2B2930.toInt() else 0xFFF3EDF7.toInt())
                parent.draw(canvas)
                write("notification_${kind}_$name.png", bmp)
            }
        }
    }

    private fun save(name: String) {
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        write(name, bmp)
    }

    private fun write(name: String, bmp: Bitmap) {
        val dir = File("build/ui").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val FROM = 0
        const val TO = 1
    }
}
