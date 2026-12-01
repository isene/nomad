package com.isene.fleet

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** One session in the laptop fleet's list, as fleet wrote it. `at` is the
 *  unix time of its last activity; `moves` are its open items; `auto` is
 *  fleet's » mark, a session it wakes by itself for a message; `answer` is
 *  the start of its last answer, which the server adds. */
data class Session(
    val tag: String,
    val state: String,
    val eta: String,
    val ws: Int?,
    val model: String,
    val prompt: String,
    val at: Long,
    val ctx: Int?,
    val moves: List<Pair<Int, String>>,
    val auto: Boolean = false,
    val answer: String = "",
    /** What the permission dialog it waits on wants to run, if one does:
     *  its first line, the call's id (empty when several calls wait) and
     *  the whole call. */
    val ask: String = "",
    val call: String = "",
    val full: String = "",
    /** It waits at its prompt for work of its own that has an ETA; the
     *  laptop then shows the time for a state. */
    val waits: Boolean = false,
)

/** A session's last answer in full: HyperList with the laptop's colours. */
data class Full(val tag: String, val t: Long, val text: String)

/** Whether the laptop is online, as Syncthing on the relay server sees it:
 *  `up` is null when the server cannot tell, `seen` when it last was. */
data class Link(val up: Boolean?, val seen: Long = 0)

/** A message from the phone still on the server: `on` is "laptop" once the
 *  laptop has its file, else "server". `name` is the file's. */
data class Queued(val tag: String, val name: String, val t: Long, val on: String)

/** The server's answer to ?sessions: the file time to ask from next, when
 *  fleet wrote the list, and the list itself, or null when unchanged. */
/** The weekly limit as the laptop's fleet header shows it: percent used,
 *  the Fable share, and when it resets (unix seconds, 0 when unknown). */
data class Week(val pct: Int, val fable: Int?, val resets: Long)

data class Answer(
    val stamp: Long,
    val t: Long,
    val sessions: List<Session>?,
    val week: Week? = null,
    /** Null from a server too old to say. */
    val link: Link? = null,
    val queue: List<Queued> = emptyList(),
)

private fun week(o: JSONObject?): Week? = o?.takeUnless { it.isNull("week") }?.let {
    Week(it.optInt("week"), if (it.isNull("fable")) null else it.optInt("fable"), it.optLong("resets"))
}

/** Null when the answer is not the server's, such as a login page. */
fun parseBoard(body: String): Answer? = try {
    val o = JSONObject(body)
    val list = o.optJSONArray("sessions")?.let { a -> List(a.length()) { session(a.getJSONObject(it)) } }
    val link = o.optJSONObject("laptop")?.let { Link(if (it.isNull("up")) null else it.optBoolean("up"), it.optLong("seen")) }
    val queue = o.optJSONArray("queue")?.let { a ->
        List(a.length()) { i -> a.getJSONObject(i).let { Queued(it.optString("tag"), it.optString("name"), it.optLong("t"), it.optString("on")) } }
    }.orEmpty()
    Answer(o.getLong("stamp"), o.optLong("t"), list, week(o.optJSONObject("usage")), link, queue)
} catch (_: Exception) {
    null
}

private fun session(e: JSONObject): Session {
    val moves = e.optJSONArray("moves")
    return Session(
        e.optString("tag"), e.optString("state"), e.optString("eta"),
        if (e.isNull("ws")) null else e.optInt("ws"), e.optString("model"), e.optString("prompt"),
        e.optLong("at"), if (e.isNull("ctx")) null else e.optInt("ctx"),
        List(moves?.length() ?: 0) { i -> moves!!.getJSONObject(i).let { it.optInt("num") to it.optString("text") } },
        e.optBoolean("auto"), e.optString("answer"),
        e.optJSONObject("ask")?.optString("line").orEmpty(),
        e.optJSONObject("ask")?.optString("call").orEmpty(),
        e.optJSONObject("ask")?.optString("full").orEmpty(),
        e.optBoolean("waits"),
    )
}

