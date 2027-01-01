package com.isene.mail.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.ReplyAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import uniffi.fe2o3_mobile_core.mailHtml
import androidx.compose.runtime.remember
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isene.mail.data.Attachments
import com.isene.mail.viewmodel.ComposeRequest
import com.isene.mail.viewmodel.MailViewModel
import com.isene.mail.viewmodel.UiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import uniffi.fe2o3_mobile_core.Message

private val LINK = androidx.compose.ui.graphics.Color(0xFF7FC8E8)

private val dayFmt = SimpleDateFormat("d MMM", Locale.getDefault())
private val fullFmt = SimpleDateFormat("EEE d MMM yyyy HH:mm", Locale.getDefault())

/**
 * "Someone <s@x>" reads better as "Someone" in a narrow list.
 *
 * Only mail is shaped that way. A feed or a channel name can contain
 * anything, and cutting it at the first `<` turned one author into the
 * single letter "a".
 */
private fun shortFrom(m: Message): String {
    if (m.source != "mail") return m.from
    val name = m.from.substringBefore('<').trim().trim('"')
    return name.ifEmpty { m.from.trim().trim('<', '>') }
}

@Composable
fun MailList(vm: MailViewModel, ui: UiState, modifier: Modifier = Modifier, onOpen: (Message) -> Unit) {
    if (ui.mails.isEmpty() && ui.accounts.isEmpty()) {
        val load = rememberSetupLoader(vm)
        Column(
            modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Button(onClick = { load.launch(arrayOf("*/*")) }) { Text("Load setup file") }
            Text(
                "Pick gluon-setup.json from the laptop.",
                Modifier.padding(top = 16.dp),
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        return
    }
    if (ui.mails.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                when {
                    ui.filter == "removed" -> "Nothing archived on this phone."
                    else -> "Nothing here. Tap ↻ to fetch."
                },
                Modifier.padding(32.dp),
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        return
    }
    // No navigationBarsPadding here: the Scaffold's content padding
    // already carries the system bar inset, and adding it again would
    // leave a second gap the height of the nav bar.
    LazyColumn(modifier.fillMaxSize()) {
        items(ui.mails, key = { it.messageId }) { m ->
            val read = m.messageId in ui.readIds
            // Swipe left archives the message; swipe right deletes a mail
            // as Delete does (other rows archive either way). In the list
            // of archived ones, a swipe puts it back. Archiving marks mail
            // read on the laptop too; the mail itself stays there.
            val removedView = ui.filter == "removed"
            val canDelete = !removedView && m.source == "mail"
            val swipe = rememberSwipeToDismissBoxState(
                confirmValueChange = { v ->
                    when {
                        v == SwipeToDismissBoxValue.Settled -> false
                        removedView -> { vm.restore(m); true }
                        v == SwipeToDismissBoxValue.StartToEnd && canDelete -> { vm.delete(m); true }
                        else -> { vm.dismiss(m); true }
                    }
                },
            )
            SwipeToDismissBox(
                state = swipe,
                backgroundContent = {
                    val deleting = canDelete && swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                        contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                            Alignment.CenterStart
                        } else {
                            Alignment.CenterEnd
                        },
                    ) {
                        Text(
                            when {
                                removedView -> "put back"
                                deleting -> "delete"
                                else -> "remove here"
                            },
                            fontSize = 12.sp,
                            color = if (deleting) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        )
                    }
                },
            ) {
                Column(
                    Modifier.background(MaterialTheme.colorScheme.background)
                        .fillMaxWidth().clickable { onOpen(m) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            shortFrom(m),
                            Modifier.weight(1f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            fontWeight = if (read) FontWeight.Normal else FontWeight.Bold,
                            color = if (read) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                        )
                        if (m.hasAttachments) {
                            Text("📎", fontSize = 12.sp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (m.date > 0) dayFmt.format(Date(m.date * 1000)) else "",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    Text(
                        when (m.source) { "rss" -> "◆ "; "discord" -> "● "; else -> "" } + m.subject,
                        fontSize = 13.sp,
                        maxLines = 2,
                        fontWeight = if (read) FontWeight.Normal else FontWeight.SemiBold,
                        color = if (read) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageScreen(
    vm: MailViewModel,
    mail: Message,
    onBack: () -> Unit,
    onCompose: (ComposeRequest) -> Unit,
) {
    val body by vm.body.collectAsState()
    val ui by vm.ui.collectAsState()
    LaunchedEffect(mail.messageId) { vm.open(mail) }
    val read = mail.messageId in ui.readIds

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.closeBody(); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                // The subject sits above the headers, where it has room to
                // wrap; here the four buttons left room for one character.
                title = {},
                actions = {
                    // A feed has nobody to answer. Everything else does:
                    // mail by mail, a channel post on the channel, a
                    // relayed chat through relay.
                    val canReply = mail.source == "mail" || mail.source == "discord" ||
                        mail.messageId.startsWith("gw_")
                    // Mail quotes the body, so the body must be here first.
                    val ready = mail.source != "mail" || body != null
                    if (canReply) {
                        IconButton(enabled = ready, onClick = { onCompose(vm.compose(mail, "reply")) }) {
                            Icon(Icons.AutoMirrored.Filled.Reply, "Reply")
                        }
                    }
                    if (mail.source == "mail") {
                        IconButton(enabled = ready, onClick = { onCompose(vm.compose(mail, "reply", all = true)) }) {
                            Icon(Icons.AutoMirrored.Filled.ReplyAll, "Reply all")
                        }
                    }
                    IconButton(enabled = ready, onClick = { onCompose(vm.compose(mail, "forward")) }) {
                        Icon(Icons.AutoMirrored.Filled.Forward, "Forward")
                    }
                    // What is used less often, so the button row stays on the screen.
                    val ctx = LocalContext.current
                    Box {
                        var more by remember { mutableStateOf(false) }
                        IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(more, { more = false }) {
                            // Android's print screen, where "Save as PDF" is one of the printers.
                            DropdownMenuItem(text = { Text("Print") }, enabled = body != null, onClick = {
                                more = false
                                val m = vm.current(mail.messageId) ?: mail
                                val html = if (m.html.isNotBlank() || m.raw.contains("text/html", ignoreCase = true)) {
                                    mailHtml(m.raw, m.html).replace("src=\"http://", "src=\"https://", ignoreCase = true)
                                } else null
                                val rows = listOf(
                                    "From" to mail.from, "To" to mail.to,
                                    "Date" to if (mail.date > 0) fullFmt.format(Date(mail.date * 1000)) else "",
                                )
                                printMail(ctx, mail.subject.ifBlank { "Mail" }, MailOut.printHtml(mail.subject, rows, html, body ?: ""))
                            })
                        }
                    }
                },
            )
        },
        bottomBar = {
            // Scaffold insets its content but not its bars, so this is
            // what keeps the buttons clear of the system navigation.
            val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            Row(
                // Five buttons can be wider than the screen: they keep their
                // size and the row scrolls sideways. A button that shared
                // out the space left over was squeezed to a tall sliver.
                Modifier.fillMaxWidth().navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Opening a mail publishes nothing; these buttons do, so
                // the laptop hears only what you chose.
                Button(onClick = { vm.setRead(mail, !read) }, contentPadding = tight) {
                    Text(if (read) "Unread" else "Read")
                }
                if (mail.link.isNotEmpty()) {
                    val ctx = LocalContext.current
                    OutlinedButton(contentPadding = tight, onClick = {
                        runCatching {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(mail.link),
                                )
                            )
                        }
                    }) { Text("Open") }
                }
                OutlinedButton(onClick = { vm.dismiss(mail); vm.closeBody(); onBack() }, contentPadding = tight) {
                    Text("Archive")
                }
                if (mail.source == "mail") {
                    OutlinedButton(onClick = { vm.delete(mail); vm.closeBody(); onBack() }, contentPadding = tight) {
                        Text("Delete")
                    }
                    // The laptop's `s` folders, named as its hint names them.
                    val folders = remember { vm.saveFolders() }
                    if (folders.isNotEmpty()) Box {
                        var open by remember { mutableStateOf(false) }
                        OutlinedButton(onClick = { open = true }, contentPadding = tight) { Text("Save") }
                        DropdownMenu(open, { open = false }) {
                            folders.forEach { f ->
                                DropdownMenuItem(text = { Text("s${f.key}  ${f.name}") }, onClick = {
                                    open = false
                                    vm.saveTo(mail, f.key, f.name); vm.closeBody(); onBack()
                                })
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (mail.subject.isNotBlank()) {
                Text(mail.subject, Modifier.padding(bottom = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            // The same two fields mean different things per channel, so
            // they are labelled for the channel rather than for mail.
            HeaderRow(
                when (mail.source) { "rss" -> "Feed"; "discord" -> "From"; else -> "From" },
                mail.from,
            )
            HeaderRow(
                when (mail.source) { "rss" -> "Author"; "discord" -> "Channel"; else -> "To" },
                if (mail.source == "discord") mail.account else mail.to,
            )
            HeaderRow("Date", if (mail.date > 0) fullFmt.format(Date(mail.date * 1000)) else "—")
            HeaderRow("Account", mail.account)
            Spacer(Modifier.width(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Spacer(Modifier.width(8.dp))
            // Only once the body is here: the attachments live in the same
            // raw message, so before it arrives there is nothing to list.
            val held = vm.current(mail.messageId) ?: mail
            if (body != null && held.raw.isNotEmpty()) {
                AttachmentRows(held.raw) { msg -> vm.status(msg) }
            }
            if (body == null) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            } else {
                // Text first, so no sender's server learns you opened it;
                // one tap shows the mail as it was sent, pictures and all.
                var pictures by remember(mail.messageId) { mutableStateOf(false) }
                val hasHtml = held.html.isNotBlank() || held.raw.contains("text/html", ignoreCase = true)
                if (pictures) {
                    val html = remember(held.raw, held.html) { mailHtml(held.raw, held.html) }
                    MailWeb(html.replace("src=\"http://", "src=\"https://", ignoreCase = true)) { msg -> vm.status(msg) }
                } else {
                    if (hasHtml) {
                        OutlinedButton(onClick = { pictures = true }) { Text("Show pictures") }
                    }
                    Text(linkify(body!!), fontSize = 14.sp, fontFamily = FontFamily.SansSerif)
                }
            }
        }
    }
}

/**
 * The mail's own HTML. No JavaScript and no file access; a tapped link
 * opens in the browser. Android refuses plain http, so picture links are
 * asked for over https. A held picture is saved in Downloads.
 */
@Composable
private fun MailWeb(html: String, onStatus: (String) -> Unit) {
    AndroidView(
        factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                setOnLongClickListener {
                    val hit = hitTestResult
                    when (hit.type) {
                        WebView.HitTestResult.IMAGE_TYPE -> hit.extra?.let { onStatus(savePicture(c, it)) }
                        // A picture inside a link: the hit holds the link, so ask for the picture.
                        WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> requestImageRef(
                            Handler(Looper.getMainLooper()) { m ->
                                m.data.getString("url")?.let { onStatus(savePicture(c, it)) }
                                true
                            }.obtainMessage()
                        )
                        else -> return@setOnLongClickListener false
                    }
                    true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                        runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, req.url)) }
                        return true
                    }
                }
                loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Save a picture from a mail in Downloads, and say what happened. */
private fun savePicture(ctx: Context, url: String): String {
    val name = MailOut.pictureName(url, System.currentTimeMillis())
    if (url.startsWith("data:")) {
        val bytes = MailOut.dataBytes(url) ?: return "Could not save this picture"
        val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name) }
        val ok = runCatching {
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        }.isSuccess
        return if (ok) "Saved $name in Downloads" else "Could not save this picture"
    }
    if (!url.startsWith("http")) return "Could not save this picture"
    val request = DownloadManager.Request(android.net.Uri.parse(url))
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
    return if (runCatching { ctx.getSystemService(DownloadManager::class.java).enqueue(request) }.isSuccess)
        "Saving $name in Downloads" else "Could not save this picture"
}

/** The page being printed: Android needs it alive until its print screen has the pages. */
private var printing: WebView? = null

/** Lay the mail out in a page of its own and hand it to Android's print screen. */
private fun printMail(ctx: Context, name: String, html: String) {
    val web = WebView(ctx)
    web.settings.javaScriptEnabled = false
    web.settings.allowFileAccess = false
    web.webViewClient = object : WebViewClient() {
        var done = false
        override fun onPageFinished(view: WebView, url: String?) {
            if (done) return
            done = true
            ctx.getSystemService(PrintManager::class.java)
                .print(name, view.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
        }
    }
    web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    printing = web
}

/** The parts of saving and printing that need no phone, kept apart so tests reach them. */
internal object MailOut {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** The page to print: subject, the header rows that have a value, then the mail. */
    fun printHtml(subject: String, rows: List<Pair<String, String>>, html: String?, text: String): String {
        val head = rows.filter { it.second.isNotBlank() }
            .joinToString("") { (k, v) -> "<tr><th>${esc(k)}</th><td>${esc(v)}</td></tr>" }
        val content = html ?: "<pre style=\"white-space:pre-wrap;font:inherit\">${esc(text)}</pre>"
        return "<!doctype html><meta charset=utf-8><title>${esc(subject)}</title>" +
            "<style>body{font:14px sans-serif;color:#000;background:#fff}" +
            "table.h{border-collapse:collapse;margin-bottom:1em}table.h th{text-align:left;padding-right:1em;color:#555}</style>" +
            "<h2>${esc(subject)}</h2><table class=h>$head</table><hr>$content"
    }

    /** A file name for a picture: the link's own, or one made from the time and the picture's type. */
    fun pictureName(url: String, now: Long): String {
        if (url.startsWith("data:")) {
            val ext = when (val type = url.removePrefix("data:").substringBefore(';').substringBefore(',')) {
                "image/jpeg" -> "jpg"
                "image/svg+xml" -> "svg"
                else -> type.substringAfter("image/", "").ifEmpty { "png" }
            }
            return "picture-$now.$ext"
        }
        val own = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            .filter { it.isLetterOrDigit() || it in "._-" }.take(80)
        return if ('.' in own.drop(1)) own else "picture-$now.jpg"
    }

    /** The bytes of a `data:...;base64,` picture, or null for any other link. */
    fun dataBytes(url: String): ByteArray? {
        if (!url.startsWith("data:") || !url.substringBefore(',', "").endsWith(";base64")) return null
        return runCatching { java.util.Base64.getMimeDecoder().decode(url.substringAfter(',')) }.getOrNull()
    }
}

private val URL_RE = Regex("""(https?://[^\s<>"')\]]+)""")

/**
 * The body with its URLs made tappable.
 *
 * A mail whose whole point is a link is not much use as flat text you
 * have to retype. Trailing punctuation is left out of the link: a URL at
 * the end of a sentence takes the full stop with it otherwise, and the
 * result 404s.
 */
private fun linkify(text: String): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in URL_RE.findAll(text)) {
        append(text.substring(at, m.range.first))
        val url = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '\u00a0')
        withLink(LinkAnnotation.Url(url)) {
            withStyle(SpanStyle(color = LINK, textDecoration = TextDecoration.Underline)) {
                append(linkLabel(url))
            }
        }
        // Whatever the trim gave back is ordinary text again.
        append(m.value.substring(url.length))
        at = m.range.last + 1
    }
    append(text.substring(at))
}

/**
 * What a link shows: a URL over 60 characters as its host and "/…", the
 * way kastrup shows it on the laptop. A tap still opens the whole URL; a
 * tracking link no longer fills the screen.
 */
internal fun linkLabel(url: String): String {
    if (url.length <= 60) return url
    val rest = url.substringAfter("://")
    val host = rest.substringBefore('/')
    return if (rest.substringAfter('/', "").isEmpty()) host else "$host/…"
}

/**
 * A row per attachment; tapping writes it to the cache and hands it to
 * whatever app can open it.
 */
@Composable
private fun AttachmentRows(raw: String, onStatus: (String) -> Unit) {
    val ctx = LocalContext.current
    // Parsing walks the whole message, so do it once per message rather
    // than on every recomposition.
    val list = remember(raw) { Attachments.list(raw) }
    if (list.isEmpty()) return

    list.forEachIndexed { i, a ->
        Row(
            Modifier.fillMaxWidth()
                .clickable {
                    val uri = Attachments.save(ctx, raw, i, a.filename)
                    when {
                        uri == null -> onStatus("Could not read ${a.filename}")
                        !Attachments.open(ctx, uri, a.mimeType) ->
                            onStatus("Nothing here opens ${a.mimeType}")
                        else -> {}
                    }
                }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("📎", fontSize = 14.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                a.filename,
                Modifier.weight(1f),
                fontSize = 13.sp,
                maxLines = 1,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                Attachments.humanSize(a.size),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.secondary,
            )
            TextButton(onClick = {
                val uri = Attachments.save(ctx, raw, i, a.filename)
                if (uri == null || !Attachments.share(ctx, uri, a.mimeType)) onStatus("Could not share ${a.filename}")
            }) { Text("Share", fontSize = 12.sp) }
        }
    }
    Spacer(Modifier.width(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    Spacer(Modifier.width(8.dp))
}

@Composable
private fun HeaderRow(key: String, value: String) {
    if (value.isBlank()) return
    Row {
        Text(
            key,
            Modifier.width(64.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
    }
}
