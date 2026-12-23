package dev.btcad.app

import dev.btcad.app.plan.photoPinAt
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.btcad.app.plan.Mode
import dev.btcad.app.plan.PlanViewModel
import dev.btcad.app.ui.PlanTheme
import dev.btcad.geometry.Vec2
import dev.btcad.measure.SlotStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Walks the main user journey on the JVM, no device needed (F-01…F-12, F-38):
 * open plan → pick dimension → demo meter shot → 2-point line → area → keypad → device screen.
 * Screenshots go to app/build/simulation/ for review; the asserts keep the journey honest.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class SimulationTest {
    val rule = createAndroidComposeRule<MainActivity>()

    /** A first-time user: no saved project from other tests, so the app starts on the empty state. */
    @get:Rule val chain: org.junit.rules.RuleChain = org.junit.rules.RuleChain
        .outerRule(object : org.junit.rules.ExternalResource() {
            override fun before() { clearProjects() }
            override fun after() { clearProjects() }
        })
        .around(rule)

    private val out = File(System.getProperty("simulation.out") ?: "build/simulation").apply { mkdirs() }
    private fun shot(name: String) {
        rule.waitForIdle()
        captureScreenRoboImage(File(out, "$name.png").path)
    }

    /** Lets background coroutines finish and their Main-thread continuations run (Robolectric's main looper is paused). */
    private fun settle(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        rule.waitForIdle()
    }

    @Test fun userJourney() {
        val vm = ViewModelProvider(rule.activity)[PlanViewModel::class.java]
        shot("01_empty")

        rule.onNodeWithText("Try a sample plan with the demo meter").performClick()
        settle("plan") { vm.ui.value.render != null || vm.ui.value.error != null }
        assertEquals(null, vm.ui.value.error)
        assertEquals(10, vm.sessionState.value.slots.size)
        shot("02_plan_opened")

        val first = vm.sessionState.value.slots.first()
        rule.runOnUiThread { vm.select(first.id) }
        shot("03_dimension_selected")

        settle("demo meter") { vm.deviceState.value is dev.btcad.measure.device.ConnectionState.Ready }
        rule.runOnUiThread { vm.trigger() }
        settle("first reading") { vm.sessionState.value.readings.isNotEmpty() }
        assertTrue(vm.sessionState.value.slot(first.id)!!.status != SlotStatus.UNMEASURED)
        shot("04_reading_landed")

        // guided run over the rest, like a user walking around the house
        rule.runOnUiThread { vm.startQueueUnmeasured() }
        repeat(4) {
            val before = vm.sessionState.value.readings.size
            rule.runOnUiThread { vm.trigger() }
            settle("reading") { vm.sessionState.value.readings.size > before }
        }
        shot("05_guided_queue")

        // 2-point rubber band from the house corner towards the boundary (F-05/F-06)
        val o = Vec2(547900.0, 5809800.0)
        rule.runOnUiThread {
            vm.setMode(Mode.TWO_POINT)
            vm.onDragStart(o + Vec2(5.0, 10.0), 0.5)
            vm.onDragMove(o + Vec2(0.3, 10.1), 0.5)
        }
        shot("06_two_point_preview")
        rule.runOnUiThread { vm.onDragEnd() }

        rule.runOnUiThread {
            vm.setMode(Mode.POLYGON)
            listOf(Vec2(5.0, 10.0), Vec2(15.584, 10.0), Vec2(15.584, 18.22), Vec2(5.0, 18.22)).forEach { vm.onTap(o + it, 0.3) }
        }
        shot("07_area_points")
        rule.runOnUiThread { vm.closePolygon(); vm.setMode(Mode.SELECT) }
        shot("08_area_closed")

        // area check (F-10/F-22): select the area, let the guided queue walk its missing lengths
        val area = vm.sessionState.value.slots.last { it.kind == dev.btcad.measure.SlotKind.POLYGON }
        rule.runOnUiThread { vm.select(area.id) }
        val missing = dev.btcad.measure.AreaCheck.of(vm.sessionState.value.slot(area.id)!!, vm.sessionState.value).toMeasure
        rule.runOnUiThread { vm.measureArea(missing) }
        repeat(missing.size) {
            val before = vm.sessionState.value.readings.size
            rule.runOnUiThread { vm.trigger() }
            settle("area reading") { vm.sessionState.value.readings.size > before }
        }
        rule.runOnUiThread { vm.select(area.id) }
        shot("08b_area_check")
        // F-33: a photo of a hard-to-describe spot, linked to the first measurement, with markup and a note
        val photoSrc = File(out, "synthetic_site_photo.jpg").also { writeSyntheticPhoto(it) }
        rule.runOnUiThread { vm.select(first.id); vm.onGalleryPicked(android.net.Uri.fromFile(photoSrc)) }
        settle("photo") { vm.ui.value.photoOpen != null }
        rule.mainClock.autoAdvance = false // the note field keeps Compose busy (cursor)
        rule.mainClock.advanceTimeBy(600)
        captureScreenRoboImage(File(out, "08d_photo_markup.png").path)
        val photo = vm.sessionState.value.photos.single()
        assertEquals(first.id, photo.slotId)
        val base = dev.btcad.app.photo.PhotoFiles.load(File(vm.photoDir(), photo.file))!!
        val w = base.width.toFloat(); val h = base.height.toFloat()
        val marked = dev.btcad.app.photo.MarkPainter.flatten(base, listOf(
            dev.btcad.app.photo.Mark.Ruler(w * 0.55f, h * 0.40f, w * 0.80f, h * 0.40f, "0,92 m"),
            dev.btcad.app.photo.Mark.Pen(listOf(w * 0.52f to h * 0.86f, w * 0.68f to h * 0.92f, w * 0.83f to h * 0.86f)),
            dev.btcad.app.photo.Mark.Label(w * 0.67f, h * 0.30f, "niche depth?"),
        ))
        rule.runOnUiThread { vm.savePhoto(photo.id, "Niche behind the radiator, depth not on the plan", photo.slotId, marked, false) }
        rule.mainClock.autoAdvance = true
        settle("photo saved") { vm.sessionState.value.photos.single().marked && vm.ui.value.photoOpen == null }
        shot("08e_photo_pin")
        // the pin on the plan opens the photo again (F-33)
        rule.runOnUiThread { vm.onTap(photoPinAt(vm.sessionState.value.slot(first.id)!!)!!, 0.05) }
        assertEquals(photo.id, vm.ui.value.photoOpen)
        rule.runOnUiThread { vm.closePhoto() }

        val st = vm.sessionState.value
        val report = dev.btcad.measure.Report.build(st, vm.ui.value.fileName!!, vm.ui.value.tolerance, "Demo meter", decimalComma = true)
        val pages = renderReportPages(report, st, vm.ui.value.render, out, "08c_report_page") { f ->
            dev.btcad.app.photo.PhotoFiles.load(File(vm.photoDir(), f), 1400)
        }
        assertTrue("plan, photos and AI page", pages.size >= 3)

        // the dialog's text field keeps Compose busy (cursor), so step the clock by hand for this shot
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { vm.openKeypad(null) }
        rule.mainClock.advanceTimeBy(600)
        captureScreenRoboImage(File(out, "09_keypad.png").path)
        rule.runOnUiThread { vm.closeKeypad() }
        rule.mainClock.advanceTimeBy(600)
        rule.mainClock.autoAdvance = true

        rule.runOnUiThread { vm.setTheme(PlanTheme.NIGHT) }
        shot("10_night_theme")
        rule.runOnUiThread { vm.setTheme(PlanTheme.SUN) }
        shot("11_sun_theme")

        rule.onNodeWithContentDescription("Laser meter", substring = true).performClick() // the meter chip is the only way in now
        shot("12_device_screen")

        // view and tolerance settings have their own screen (F-37, F-53)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Settings").performClick()
        shot("13_settings")
        val before = vm.ui.value.decimalComma
        rule.onNodeWithText("Decimal comma").performScrollTo().performClick() // below the fold since the highlight preview
        check(vm.ui.value.decimalComma != before) { "decimal comma switch did nothing" }
        rule.onNodeWithText("Decimal comma").performScrollTo().performClick() // below the fold since the highlight preview
    }
}
