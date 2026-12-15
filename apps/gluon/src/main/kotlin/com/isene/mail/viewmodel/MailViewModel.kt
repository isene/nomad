package com.isene.mail.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.isene.mail.data.Attachments
import com.isene.mail.data.ImapRepo
import com.isene.mail.data.Oauth
import com.isene.mail.data.Outbound
import com.isene.mail.data.ReadState
import com.isene.mail.data.Scope
import com.isene.mail.data.Deliver
import com.isene.mail.data.DraftsRepo
import com.isene.mail.data.Later
import com.isene.mail.data.Waiting
import com.isene.mail.work.LaterAlarm
import com.isene.mail.data.ReadStateRepo
import com.isene.mail.data.Settings
import com.isene.mail.data.Store
import com.isene.mail.data.SyncEngine
import com.isene.mail.data.WidgetRow
import com.isene.mail.data.WidgetStore
import com.isene.mail.widget.WidgetPush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import uniffi.fe2o3_mobile_core.Draft
import uniffi.fe2o3_mobile_core.Message
import uniffi.fe2o3_mobile_core.composeForward
import uniffi.fe2o3_mobile_core.composeReply
import uniffi.fe2o3_mobile_core.mailAttachmentBytes
import uniffi.fe2o3_mobile_core.mailBodyText

/**
 * A mail, reply or forward on its way to the compose screen: the
 * original (none for a new mail), what the core made of it, and the
 * account it would go out from.
 */
data class ComposeRequest(
    val kind: String, // "new" | "reply" | "forward"
    val original: Message?,
    val draft: Draft,
    val fromAccount: String,
    /** What a forward carries along, by name, for the screen to say so. */
    val attachmentNames: List<String> = emptyList(),
) {
    /** New mail and forwards are always mail; so is a reply to mail. The
     *  rest answer on their own channel. */
    val viaMail: Boolean get() = kind != "reply" || original?.source == "mail"
    val title: String get() = when (kind) {
        "new" -> "New mail"
        "forward" -> "Forward"
        else -> "Reply"
    }
    val channelLabel: String get() = original?.let {
        if (it.messageId.startsWith("gw_")) it.folder else "#${it.account}"
    }.orEmpty()
}

/** A message at Home, with the key and colour (0xRRGGBB) of its view. */
data class HomeRow(val m: Message, val key: String, val colour: Int?)

data class UiState(
    val mails: List<Message> = emptyList(),
    /** Message-IDs everyone agrees are read. In the state, not behind a
     *  lookup call, so a row repaints the moment a mark changes. */
    val readIds: Set<String> = emptySet(),
    /** What the list is scoped to; see [Settings.scope]. */
    val scope: String = "",
    /** The same, as the chip and the widget's header say it. */
    val scopeLabel: String = "All",
    /** Mail addresses held, for the scope menu. */
    val accounts: List<String> = emptyList(),
    /** Feeds held, as title to url, for the scope menu. */
    val feeds: List<Pair<String, String>> = emptyList(),
    /** Discord channels held, as name to id. */
    val channels: List<Pair<String, String>> = emptyList(),
    /** Saved view names, for the top of the scope menu. */
    val views: List<String> = emptyList(),
    /** A view's colour as 0xRRGGBB, for the laptop's views. */
    val viewColours: Map<String, Int> = emptyMap(),
    /** Chat platforms the relay has actually captured. Which ones is
     *  relay's business, but whether to look at all is a setting — so
     *  the group appears as soon as the folder is picked, empty or not.
     *  Absent, it is indistinguishable from a folder never chosen. */
    val chats: List<String> = emptyList(),
    val chatsConfigured: Boolean = false,
    val filter: String = "all", // "all" | "unread" | "removed"
    /** Live search needle; empty means no search. */
    val query: String = "",
    val unread: Int = 0,
    /** The unread at Home, newest first, each with the key and colour of
     *  the first Home view it is in, as the laptop's Home shows them. */
    val home: List<HomeRow> = emptyList(),
    /** Laptop drafts waiting in the shared folder, for the Home tab. */
    val drafts: Int = 0,
    /** Held in the store but hidden by a swipe or Remove all. Counted so
     *  the app can never claim messages it is not showing. */
    val hidden: Int = 0,
    val busy: Boolean = false,
    val status: String? = null,
)

class MailViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)

    /** Every header we hold, newest first. */
    private var all: List<Message> = emptyList()

    /** What the laptop says, merged. Read-only to this phone. */
    private var laptopRead: Set<String> = emptySet()

    /** See [setQuery]. */
    private var query: String = ""

    /** What the last Gmail search found; null while the list shows what is held. */
    private var found: List<Message>? = null


    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /** The message being read, with its body already decoded. */
    private val _body = MutableStateFlow<String?>(null)
    val body: StateFlow<String?> = _body.asStateFlow()

    // The store is read off the screen's thread: a parse of megabytes
    // held back the first frame, and a tap on the widget waited for it.
    init {
        refresh()
    }

    fun settingsObj() = settings

    /** A mail tapped on gluon's Home tab, for the list to open. */
    private val _pick = MutableStateFlow<Message?>(null)
    val pick: StateFlow<Message?> = _pick.asStateFlow()
    fun pick(m: Message?) { _pick.value = m }

    /** The drafts screen, asked for from the Home tab. */
    private val _wantDrafts = MutableStateFlow(false)
    val wantDrafts: StateFlow<Boolean> = _wantDrafts.asStateFlow()
    fun wantDrafts(on: Boolean) { _wantDrafts.value = on }

    fun countDrafts() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { DraftsRepo.count(ctx, settings.syncTreeUri) }
            _ui.value = _ui.value.copy(drafts = n)
        }
    }

    /** A tapped notice names its mail by id; it may have arrived after
     *  this list was read, so it is looked for after a fresh read. */
    private var wanted: String? = null
    fun pickId(id: String) { wanted = id; refresh() }

    // ---------- read state ----------

    /**
     * Re-read both halves of the world.
     *
     * The store too, not just the read state: the background worker
     * fetches into it while this ViewModel sits in memory, so a mail
     * that reached the widget was missing from the list until the next
     * manual sync.
     *
     * And the relay's queue, which is on this phone's own disk: making
     * a chat captured a minute ago wait for a network fetch was the
     * whole of why one did not show up.
     */
    fun refresh() {
        // A widget tap asks twice (the tap, then the app coming to the
        // front); the second waits for the first and runs once after it.
        if (refreshing) { again = true; return }
        refreshing = true
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val (stored, marks) = withContext(Dispatchers.IO) {
                    (SyncEngine.chats(ctx) ?: Store.load(ctx)) to
                        ReadStateRepo.loadAll(ctx, settings)
                }
                all = stored
                laptopRead = marks.filter { it.read }.map { it.messageId }.toSet()
                recompute()
            } finally {
                refreshing = false
                if (again) { again = false; refresh() }
            }
        }
        countDrafts()
    }

    private var refreshing = false
    private var again = false

    fun isRead(m: Message): Boolean = m.messageId in _ui.value.readIds

    /** Mark it read, or unread. Mail also tells the laptop. */
    fun setRead(m: Message, read: Boolean) {
        settings.localMarks = settings.localMarks + (m.messageId to read)
        recompute()
        publish(listOf(m), read)
    }

    /** Hand the mail among these to the laptop, through the shared folder. */
    private fun publish(ms: List<Message>, read: Boolean, delete: Boolean = false, saveKey: String = "") {
        val ids = ms.filter { it.source == "mail" }.map { it.messageId }
        val tree = settings.syncTreeUri
        if (ids.isEmpty() || tree.isEmpty()) return
        val ctx = getApplication<Application>()
        val days = settings.days
        viewModelScope.launch(Dispatchers.IO) {
            val ok = ReadStateRepo.publish(ctx, tree, ids, read, days) &&
                (!delete || ReadStateRepo.delete(ctx, tree, ids, days)) &&
                (saveKey.isEmpty() || ReadStateRepo.save(ctx, tree, ids, saveKey, days))
            if (!ok) status("Could not write to the shared folder; the laptop did not get this")
        }
    }

    // ---------- fetching ----------

    fun sync() {
        val ctx = getApplication<Application>()
        if (settings.accounts().isEmpty() && settings.feeds().isEmpty() &&
            settings.channels().isEmpty()
        ) {
            status("Add an account, a feed or a channel in Settings first")
            return
        }
        if (_ui.value.busy) return
        _ui.value = _ui.value.copy(busy = true, status = "Fetching…")
        viewModelScope.launch {
            // The same engine the background worker runs, so the two
            // cannot drift.
            val out = withContext(Dispatchers.IO) { SyncEngine.fetch(ctx) }
            all = out?.mails ?: all
            _ui.value = _ui.value.copy(
                busy = false,
                status = when {
                    out == null -> "Nothing configured"
                    out.failedAccounts > 0 || out.failedFeeds.isNotEmpty() || out.failedChannels > 0 ->
                        listOfNotNull(
                            out.failedAccounts.takeIf { it > 0 }?.let { "$it account(s)" },
                            out.failedFeeds.takeIf { it.isNotEmpty() }?.joinToString(", "),
                            out.failedChannels.takeIf { it > 0 }?.let { "$it of ${out.channels} channel(s)" },
                        ).joinToString(" and ", postfix = " failed")
                    // Say what is on screen, not what is in the store —
                    // "561 messages" over an empty list is a puzzle, not
                    // a status.
                    else -> {
                        // Name the feeds explicitly. Silence about them
                        // is indistinguishable from not having any, and
                        // that is exactly the confusion to avoid.
                        val h = settings.dismissed.size
                        val rss = all.count { it.source == "rss" }
                        val n = settings.feeds().size
                        buildString {
                            append(if (h > 0) "${all.size - h} shown, $h removed" else "${all.size} messages")
                            if (n > 0) append(" · $rss from $n feed(s)")
                            val chat = all.count { it.source == "discord" }
                            val cn = settings.channels().size
                            if (cn > 0) append(" · $chat from $cn channel(s)")
                            val relayed = all.count {
                                it.source != "mail" && it.source != "rss" && it.source != "discord"
                            }
                            if (settings.gatewayTreeUri.isNotEmpty()) append(" · $relayed from relay")
                        }
                    }
                },
            )
            refresh()
        }
    }

    /** Decode a message for reading, fetching the body if this is the first time. */
    fun open(m: Message) {
        _body.value = null
        val ctx = getApplication<Application>()
        if (m.raw.isNotEmpty()) {
            _body.value = mailBodyText(m.raw, m.html)
            return
        }
        if (m.source != "mail") {
            // A feed entry or a chat post arrived whole; there is no
            // second half to go and get. A feed carries HTML, Discord
            // carries the text itself.
            _body.value = mailBodyText(m.raw, m.html).ifBlank { "(nothing in this one)" }
            return
        }
        val account = settings.accounts().firstOrNull { it.address == m.account }
        if (account == null) {
            _body.value = "(no credentials for ${m.account})"
            return
        }
        viewModelScope.launch {
            val raw = withContext(Dispatchers.IO) { ImapRepo.body(account, m.messageId, m.uid.toLong(), m.folder) }
            if (raw == null) {
                _body.value = "(could not fetch this message)"
                return@launch
            }
            all = all.map { if (it.messageId == m.messageId) it.copy(raw = raw) else it }
            found = found?.map { if (it.messageId == m.messageId) it.copy(raw = raw) else it }
            _body.value = mailBodyText(raw, "")
            recompute()
            withContext(Dispatchers.IO) { Store.save(ctx, all) }
        }
    }

    fun closeBody() { _body.value = null }

    // ---------- replying and forwarding ----------

    /** Same shape as the laptop's "On …, X wrote:" line. */
    private val draftFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val addressPattern = Regex("[^\\s<>,;\"']+@[^\\s<>,;\"']+")

    /**
     * What the compose screen starts from. The core decides addressing,
     * prefixes and the quote; this only hands it the date written out in
     * the phone's zone, which the core has no table for.
     */
    fun compose(m: Message, kind: String, all: Boolean = false): ComposeRequest {
        val held = current(m.messageId) ?: m
        val date = if (held.date > 0) draftFmt.format(Date(held.date * 1000)) else ""
        val draft = if (kind == "forward") composeForward(held, date) else composeReply(held, all, date)
        val accounts = settings.accounts()
        // Out from the address it came to, when that is one of ours: a
        // reply to work mail goes from the work address.
        val came = addressPattern.findAll(held.to.lowercase()).map { it.value }.toSet()
        val from = fromAddresses().firstOrNull { it in came }
            ?: accounts.firstOrNull { it.address == held.account }?.address
            ?: accounts.firstOrNull()?.address ?: ""
        val names = if (kind == "forward") Attachments.list(held.raw).map { it.filename } else emptyList()
        return ComposeRequest(kind, held, draft, from, names)
    }

    /** Every address mail can go out from: the accounts, their send-as
     *  addresses and the Microsoft 365 one. */
    fun fromAddresses(): List<String> =
        (settings.accounts().map { it.address.lowercase() } + settings.sendAs().keys + listOfNotNull(settings.graph()?.address))
            .distinct().sorted()

    /**
     * Who a word in the To or Cc box may be: the senders of mail on this
     * phone whose name or address has it, newest first, one per address,
     * as kastrup's To prompt finds them. Runs on a keystroke only.
     */
    fun contacts(word: String): List<String> = contactsIn(all, word)

    /** A new mail, from the address the last mail went from. */
    fun composeNew(): ComposeRequest = ComposeRequest(
        "new", null,
        Draft(to = "", cc = "", subject = "", body = "", inReplyTo = "", references = ""),
        settings.lastFrom.takeIf { it in fromAddresses() } ?: settings.accounts().firstOrNull()?.address ?: "",
    )

    /**
     * Out it goes, on the channel the original came in on. Mail and
     * every forward over SMTP; a Discord post back to its channel; a
     * relayed chat through relay's outbox.
     */
    fun send(
        req: ComposeRequest, from: String, to: String, cc: String, subject: String, body: String,
        picked: List<Uri>, onResult: (String?) -> Unit,
    ) {
        if (_ui.value.busy) return
        val ctx = getApplication<Application>()
        _ui.value = _ui.value.copy(busy = true, status = "Sending…")
        viewModelScope.launch {
            val o = req.original
            val err = withContext(Dispatchers.IO) {
                when {
                    req.viaMail -> {
                        val atts = outgoing(ctx, req, picked)
                        if (atts == null) NOT_READ
                        else Deliver.mail(ctx, settings, from, to, cc, subject, body, req.draft.inReplyTo, req.draft.references, atts)
                    }
                    o == null -> "Nothing to reply to here"
                    o.messageId.startsWith("gw_") ->
                        Outbound.gateway(ctx, settings.gatewayTreeUri, o.folder, o.account, body)
                    o.source == "discord" -> Outbound.discord(settings.discordToken(), o.folder, body)
                    else -> "Nothing to reply to here"
                }
            }
            if (err == null && req.viaMail) settings.lastFrom = from.lowercase()
            _ui.value = _ui.value.copy(
                busy = false,
                status = err ?: when {
                    req.viaMail -> "Sent"
                    o?.messageId?.startsWith("gw_") == true -> "Handed to relay — it sends while the notification is up"
                    else -> "Posted"
                },
            )
            onResult(err)
        }
    }

    /**
     * Keep a message on this phone until [at], when LaterAlarm wakes the
     * phone and it goes out on the same channel [send] would use.
     */
    fun later(
        req: ComposeRequest, from: String, to: String, cc: String, subject: String, body: String, at: Long,
        picked: List<Uri>, onResult: (String?) -> Unit,
    ) {
        val ctx = getApplication<Application>()
        val o = req.original
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val id = Later.newId(System.currentTimeMillis())
                val first = Later.firstLine(body)
                val w = when {
                    req.viaMail -> Waiting(
                        id, at, Waiting.MAIL, subject.ifBlank { "(no subject)" }, to,
                        mapOf(
                            "from" to from, "to" to to, "cc" to cc, "subject" to subject, "body" to body,
                            "inReplyTo" to req.draft.inReplyTo, "references" to req.draft.references,
                        ),
                    )
                    o == null -> null
                    o.messageId.startsWith("gw_") -> Waiting(
                        id, at, Waiting.GATEWAY, first, req.channelLabel,
                        mapOf("folder" to o.folder, "account" to o.account, "body" to body),
                    )
                    o.source == "discord" -> Waiting(
                        id, at, Waiting.DISCORD, first, req.channelLabel, mapOf("folder" to o.folder, "body" to body),
                    )
                    else -> null
                } ?: return@withContext "Nothing to reply to here"
                // Read now: the phone may restart before it goes, and the picker's leave to read ends then.
                val atts = if (req.viaMail) outgoing(ctx, req, picked) ?: return@withContext NOT_READ else emptyList()
                runCatching { Later.save(ctx, w, atts); LaterAlarm.arm(ctx) }.exceptionOrNull()?.let { "Could not keep it: ${it.message}" }
            }
            if (err == null && req.viaMail) settings.lastFrom = from.lowercase()
            status(err ?: "Goes ${Later.stamp(at, System.currentTimeMillis())}; it waits under Laptop drafts")
            onResult(err)
        }
    }

    /** What a mail carries: a forward's attachments, then the files picked on the compose
     *  screen. Null when a picked file cannot be read, so nothing goes without it. */
    private fun outgoing(ctx: Context, req: ComposeRequest, picked: List<Uri>): List<Outbound.Attachment>? {
        val mine = picked.map { Attachments.picked(ctx, it) ?: return null }
        val o = req.original
        return (if (o != null && req.kind == "forward") forwardAttachments(o) else emptyList()) + mine
    }

    /** The original's attachments, bytes and all, for a forward. */
    private fun forwardAttachments(m: Message): List<Outbound.Attachment> =
        Attachments.list(m.raw).mapIndexedNotNull { i, a ->
            runCatching { mailAttachmentBytes(m.raw, i.toUInt()) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { Outbound.Attachment(a.filename, a.mimeType, it) }
        }

    /** The stored copy, which may have gained a body since the list was built. */
    fun current(messageId: String): Message? = all.firstOrNull { it.messageId == messageId }

    // ---------- filters ----------

    /**
     * Archive: off this phone's list and marked read, which reaches the
     * laptop for mail. The mail stays on the laptop and in Gmail.
     */
    fun dismiss(m: Message) = archive(listOf(m))

    /** Everything the list is showing. Bulk actions act on what you can
     *  see, never on what a filter is hiding. */
    fun dismissAll() = archive(_ui.value.mails)

    private fun archive(ms: List<Message>) {
        if (ms.isEmpty()) return
        val ids = ms.map { it.messageId }.toSet()
        settings.dismissed = settings.dismissed + ids
        settings.localMarks = settings.localMarks + ids.associateWith { true }
        undoable = ids
        recompute()
        publish(ms, read = true)
        status((if (ids.size == 1) "Archived" else "${ids.size} archived") + " — tap to undo")
    }

    fun saveFolders() = settings.saveFolders()

    /** Off this phone's list, marked read, and filed in the laptop's save
     *  folder `key`, as `s` and that key would file it there. */
    fun saveTo(m: Message, key: String, name: String) {
        settings.dismissed = settings.dismissed + m.messageId
        settings.localMarks = settings.localMarks + (m.messageId to true)
        undoable = emptySet()
        recompute()
        publish(listOf(m), read = true, saveKey = key)
        status(if (settings.syncTreeUri.isEmpty()) "Pick the shared folder to reach the laptop" else "Saved to $name on the laptop")
    }

    /** Off this phone's list, and deleted from kastrup on the laptop. Gmail
     *  keeps its copy. */
    fun delete(m: Message) {
        settings.dismissed = settings.dismissed + m.messageId
        settings.localMarks = settings.localMarks + (m.messageId to true)
        undoable = emptySet()
        recompute()
        publish(listOf(m), read = true, delete = true)
        status(if (settings.syncTreeUri.isEmpty()) "Deleted here; pick the shared folder to reach the laptop" else "Deleted here and sent to the laptop")
    }

    /**
     * Mark everything on screen read. This publishes, like every other
     * explicit mark here, so it reaches the laptop too.
     *
     * The upsert is done in Kotlin rather than through [setReadMark] per
     * message: that call marshals the whole list across the FFI each
     * time, so a few hundred messages would cost tens of thousands of
     * conversions for a single tap.
     */
    fun markAllRead() {
        val readIds = _ui.value.readIds
        val ids = _ui.value.mails.map { it.messageId }.filter { it !in readIds }
        if (ids.isEmpty()) { status("Nothing unread here"); return }
        settings.localMarks = settings.localMarks + ids.associateWith { true }
        recompute()
        publish(_ui.value.mails.filter { it.messageId in ids }, read = true)
        status("${ids.size} marked read")
    }

    /**
     * Bring back everything archived on this phone. The messages were
     * never gone, since a swipe only adds an id to a local set, so this
     * empties it. They stay marked read.
     */
    fun restoreRemoved() {
        val n = settings.dismissed.size
        if (n == 0) { status("Nothing archived"); return }
        settings.dismissed = emptySet()
        undoable = emptySet()
        recompute()
        status("$n restored")
    }

    /** Put one back on the list. The swipe action while looking at the
     *  removed ones — the same gesture, the other way. */
    fun restore(m: Message) {
        settings.dismissed = settings.dismissed - m.messageId
        undoable = emptySet()
        recompute()
        status("Restored")
    }

    /** Also the status line's tap target, so it clears when there is
     *  nothing to take back. */
    fun undoDismiss() {
        if (undoable.isEmpty()) { status(null); return }
        settings.dismissed = settings.dismissed - undoable
        undoable = emptySet()
        recompute()
        status(null)
    }

    /** The last dismissal — a batch, so an accidental Remove all is as
     *  reversible as an accidental swipe. */
    private var undoable: Set<String> = emptySet()

    fun setFilter(f: String) { settings.filter = f; recompute() }

    /** Transient by design: a search is a question about now, and coming
     *  back tomorrow to a list still narrowed by it reads as lost mail. */
    fun setQuery(q: String) { query = q; found = null; recompute() }

    /**
     * Enter in the search field: Gmail searches all mail of every account
     * on its own server, in the words the Gmail app takes. The list shows
     * the 40 newest hits of each until the words change.
     */
    fun searchGmail() {
        val words = query.trim()
        val accounts = settings.accounts()
        if (words.isEmpty() || accounts.isEmpty()) return
        _ui.value = _ui.value.copy(busy = true)
        viewModelScope.launch {
            val got = withContext(Dispatchers.IO) {
                accounts.map { a -> async { ImapRepo.search(a, words) } }.awaitAll()
            }
            _ui.value = _ui.value.copy(busy = false)
            if (words != query.trim()) return@launch   // the words changed meanwhile
            val hits = got.filterNotNull().flatten().distinctBy { it.messageId }.sortedByDescending { it.date }
            found = hits
            recompute()
            val failed = accounts.filterIndexed { i, _ -> got[i] == null }
            val why = failed.firstNotNullOfOrNull { ImapRepo.errors[it.address] }?.let { ": $it" } ?: ""
            status("${hits.size} on Gmail for “$words”" + if (failed.isNotEmpty()) "; ${failed.size} account(s) failed$why" else "")
        }
    }

    fun setScope(s: String) { settings.scope = s; recompute() }

    /** Back from a mail begun here: keep it in the shared drafts, where
     *  the laptop's `+` and this phone's Drafts both list it. */
    fun keepDraft(from: String, to: String, cc: String, subject: String, body: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                val name = "phone_${System.currentTimeMillis() / 1000}.eml"
                DraftsRepo.create(ctx, settings.syncTreeUri, name, DraftsRepo.mailText(from, to, cc, subject, body))
            }
            status(err ?: "Kept in the drafts")
            countDrafts()
        }
    }

    /** The mail list through the Home views, as Home shows them. */
    fun showHome() = setScope(Scope.home(settings).joinToString("\t"))

    fun status(s: String?) { _ui.value = _ui.value.copy(status = s) }

    fun clearStatus() = status(null)

    private fun inScope(m: Message, scope: String): Boolean =
        Scope.matches(m, scope, settings)

    private fun recompute() {
        // One row per id, always. The list keys on the Message-ID, and
        // Compose throws the moment two rows claim the same key — which
        // took the app down on launch, over and over, because the
        // offending pair was in the store and every start read it back.
        // Newest wins: the list is sorted newest first.
        all = all.distinctBy { it.messageId }
        wanted?.let { id -> wanted = null; all.firstOrNull { it.messageId == id }?.let { _pick.value = it } }
        val filter = settings.filter
        // The laptop's view, with this phone's own overrides on top.
        val readIds = ReadState.merge(laptopRead, settings.localMarks)
        val gone = settings.gone()
        val here = all.filter { it.messageId !in gone }
        // The removed view is the same list read the other way round: it
        // is the only one that looks at what a swipe hid. Everything else
        // — the counts, the widget — still means the visible ones.
        val scope = settings.scope
        val base = if (filter == "removed") all.filter { it.messageId in gone } else here
        val shown = found ?: base
            .filter { inScope(it, scope) }
            .filter { filter != "unread" || it.messageId !in readIds }
            // Sender, recipient, subject. Not the body: mail bodies are
            // fetched when opened, so most rows have none to search, and
            // a search that matches only the ones you already read is
            // worse than one that says what it looks at.
            .filter {
                query.isBlank() || listOf(it.from, it.to, it.subject)
                    .any { f -> f.contains(query, ignoreCase = true) }
            }
        // The unread count for the chip, through the scope the list uses.
        // Home and the widget have their own list: the Home views.
        val unread = here
            .filter { inScope(it, scope) }
            .filter { it.messageId !in readIds }
        // Home: everything unread when no view is saved.
        val homeViews = settings.homeViews()
        val home = here.filter { it.messageId !in readIds }.mapNotNull { m ->
            if (homeViews.isEmpty()) HomeRow(m, "", null)
            else homeViews.firstOrNull { inScope(m, "view:${it.name}") }
                ?.let { HomeRow(m, it.key.ifEmpty { it.name.take(1) }, it.colour) }
        }
        _ui.value = _ui.value.copy(
            mails = shown,
            readIds = readIds,
            scope = scope,
            scopeLabel = Scope.label(scope, settings, short = true),
            // From what is CONFIGURED, not from what has arrived. Built
            // from the store, a channel that has fetched nothing yet is
            // absent from the menu, which reads as "the app has never
            // heard of it" — indistinguishable from a failed import, and
            // that is exactly the question the menu should answer.
            accounts = settings.accounts().map { it.address }.sorted(),
            // A feed carries its title in `account` and its url in
            // `folder`; the url is the identity, the title is the label.
            feeds = settings.feeds().map { it.title to it.url }.sortedBy { it.first },
            channels = settings.channels().map { it.name to it.id }.sortedBy { it.first },
            views = settings.views().map { it.name },
            viewColours = settings.views().mapNotNull { v -> v.colour?.let { v.name to it } }.toMap(),
            chats = all.map { it.source }
                .filter { it != "mail" && it != "rss" && it != "discord" }
                .distinct().sorted(),
            chatsConfigured = settings.gatewayTreeUri.isNotEmpty(),
            filter = filter,
            query = query,
            unread = unread.size,
            home = home,
            hidden = all.size - here.size,
        )
        publishWidget(home.map { it.m })
    }

    /** Feed the home screen. Writes and redraws only when the summary
     *  actually moved, so this is a string compare on most passes. */
    private fun publishWidget(unread: List<Message>) {
        val ctx = getApplication<Application>()
        val rows = unread.map {
            WidgetRow(
                from = it.from.substringBefore('<').trim().trim('"')
                    .ifEmpty { it.from.trim().trim('<', '>') },
                subject = it.subject,
                id = it.messageId,
            )
        }
        if (!WidgetStore.save(ctx, unread.size, rows)) return
        // App-lifetime scope: leaving the app must not cancel the push.
        WidgetPush.now(ctx)
    }
}

private const val NOT_READ = "Could not read a picked file"

/** [MailViewModel.contacts] over a given list, for the tests. */
internal fun contactsIn(all: List<Message>, word: String): List<String> {
    val seen = HashSet<String>()
    val address = Regex("[^\\s<>,;\"']+@[^\\s<>,;\"']+")
    return all.filter { it.source == "mail" && '@' in it.from && it.from.contains(word, ignoreCase = true) }
        .sortedByDescending { it.date }
        .filter { seen.add(address.find(it.from.lowercase())?.value ?: it.from) }
        .take(5).map { it.from.trim() }
}