/** Null when the answer is not the server's, or it keeps none. */
fun parseFull(body: String): Full? = try {
    val o = JSONObject(body)
    Full(o.getString("tag"), o.optLong("t"), o.getString("text"))
} catch (_: Exception) {
    null
}

fun answerAddress(address: String, tag: String, key: String = "answer"): String =
    address + (if ('?' in address) "&" else "?") + key + "=" + java.net.URLEncoder.encode(tag, "UTF-8")

/** The message the answer screen sends, one line per answered item as you
 *  would type it on the laptop ("3 yes", "5 no: not today", "7 done"),
 *  then the free text. Empty when nothing was chosen or written. */
fun reply(choice: Map<Int, String>, notes: Map<Int, String>, free: String): String {
    val items = choice.keys.sorted().mapNotNull { n ->
        val note = notes[n].orEmpty().trim()
        val word = choice[n].orEmpty()
        when {
            word.isEmpty() && note.isEmpty() -> null   // Info, no words yet
            word.isEmpty() -> "$n: $note"
            note.isEmpty() -> "$n $word"
            else -> "$n $word: $note"
        }
    }
    return (items + listOfNotNull(free.trim().ifEmpty { null })).joinToString("\n")
}

/** The items a message answers, read as fleet on the laptop reads a
 *  prompt: each line that starts with a number, as in "3 yes", "3: the
 *  second" or a bare "3". "3rd" and "3.5" start a sentence. */
fun answers(text: String): Set<Int> = text.lines().mapNotNull { line ->
    val l = line.trimStart()
    val num = l.takeWhile { it in '0'..'9' }
    val next = l.getOrNull(num.length)
    val sentence = next != null && (next.isLetterOrDigit() ||
        (next == '.' || next == ',') && l.getOrNull(num.length + 1)?.let { it in '0'..'9' } == true)
    if (sentence) null else num.toIntOrNull()
}.toSet()

/** The items a message closes: a line with the number and a word, as in
 *  "3 yes" or "3 done: sent". "3: why?" is what Info sends, a question
 *  that leaves the item open. */
fun closes(text: String): Set<Int> = text.lines().mapNotNull { line ->
    Regex("""^\s*(\d+) +\S""").find(line)?.groupValues?.get(1)?.toIntOrNull()
}.toSet()

/** The items whose `! command` a message runs. The laptop closes each one
 *  once its command has run, so they leave the list at once. Any run of
 *  spaces counts as one, as on the laptop. */
fun ran(text: String, moves: List<Pair<Int, String>>): Set<Int> {
    fun norm(c: String) = c.trim().removePrefix("!").trim().split(Regex("""\s+""")).joinToString(" ")
    val cmds = text.lines().filter { it.trimStart().startsWith("!") }.map(::norm).toSet()
    return moves.filter { (_, t) -> command(t)?.let { norm(it) in cmds } == true }.map { it.first }.toSet()
}

/** Items answered from the phone leave the list at once. Those a message
 *  answered stay out while its line shows under the session, until the
 *  session has ended a turn after it picked the message up. A dropped item
 *  stays out until the session ends a turn. By then the laptop has deleted
 *  them; only an item the session lists again, such as one asked about
 *  with Info, shows again. */
class Answered {
    /** By session: the numbers, and the session's last activity when it
     *  waited after the answer went (null while it works on the turn it
     *  was on, since the answer comes after that turn). */
    private val hidden = mutableMapOf<String, Pair<Set<Int>, Long?>>()
    /** Sessions whose hidden items a message answered: they follow its trip. */
    private val carried = mutableSetOf<String>()

    @Synchronized
    fun sent(s: Session, nums: Set<Int>, message: Boolean = false) {
        hidden[s.tag] = (hidden[s.tag]?.first.orEmpty() + nums) to (if (s.state == "working") null else s.at)
        if (message) carried += s.tag
    }

