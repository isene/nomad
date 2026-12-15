package com.isene.mail.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uniffi.fe2o3_mobile_core.Message
import uniffi.fe2o3_mobile_core.serializeMessages

/** The store is parsed again only when its file changed. A widget tap once
 *  parsed it three times at once and ran the app out of memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StoreCacheOnAndroidTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun m(id: String) = Message(
        messageId = id, source = "mail", link = "", uid = 0u, account = "a@example.com", folder = "INBOX",
        from = "Alice Example", to = "", subject = id, date = 1, raw = "", html = "", hasAttachments = false,
    )

    @Test fun an_unchanged_store_is_not_parsed_again() {
        Store.save(app, listOf(m("a"), m("b")))
        val first = Store.load(app)
        assertEquals(listOf("a", "b"), first.map { it.messageId })
        assertSame(first, Store.load(app))
    }

    @Test fun loads_at_the_same_time_share_one_parse() {
        Store.save(app, listOf(m("a")))
        File(app.filesDir, "mails.json").setLastModified(1_000)
        val got = arrayOfNulls<List<Message>>(3)
        (0..2).map { i -> Thread { got[i] = Store.load(app) }.apply { start() } }.forEach { it.join() }
        assertSame(got[0], got[1])
        assertSame(got[0], got[2])
    }

    @Test fun a_store_written_by_someone_else_is_read_again() {
        Store.save(app, listOf(m("a")))
        Store.load(app)
        val f = File(app.filesDir, "mails.json")
        f.writeText(serializeMessages(listOf(m("a"), m("c"))))
        f.setLastModified(2_000)
        assertEquals(listOf("a", "c"), Store.load(app).map { it.messageId })
    }
}
