package com.isene.update

import android.app.Activity
import android.app.AlertDialog
import android.os.Looper
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast

/** The check at start, against a list of versions served on this machine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdateOnAndroidTest {
    private val asked = AtomicInteger()

    /** The test build's package is com.isene.update.test. */
    private val app = "test"

    /** Serves [body] as versions.json, as GitHub does. */
    private fun serve(body: String): String {
        val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            runCatching {
                while (true) server.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    while (r.readLine().isNotEmpty()) {}
                    asked.incrementAndGet()
                    val bytes = body.toByteArray()
                    c.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
        }
        return "http://127.0.0.1:${server.localPort}/versions.json"
    }

    /** Starts an activity at version [mine] and runs the check on [list]. */
    private fun start(mine: String, list: String): Activity {
        Update.askedAt = 0L
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.packageManager).getInternalMutablePackageInfo(activity.packageName).versionName = mine
        Update.check(activity, list)
        return activity
    }

    /** Lets the check's thread finish and the main thread run what it posted. */
    private fun settle(): AlertDialog? {
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            ShadowAlertDialog.getLatestAlertDialog()?.let { return it }
            Thread.sleep(50)
        }
        return null
    }

    private fun list(app: String, version: String) =
        """{"$app": {"version": "$version", "url": "https://example.com/$app.apk"}, "other": {"version": "9.9.9", "url": "x"}}"""

    @Test
    fun later_reads_each_number() {
        assertTrue(Update.later("0.10.0", "0.9.9"))
        assertTrue(Update.later("1.0.0", "0.26.0"))
        assertTrue(Update.later("0.8.4", "0.8.3"))
        assertFalse(Update.later("0.8.3", "0.8.3"))
        assertFalse(Update.later("0.8.2", "0.8.3"))
        assertFalse(Update.later("0.8", "0.8.0"))
    }

    @Test
    fun a_newer_version_offers_the_update() {
        val activity = start("0.8.3", serve(list(app, "0.9.0")))
        assertEquals(app, activity.packageName.substringAfterLast('.'))
        val dialog = settle()
        assertEquals("Update to 0.9.0", dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.text)
        assertEquals(1, asked.get())
    }

    @Test
    fun the_same_version_shows_nothing() {
        start("0.9.0", serve(list(app, "0.9.0")))
        assertNull(settle())
        assertEquals(1, asked.get())
    }

    @Test
    fun an_app_not_on_the_list_shows_nothing() {
        start("0.1.0", serve(list("gaze", "0.9.0")))
        assertNull(settle())
    }

    @Test
    fun offline_shows_nothing() {
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).run { close(); localPort }
        start("0.1.0", "http://127.0.0.1:$closed/versions.json")
        assertNull(settle())
    }

    @Test
    fun a_second_start_in_the_same_hour_asks_nothing() {
        val url = serve(list(app, "0.9.0"))
        val activity = start("0.8.3", url)
        settle()
        Update.check(activity, url)
        Thread.sleep(200)
        assertEquals(1, asked.get())
    }

    @Test
    fun asking_from_the_menu_says_when_this_is_the_newest() {
        val url = serve(list(app, "0.9.0"))
        val activity = start("0.9.0", url)
        settle()
        Update.checkNow(activity, url)
        repeat(40) { if (ShadowToast.getTextOfLatestToast() == null) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
        assertEquals("$app 0.9.0 is the newest.", ShadowToast.getTextOfLatestToast())
        assertEquals(2, asked.get())
    }

    @Test
    fun asking_from_the_menu_offline_says_so() {
        val closed = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).run { close(); localPort }
        val activity = start("0.1.0", "http://127.0.0.1:$closed/versions.json")
        Update.checkNow(activity, "http://127.0.0.1:$closed/versions.json")
        repeat(40) { if (ShadowToast.getTextOfLatestToast() == null) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
        assertEquals("Could not reach the update list. Try again later.", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun a_start_an_hour_later_in_the_same_process_asks_again() {
        val url = serve(list(app, "0.9.0"))
        val activity = start("0.8.3", url)
        settle()
        Update.askedAt -= Update.AGAIN
        Update.check(activity, url)
        repeat(40) { if (asked.get() < 2) Thread.sleep(50) }
        assertEquals(2, asked.get())
    }
}