    /** The message did not reach the server, so its items show again. */
    @Synchronized
    fun failed(tag: String, nums: Set<Int>) {
        val (left, at) = hidden[tag] ?: return
        if ((left - nums).isEmpty()) {
            hidden.remove(tag)
            carried -= tag
        } else hidden[tag] = (left - nums) to at
    }

    /** The list with the hidden items left out. `live` names the sessions
     *  whose last message from the phone still shows its line. */
    @Synchronized
    fun shown(list: List<Session>, live: Set<String> = emptySet()): List<Session> = list.map { s ->
        val (nums, at) = hidden[s.tag] ?: return@map s
        // A number the list no longer has is closed, and free for a new item.
        val open = nums.filter { n -> s.moves.any { it.first == n } }.toSet()
        val now = when {
            // Not the session's last activity: a write that starts no turn
            // moves it too, and the item came back before the answer.
            s.tag in carried -> (if (s.tag in live) open else emptySet()) to at
            s.state == "working" -> open to at
            at == null -> open to s.at
            s.at > at -> emptySet<Int>() to at
            else -> open to at
        }
        if (now.first.isEmpty()) {
            hidden.remove(s.tag)
            carried -= s.tag
            s
        } else {
            hidden[s.tag] = now
            s.copy(moves = s.moves.filter { it.first !in now.first })
        }
    }
}

/** The address that asks for the list once it differs from `stamp`, held
 *  open by the server up to `wait` seconds while it does not. */
fun board(address: String, stamp: Long, wait: Int): String =
    address + (if ('?' in address) "&" else "?") + "sessions=$stamp&wait=$wait"

/** A message to one session: the server's message_session tool. */
fun messageBody(tag: String, text: String): String = JSONObject()
    .put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
    .put("params", JSONObject().put("name", "message_session")
        .put("arguments", JSONObject().put("tag", tag).put("text", text)))
    .toString()

/** Takes one open item off a session's list: the server's drop_item tool.
 *  The text lets the laptop check the number still names that item. */
fun dropBody(tag: String, num: Int, text: String): String = JSONObject()
    .put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
    .put("params", JSONObject().put("name", "drop_item")
        .put("arguments", JSONObject().put("tag", tag).put("num", num).put("text", text)))
    .toString()

/** The file the server wrote a message to, or null from a server too old
 *  to say. */
fun messageName(body: String): String? = try {
    JSONObject(body).getJSONObject("result").optJSONObject("_meta")?.optString("name")?.ifEmpty { null }
} catch (_: Exception) {
    null
}

/** A message sent from this phone and how far it got: "sending", "failed",
 *  "server", "laptop" or "read". `t` is when it was sent and `at` when it
 *  reached its stage, unix seconds; `sent` is the phone's clock in ms when
 *  the server took it; `why` says why it was not sent; `text` is what you
 *  wrote, shown under the session until its answer comes. */
data class Trip(val name: String, val t: Long, val stage: String, val at: Long, val sent: Long = 0, val why: String = "", val text: String = "")

/** The last message to each session, followed from Send until the session
 *  has ended a turn after it was picked up. */
class Trips {
    private val last = mutableMapOf<String, Trip>()

    @Synchronized
    fun all(): Map<String, Trip> = last.toMap()

    @Synchronized
    fun sending(tag: String, now: Long, text: String = "") {
        last[tag] = Trip("", now, "sending", now, text = text)
    }

    /** The server took it as the file `name`, at `ms` on the phone's clock. */
    @Synchronized
    fun sent(tag: String, name: String, now: Long, ms: Long) {
        last[tag]?.let { last[tag] = it.copy(name = name, stage = "server", at = now, sent = ms) }
    }

    @Synchronized
    fun failed(tag: String, why: String, now: Long) {
        last[tag]?.let { last[tag] = it.copy(stage = "failed", at = now, why = why) }
    }

    /** Followed no further: a server too old to name the file. */
    @Synchronized
    fun forget(tag: String) {
        last.remove(tag)
    }

