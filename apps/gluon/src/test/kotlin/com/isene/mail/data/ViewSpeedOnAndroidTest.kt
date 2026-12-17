package com.isene.mail.data

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uniffi.fe2o3_mobile_core.Message

/** A swipe sorts every message into the views again, on the screen's
 *  own thread. That has to stay quick. The views and mail are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ViewSpeedOnAndroidTest {
    private val views = """{
      "views": [
        {"key":"1","name":"Me","colour":"130","filters":{"rules":[{"field":"folder","op":"=","value":"Me"}]}},
        {"key":"5","name":"Family","colour":"53","filters":{"rules":[{"field":"sender","op":"like","value":"Alice|Bob "}]}},
        {"key":"6","name":"News","colour":"33","filters":{"rules":[{"field":"subject","op":"like","value":"ping"}]}}
      ],
      "sources": {}, "mail": {}, "save": {}
    }"""

    private fun msg(i: Int) = Message(
        messageId = "<$i@x>", source = "mail", link = "", uid = i.toULong(), account = "me@example.com",
        folder = "INBOX", from = "bob$i@example.com", to = "me@example.com", subject = "Hi $i",
        date = 1_800_000_000L + i, raw = "", html = "", hasAttachments = false,
    )

    @Test
    fun sorting_two_thousand_mails_into_three_views_takes_little_time() {
        val s = Settings(RuntimeEnvironment.getApplication()).apply {
            laptopViewsText = views
            laptopAwakeAt = System.currentTimeMillis() / 1000
        }
        val mails = (1..2000).map { msg(it) }
        val scopes = listOf("view:Me", "view:Family", "view:News")
        // The first pass fills the per-message cache, as the first draw does.
        mails.forEach { m -> scopes.forEach { Scope.matches(m, it, s) } }
        val t0 = System.nanoTime()
        repeat(5) { mails.forEach { m -> scopes.forEach { Scope.matches(m, it, s) } } }
        val ms = (System.nanoTime() - t0) / 5 / 1_000_000
        println("VIEWSPEED one pass: $ms ms")
        assertTrue("one pass took $ms ms", ms < 40)
    }
}
