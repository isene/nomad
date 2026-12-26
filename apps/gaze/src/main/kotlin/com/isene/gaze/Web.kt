package com.isene.gaze

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** How many tabs this run has made. */
private var made = 0

/**
 * One tab. Its WebView is made when the tab is first shown. A private tab
 * is in no history and no file, and keeps its cookies apart from the rest.
 */
class Tab(url: String, title: String, val private: Boolean = false) {
    /** What the tab list knows it by, so a tab keeps its row while it is dragged. */
    val id = made++
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var progress by mutableIntStateOf(100)
    var web: WebView? = null
    /** The pages the tab came through in the last run, until its WebView is made. */
    var kept: ByteArray? = null
}

/**
 * The pages this WebView came through, as bytes for a file: what it keeps
 * for "back" and "forward". Null when it has been nowhere.
 */
fun WebView.pages(): ByteArray? {
    val state = Bundle()
    if (saveState(state) == null) return null
    val out = ByteArrayOutputStream()
    DataOutputStream(out).use { d ->
        for (key in state.keySet()) {
            val bytes = state.getByteArray(key) ?: continue
            d.writeUTF(key)
            d.writeInt(bytes.size)
            d.write(bytes)
        }
    }
    return out.toByteArray().takeIf { it.isNotEmpty() }
}

/**
 * Give a new WebView the pages a tab came through; it opens the last one.
 * False when the bytes are of no use.
 */
fun WebView.restorePages(saved: ByteArray): Boolean = runCatching {
    val state = Bundle()
    DataInputStream(saved.inputStream()).use { d ->
        while (d.available() > 0) {
            val key = d.readUTF()
            state.putByteArray(key, ByteArray(d.readInt()).also { d.readFully(it) })
        }
    }
    restoreState(state) != null
}.getOrDefault(false)

/**
 * A WebView that reloads when you pull down past the top of the page.
 * The pull counts only when the drag starts at the top and the page has
 * no scrolling left, so a map or a scrolling panel keeps its drag.
 */
@SuppressLint("ViewConstructor")
class PageView(private val a: MainActivity, private val tab: Tab) : WebView(a) {
    private val far = 120 * resources.displayMetrics.density

    /** In a private tab the keyboard is asked to learn nothing of what is typed. */
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        super.onCreateInputConnection(outAttrs).also {
            if (tab.private) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
    private var atTop = false
    private var past = false
    private var from = -1f

    override fun onOverScrolled(x: Int, y: Int, clampedX: Boolean, clampedY: Boolean) {
        super.onOverScrolled(x, y, clampedX, clampedY)
        if (atTop && clampedY && y == 0) past = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                atTop = scrollY == 0
                past = false
                from = -1f
            }
            MotionEvent.ACTION_MOVE -> if (past) {
                if (from < 0) from = e.y
                a.pull = ((e.y - from) / far).coerceIn(0f, 1f)
            }
            MotionEvent.ACTION_UP -> {
                if (a.pull >= 1f) reload()
                stop()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> stop()
        }
        return super.onTouchEvent(e)
    }

    private fun stop() {
        atTop = false
        past = false
        a.pull = 0f
    }
}

/**
 * The WebView of a tab. Null for a private tab that could not get its own
 * profile: such a tab must not load at all, or it would use your cookies.
 */
@SuppressLint("SetJavaScriptEnabled")
fun newWebView(a: MainActivity, tab: Tab): WebView? {
    val view = PageView(a, tab)
    if (tab.private) {
        // WebView takes this only before anything else is done with the view.
        if (runCatching { WebViewCompat.setProfile(view, a.privateProfile()) }.isFailure) {
            view.destroy()
            return null
        }
        // Android's own autofill neither fills nor saves in a private tab.
        view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    }
    return view.apply { setUp(a, tab) }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebView.setUp(a: MainActivity, tab: Tab) {
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        builtInZoomControls = true
        displayZoomControls = false
        mediaPlaybackRequiresUserGesture = true
        // A link to a new window opens in this tab.
        setSupportMultipleWindows(false)
    }
    addJavascriptInterface(Bridge(a, tab), "gazeBridge")
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        WebViewCompat.addDocumentStartJavaScript(this, DESKTOP_SCRIPT, setOf("*"))
    }

    // Holding a link or a picture asks what to do with it. Holding anything
    // else keeps WebView's own answer: marking text.
    setOnLongClickListener {
        val hit = hitTestResult
        when (hit.type) {
            WebView.HitTestResult.IMAGE_TYPE -> a.hold("", hit.extra.orEmpty())
            WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                // For a picture inside a link, WebView gives the picture's
                // address; the link's comes back as a message.
                val picture = if (hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) hit.extra.orEmpty() else ""
                requestFocusNodeHref(Handler(Looper.getMainLooper()) { m ->
                    a.hold(m.data.getString("url").orEmpty(), m.data.getString("src").orEmpty().ifEmpty { picture })
                    true
                }.obtainMessage())
            }
            else -> return@setOnLongClickListener false
        }
        true
    }

    webViewClient = object : WebViewClient() {
        // Everything a page pulls in is checked against the ad list. The
        // page you asked for never is: a password reset can arrive
        // through a click tracker on the list.
        override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
            if (req.isForMainFrame) return null
            val host = req.url.host ?: return null
            val ads = a.ads ?: return null
            if (!ads.blocks(host)) return null
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }

        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean =
            when (req.url.scheme) {
                "http", "https" -> {
                    // A site set to the other kind of page is asked again
                    // under the other browser name. A form sent there keeps
                    // its data, and the name counts from its next page on.
                    val url = req.url.toString()
                    if (req.isForMainFrame && a.fit(view, url) && req.method == "GET") {
                        view.loadUrl(url)
                        true
                    } else {
                        false
                    }
                }
                // "content" is a file another app gave gaze, and its links.
                "about", "data", "blob", "javascript", "content" -> {
                    if (req.isForMainFrame) a.darken(view, req.url.toString())
                    false
                }
                else -> {
                    a.openElsewhere(req.url)
                    true
                }
            }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.url = url
            // The back key reaches a page with no ask above, under the
            // browser name of the site it came from.
            if (a.fit(view, url) && url.startsWith("http")) view.reload()
        }

        override fun onPageFinished(view: WebView, url: String) {
            view.evaluateJavascript(PAGE_SCRIPT, null)
            a.pageFinished(tab, view, url)
        }
    }

    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, p: Int) {
            tab.progress = p
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            tab.title = title ?: ""
        }

        override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            a.chooseFile(cb, params)
            return true
        }

        override fun onShowCustomView(view: View, cb: CustomViewCallback) = a.showFullscreen(view, cb)
        override fun onHideCustomView() = a.hideFullscreen(fromPage = true)
    }

    setDownloadListener { url, agent, disposition, mime, _ -> a.download(tab, url, agent, disposition, mime) }
}

/** What the page script says reaches the app here, on a WebView thread. */
class Bridge(private val a: MainActivity, private val tab: Tab) {
    @JavascriptInterface
    fun post(json: String) {
        a.runOnUiThread { a.fromPage(tab, json) }
    }
}

/**
 * WebView's own browser name with its two marks taken out: "; wv" and
 * "Version/4.0". Some sites refuse a browser that carries them; the
 * Norwegian tax site says the browser is outdated and stops the login.
 */
internal fun asChrome(agent: String): String =
    agent.replace("; wv)", ")").replace("Version/4.0 ", "")
