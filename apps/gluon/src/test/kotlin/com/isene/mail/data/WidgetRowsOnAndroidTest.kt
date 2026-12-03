package com.isene.mail.data

import com.isene.mail.work.MailNotices
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A line of the mail widget opens its own message, so it must carry the id. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetRowsOnAndroidTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun a_widget_line_keeps_the_id_of_its_message() {
        WidgetStore.save(app, 2, listOf(WidgetRow("Alice", "Lunch", "<a1@example.com>"), WidgetRow("Bob", "Tea")))
        assertEquals(listOf("<a1@example.com>", ""), WidgetStore.load(app).rows.map { it.id })
    }

    @Test fun a_tap_opens_gluon_on_that_message() {
        val i = MailNotices.open(app, "<a1@example.com>")
        assertEquals("com.isene.gluon.Mail", i.action)
        assertEquals("<a1@example.com>", i.getStringExtra(MailNotices.EXTRA_MAIL))
    }
}
