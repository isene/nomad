package com.isene.zone

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import java.io.File
import java.time.Duration
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Walks every screen on Android's own code, on the laptop: each drill, the
 * timer, the rating and the log. The screen must stay on only while a drill
 * runs. Writes build/<screen>.png to look at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h700dp-xxhdpi")
class ZoneOnAndroidTest {
    private lateinit var ctl: ActivityController<MainActivity>
    private lateinit var act: MainActivity
    private val root: View get() = act.window.decorView

    @Test fun every_screen_and_the_timer() {
        ctl = Robolectric.buildActivity(MainActivity::class.java).setup()
        act = ctl.get()
        settle()
        for (d in DRILLS) assertTrue("${d.id} on the home screen", shows("${d.id}   ${d.name}"))
        assertFalse("the screen may sleep at home", awake())
        snap("home")

        // ⋮ opens a menu with About: the version, what zone is, and two links.
        click("⋮")
        click("About")
        assertTrue(shows("zone ${BuildConfig.VERSION_NAME}") && shows("Public domain."))
        snap("about")
        click("All nomad apps: isene.org/nomad")
        assertEquals("https://isene.org/nomad/", shadowOf(act).nextStartedActivity.dataString)
        back()
        assertTrue("back home", shows("X0   Be here"))

        // X0 for one minute: on, a bell after 10 s, a bell at the end, off.
        click("X0   Be here")
        assertTrue(shows("Goal: 30 minutes, still and alert, with no discomfort."))
        snap("x0")
        click("1")
        click("Start")
        assertTrue("the screen stays on while a drill runs", awake())
        assertEquals(0.1f, act.window.attributes.screenBrightness)
        assertTrue(shows("Get ready."))
        snap("x0-ready")
        pass(READY_MS + 1000)
        assertTrue(shows("Ends at "))
        snap("x0-running")
        pass(60_000)
        assertTrue(shows("How did it go?"))
        assertFalse("the screen may sleep once the drill ends", awake())
        assertEquals(LayoutParams.BRIGHTNESS_OVERRIDE_NONE, act.window.attributes.screenBrightness)
        type("Calm,\nthen restless")
        snap("rate")
        click("Good")
        assertEquals("${LocalDate.now()}\tX0\t1\tgood\tCalm, then restless\n", act.coach.logFile.readText())
        assertTrue("back on the drill after a rating", shows("Start"))

        // X1 stopped early: the minutes done go in the log.
        back()
        click("X1   Face someone")
        click("5")
        click("Start")
        pass(READY_MS + 150_000)
        click("Stop")
        assertFalse(awake())
        assertTrue(shows("X1 Face someone  ·  3 min"))
        click("Hard")

        // X3: a line from the book, then the next one.
        back()
        click("X3   Acknowledge")
        click("Start")
        assertTrue(awake())
        val first = ALICE.first { line -> nodes().any { line in texts(it) } }
        snap("x3-line")
        click("Next line")
        assertFalse("a new line after Next line", nodes().any { first in texts(it) })
        click("Done")
        assertTrue(shows("X3 Acknowledge"))
        click("OK")

        // X5 from step 4: Next step leads to the last, where Done is the main action.
        back()
        click("X5   Intention")
        click("4")
        click("Start")
        assertTrue(shows("Step 4 of 5"))
        click("Next step")
        assertTrue(shows("Step 5 of 5"))
        snap("x5-step")
        click("Done")
        assertTrue(shows("X5 Intention  ·  step 5"))
        click("Good")

        // The log, newest first, in the drills' colours.
        back()
        click("Log")
        assertTrue(shows("X5") && shows("step 5") && shows("3 min") && shows("Calm, then restless"))
        snap("log")
        assertEquals(4, act.coach.log().size)
        assertEquals(listOf("X5", "X3", "X1", "X0"), act.coach.log().map { it.drill })

        // Share log hands the log as text to an app the person picks.
        click("Share log")
        val chooser = shadowOf(act).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        val text = send.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, text.startsWith("zone log") && "X0 Be here  1 min  Good: Calm, then restless" in text)

        // A timed drill ends when the app leaves the screen: no timer runs unseen.
        back()
        click("X2   Hold your ground")
        click("Start")
        assertTrue(awake())
        ctl.pause().stop()
        assertFalse(awake())
        assertTrue("back on the drill, nothing logged", act.coach.screen is Screen.Open)
        pass(31 * 60_000L)
        assertTrue("no timer brought the drill back", act.coach.screen is Screen.Open && !awake())
        assertEquals(4, act.coach.log().size)
    }

    private fun awake() = act.window.attributes.flags and LayoutParams.FLAG_KEEP_SCREEN_ON != 0

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        settle()
    }

    private fun back() {
        act.onBackPressedDispatcher.onBackPressed()
        settle()
    }

    private fun nodes(): List<SemanticsNode> {
        val all = mutableListOf<SemanticsNode>()
        fun walk(n: SemanticsNode) { all += n; n.children.forEach(::walk) }
        walk(find(root)!!.semanticsOwner.rootSemanticsNode)
        return all
    }

    private fun texts(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()

    private fun shows(text: String) = nodes().any { n -> texts(n).any { text in it } }

    private fun click(label: String) {
        val n = nodes().first { n -> label in texts(n) && SemanticsActions.OnClick in n.config }
        n.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
    }

    private fun type(text: String) {
        val n = nodes().first { SemanticsActions.SetText in it.config }
        n.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
        settle()
    }

    private fun snap(name: String) {
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File("build/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun find(v: View): ViewRootForTest? = when (v) {
        is ViewRootForTest -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }
}