    /** A list answer to a request started at `asked` (phone ms). The laptop
     *  deletes a message as its session takes it, so one that left the queue
     *  was picked up, if the request started after the server had it. A
     *  trip is dropped once its session has ended a turn after it was
     *  picked up, or ten minutes after it was picked up or failed. */
    @Synchronized
    fun seen(list: List<Session>, queue: List<Queued>, asked: Long, now: Long) {
        for ((tag, trip) in last.toMap()) {
            val q = queue.find { it.name == trip.name }
            val moving = trip.stage == "server" || trip.stage == "laptop"
            last[tag] = when {
                moving && q != null -> if (q.on == trip.stage) trip else trip.copy(stage = q.on, at = now)
                moving && asked > trip.sent -> trip.copy(stage = "read", at = now)
                else -> trip
            }
            val cur = last.getValue(tag)
            val s = list.find { it.tag == tag }
            val over = when (cur.stage) {
                "read" -> now - cur.at > 600 || s != null && s.state != "working" && s.at > cur.at
                "failed" -> now - cur.at > 600
                else -> false
            }
            if (over) last.remove(tag)
        }
    }
}

/** The server's words on a sent message, or null when it gave none. */
fun messageReply(body: String): String? = try {
    JSONObject(body).getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text")
} catch (_: Exception) {
    null
}

/**
 * The laptop's session list, asked for only while the app's screen shows.
 * One request at a time, which the server keeps open until the list
 * changes or 80 seconds pass. Nothing runs once the screen is left.
 */
object Board {
    val sessions = mutableStateOf<List<Session>>(emptyList())
    /** When fleet wrote the list, unix seconds; 0 before the first answer. */
    val written = mutableStateOf(0L)
    val fault = mutableStateOf(false)
    val week = mutableStateOf<Week?>(null)
    /** Whether the laptop is online, or null from a server too old to say. */
    val link = mutableStateOf<Link?>(null)
    /** The phone's messages still on the server, from any phone or app. */
    val queue = mutableStateOf<List<Queued>>(emptyList())
    /** How far the last message to each session got. */
    val trips = mutableStateOf<Map<String, Trip>>(emptyMap())
    /** The session a tapped notice named: the list scrolls to it once. */
    val jump = mutableStateOf<String?>(null)
    /** The same session, shown marked until the screen is left. */
    val marked = mutableStateOf<String?>(null)
    /** The session whose last answer fills the screen, or null for the list. */
    val open = mutableStateOf<String?>(null)
    /** The list as the server last gave it, before `answered` takes from it. */
    @Volatile private var raw: List<Session> = emptyList()
    private val answered = Answered()
    private val tracker = Trips()
    @Volatile private var worker: Thread? = null
    @Volatile private var call: HttpURLConnection? = null
    /** Set by a sent message: the request it cut asks again at once. */
    @Volatile private var again = false

    private fun now() = System.currentTimeMillis() / 1000

    fun start(ctx: Context) {
        val address = Store(ctx).address
        if (worker != null || address.isEmpty()) return
        worker = thread(name = "board") {
            var stamp = -1L
            try {
                while (!Thread.currentThread().isInterrupted) {
                    again = false
                    val asked = System.currentTimeMillis()
                    val got = get(board(address, stamp, if (stamp < 0) 0 else 80))?.let(::parseBoard)
                    if (Thread.currentThread().isInterrupted) break
                    if (got == null && again) {
                        stamp = -1
                        continue
                    }
                    fault.value = got == null
                    if (got == null) {
                        Thread.sleep(30_000)
                        continue
                    }
                    stamp = got.stamp
                    got.sessions?.let {
                        raw = it
                        if (got.link != null) tracker.seen(it, got.queue, asked, now())
                        trips.value = tracker.all()
                        sessions.value = answered.shown(it, live())
                        written.value = got.t
                        week.value = got.week
                        link.value = got.link
                        queue.value = got.queue
                    }
                }
            } catch (_: InterruptedException) {
            }
        }
    }

    /** Sessions whose last message from the phone still shows its line. */
    private fun live() = tracker.all().filterValues { it.stage != "failed" }.keys

    fun stop() {
        worker?.interrupt()
        call?.disconnect()
        worker = null
    }

    /** Sends `text` to the session `tag`. A line under the session shows
     *  how far it got; a toast says why when it was not sent. The items it
     *  answers leave the list at once, and those it closes are dropped on
     *  the laptop once it is delivered, so they do not come back. */
    fun send(ctx: Context, tag: String, text: String) {
        val address = Store(ctx).address
        val app = ctx.applicationContext
        val nums = answers(text) + ran(text, raw.find { it.tag == tag }?.moves.orEmpty())
        val shut = closes(text)
        val dropping = raw.find { it.tag == tag }?.moves.orEmpty().filter { it.first in shut }
        tracker.sending(tag, now(), text)
        trips.value = tracker.all()
        raw.find { it.tag == tag }?.takeIf { nums.isNotEmpty() }?.let {
            answered.sent(it, nums, message = true)
            sessions.value = answered.shown(raw, live())
        }
        thread(name = "send") {
            val body = post(address, messageBody(tag, text))
            val said = body?.let(::messageReply)
            val name = body?.let(::messageName)
            if (said?.startsWith("Delivered") == true) {
                for ((num, item) in dropping) post(address, dropBody(tag, num, item))
            }
            Handler(Looper.getMainLooper()).post {
                val ok = said?.startsWith("Delivered") == true
                when {
                    ok && name != null -> tracker.sent(tag, name, now(), System.currentTimeMillis())
                    ok -> tracker.forget(tag)
                    else -> tracker.failed(tag, said ?: "no answer from the server", now())
                }
                trips.value = tracker.all()
                if (!ok && nums.isNotEmpty()) {
                    answered.failed(tag, nums)
                    sessions.value = answered.shown(raw, live())
                }
                if (!ok || name == null) Toast.makeText(app, said ?: "Not sent: no answer from the server.", Toast.LENGTH_LONG).show()
                // A fresh list at once, with the message in it.
                if (ok) {
                    again = true
                    call?.disconnect()
                }
            }
        }
    }

    /** Takes item `num` off the list of `tag`, for one answered on the
     *  laptop: it leaves the screen at once, and the session is not woken. */
    fun drop(ctx: Context, tag: String, num: Int, text: String) {
        val address = Store(ctx).address
        val app = ctx.applicationContext
        raw.find { it.tag == tag }?.let {
            answered.sent(it, setOf(num))
            sessions.value = answered.shown(raw, live())
        }
        thread(name = "drop") {
            val said = post(address, dropBody(tag, num, text))?.let(::messageReply)
            Handler(Looper.getMainLooper()).post {
                if (said?.startsWith("Dropped") != true) {
                    answered.failed(tag, setOf(num))
                    sessions.value = answered.shown(raw, live())
                }
                Toast.makeText(app, said ?: "Not dropped: no answer from the server.", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** A session's last answer, or with `earlier` the ten before it, handed
     *  to `done` on the main thread: null when the server keeps none or
     *  gives no answer. */
    fun fetch(ctx: Context, tag: String, earlier: Boolean = false, done: (Full?) -> Unit) {
        val address = Store(ctx).address
        thread(name = "answer") {
            val got = get(answerAddress(address, tag, if (earlier) "earlier" else "answer"), long = false)?.let(::parseFull)
            Handler(Looper.getMainLooper()).post { done(got) }
        }
    }

    /** Nothing about a request is logged: the address would be in it.
     *  `long` is the list's held-open request, which `stop` cuts. */
    private fun get(url: String, long: Boolean = true): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        if (long) call = c
        c.connectTimeout = 15_000
        c.readTimeout = if (long) 100_000 else 30_000
        c.useCaches = false
        if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    } finally {
        if (long) call = null
    }

    private fun post(url: String, body: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray()) }
        if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        null
    }
}
