package com.isene.onepage

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The single home page. A plain FrameLayout whose children are
 * AppWidgetHostViews placed absolutely via leftMargin/topMargin — no grid,
 * no snap, overlap allowed.
 *
 * VIEW mode (default): widgets receive their own touches; the surface only
 * sees empty-space events, where a long-press enters EDIT and a swipe up
 * from the bottom of the left half opens the app panel. Zero drawing, zero
 * layout work when idle — widgets invalidate themselves on RemoteViews pushes
 * and Android composites the wallpaper without involving us.
 *
 * EDIT mode: the surface intercepts all widget-area touches. Drag moves,
 * two-finger pinch resizes (per-axis), the ✕ badge on each widget removes
 * it (long-press still offers the same), a
 * bottom chrome bar offers Add widget / Setup / Done. Done persists and leaves.
 */
class HomeSurface(context: Context) : FrameLayout(context) {

    class Entry(val appWidgetId: Int, val provider: String, val view: AppWidgetHostView)

    var widgetHost: AppWidgetHost? = null
    var widgetManager: AppWidgetManager? = null
    var onAddWidget: (() -> Unit)? = null
    var onSetupAgain: (() -> Unit)? = null
    var onPersist: (() -> Unit)? = null
    /** Fired after the floating-home-button pref flips, so the host can
     *  poke KeepAliveService to add/remove the overlay live. */
    var onToggleHomeButton: (() -> Unit)? = null

    /** Fired when a finger moves up from the bottom of the left half. */
    var onSwipeUp: (() -> Unit)? = null

    val entries = mutableListOf<Entry>()
    private var editMode = false

    private val density = resources.displayMetrics.density
    private val minSizePx = (48 * density).roundToInt()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // ---- VIEW-mode swipe: up from the bottom of the left half opens the
    // app panel, as the strip of EdgeService does in other apps ----

    private val swipeMin = 56 * density
    private val swipeBand = 64 * density
    private var swipeX = 0f
    private var swipeY = 0f
    private var swiped = false

    // ---- edit chrome (built once, attached only in EDIT mode) ----

    /** Toggles the floating tap-to-home pill on/off (persisted). Declared
     *  before [chrome] so it exists when the bar wires it in. */
    private val homeBtnToggle: Button = chromeButton("") {
        Prefs.setHomeButton(context, !Prefs.homeButton(context))
        updateHomeBtnLabel()
        onToggleHomeButton?.invoke()
    }

    private fun updateHomeBtnLabel() {
        homeBtnToggle.text = if (Prefs.homeButton(context)) "Home btn: on" else "Home btn: off"
    }

    private val chrome: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(0xCC202428.toInt())
        val ph = (12 * density).roundToInt()
        val pv = (4 * density).roundToInt()
        setPadding(ph, pv, ph, pv)
        addView(chromeButton("+ Widget") { onAddWidget?.invoke() })
        addView(homeBtnToggle)
        addView(chromeButton("Setup") { onSetupAgain?.invoke() })
        addView(chromeButton("Done") { exitEdit() })
    }

    private fun chromeButton(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = (6 * density).roundToInt()
                marginEnd = (6 * density).roundToInt()
            }
        }

    /** Bottom system-bar inset (3-button nav bar / gesture pill). The window
     *  is edge-to-edge, so the chrome must sit ABOVE this or its buttons land
     *  behind the nav bar and become untappable. Updated by the insets
     *  listener (event-driven, fires only on inset changes). */
    private var bottomInset = 0
    /** The status bar's height: a column of widgets on the side starts below it. */
    private var topInset = 0

    init {
        updateHomeBtnLabel()
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
            bottomInset = bars.bottom
            topInset = bars.top
            if (chrome.parent === this) positionChrome()
            insets
        }
    }

    private fun positionChrome() {
        // Always force WRAP_CONTENT: addView without params gives the chrome
        // FrameLayout's default MATCH_PARENT×MATCH_PARENT, which stretched the
        // bar over the whole screen (translucent gray) with the buttons
        // shoved off-screen by the bottom margin.
        chrome.layoutParams = LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = bottomInset + (24 * density).roundToInt()
        }
    }

    private val borderPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        color = 0xAAFFFFFF.toInt()
    }

    // ---- delete badge ----
    // Removing used to be long-press-only, which is to say invisible: an
    // edit mode that shows a border and a chrome bar and nothing about
    // getting rid of a widget reads as "you cannot". So each widget wears
    // an ✕ while editing.

    private val badgeFill = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = 0xEEB03030.toInt()
    }
    private val badgeGlyph = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = 0xFFFFFFFF.toInt()
    }

    private val badgeRadius = 13 * density
    /** Generous next to the drawn circle: a fingertip is wider than an icon. */
    private val badgeTouchRadius = 24 * density

    private fun badgeCx(v: android.view.View) = v.right - badgeRadius
    private fun badgeCy(v: android.view.View) = v.top + badgeRadius

    /** The widget whose ✕ was touched, while the touch could still be one. */
    private var pendingBadge: Entry? = null

    private fun badgeAt(x: Float, y: Float): Entry? {
        // Back-to-front, so the topmost widget's badge wins where they overlap.
        for (i in childCount - 1 downTo 0) {
            val v = getChildAt(i)
            if (v === chrome) continue
            val e = entries.firstOrNull { it.view === v } ?: continue
            val dx = x - badgeCx(v)
            val dy = y - badgeCy(v)
            if (dx * dx + dy * dy <= badgeTouchRadius * badgeTouchRadius) return e
        }
        return null
    }

    // ---- VIEW-mode gesture: long-press on empty space enters EDIT ----

    private val viewModeDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                if (!editMode) enterEdit()
            }
            override fun onDown(e: MotionEvent): Boolean = true
        },
    )

    // ---- EDIT-mode touch state ----

    private var active: Entry? = null
    private var downOnChrome = false
    private var moved = false
    private var resizing = false
    private var downX = 0f
    private var downY = 0f
    private var startLeft = 0
    private var startTop = 0
    private var startW = 0
    private var startH = 0
    private var startSpanX = 0f
    private var startSpanY = 0f

    private val longPress = Runnable {
        if (moved || resizing) return@Runnable
        val e = active
        if (e != null) {
            active = null
            showWidgetMenu(e)
        } else {
            // Long-press on EMPTY space while editing: toggle edit mode off.
            // Escape hatch so the user can never be trapped in edit mode even
            // if the chrome bar is unreachable for any reason.
            exitEdit()
        }
    }

    // ---- mode transitions ----

    fun isEditMode(): Boolean = editMode

    fun enterEdit() {
        if (editMode) return
        if (upright != null) {
            android.widget.Toast.makeText(context, "Turn the phone upright to arrange widgets", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        editMode = true
        // Dim the wallpaper: background draws behind the widget children.
        setBackgroundColor(0x66000000)
        addView(chrome)
        positionChrome()
        invalidate()
    }

    fun exitEdit() {
        if (!editMode) return
        editMode = false
        background = null
        removeView(chrome)
        removeCallbacks(longPress)
        active = null
        invalidate()
        onPersist?.invoke()
    }

    // ---- touch routing ----

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!editMode) return false
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downOnChrome = hitsChrome(ev.x, ev.y)
        }
        // Chrome buttons keep their own touches; everything else is ours.
        return !downOnChrome
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!editMode) {
            // Only empty-space events reach here (widgets consume their own).
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeX = ev.x
                    swipeY = ev.y
                    // Anywhere else, the swipe is spent before it starts.
                    swiped = !opensPanel(ev.x, ev.y, width, height, bottomInset + swipeBand)
                }
                // Once per touch: the finger is still down when the panel is up.
                MotionEvent.ACTION_MOVE -> if (!swiped && swipedUp(ev.x - swipeX, ev.y - swipeY, swipeMin)) {
                    swiped = true
                    onSwipeUp?.invoke()
                }
            }
            viewModeDetector.onTouchEvent(ev)
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                moved = false
                resizing = false
                downX = ev.x
                downY = ev.y
                pendingBadge = badgeAt(ev.x, ev.y)
                if (pendingBadge != null) {
                    // The ✕ takes the whole gesture: no drag, no long-press
                    // menu. Removal happens on UP, so sliding off it is
                    // still a way out.
                    active = null
                    return true
                }
                active = topEntryAt(ev.x, ev.y)
                active?.let { e ->
                    val lp = e.view.layoutParams as LayoutParams
                    startLeft = lp.leftMargin
                    startTop = lp.topMargin
                    startW = lp.width
                    startH = lp.height
                }
                // Posted for widget AND empty space: widget → popup menu,
                // empty space → exit edit mode (see longPress).
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount == 2) {
                    // Pinch targets whichever widget EITHER finger is on —
                    // with a natural thumb+index pinch the first touch often
                    // lands just outside the widget.
                    if (active == null) {
                        active = topEntryAt(ev.getX(0), ev.getY(0))
                            ?: topEntryAt(ev.getX(1), ev.getY(1))
                    }
                    if (active != null) {
                        removeCallbacks(longPress)
                        resizing = true
                        moved = false
                        startSpanX = abs(ev.getX(0) - ev.getX(1))
                        startSpanY = abs(ev.getY(0) - ev.getY(1))
                        val lp = active!!.view.layoutParams as LayoutParams
                        startW = lp.width
                        startH = lp.height
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (pendingBadge != null) {
                    if (abs(ev.x - downX) > touchSlop || abs(ev.y - downY) > touchSlop) {
                        pendingBadge = null
                    }
                    return true
                }
                val e = active
                if (e == null) {
                    // Empty-space gesture: drifting past slop cancels the
                    // exit-edit long-press (it's a scroll-ish touch, not a hold).
                    if (!moved && (abs(ev.x - downX) > touchSlop || abs(ev.y - downY) > touchSlop)) {
                        moved = true
                        removeCallbacks(longPress)
                    }
                    return true
                }
                if (resizing && ev.pointerCount >= 2) {
                    // Additive per-axis resize: spreading the fingers N px
                    // apart horizontally makes the widget N px wider, same
                    // vertically — fully independent axes, no aspect lock,
                    // and no degenerate case when the fingers start close
                    // together (the ratio approach collapsed to uniform
                    // scaling whenever the initial span was small).
                    val dx = abs(ev.getX(0) - ev.getX(1)) - startSpanX
                    val dy = abs(ev.getY(0) - ev.getY(1)) - startSpanY
                    applySize(e, (startW + dx).roundToInt(), (startH + dy).roundToInt())
                } else if (!resizing) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        moved = true
                        removeCallbacks(longPress)
                    }
                    if (moved) {
                        val lp = e.view.layoutParams as LayoutParams
                        lp.leftMargin = startLeft + dx.roundToInt()
                        lp.topMargin = startTop + dy.roundToInt()
                        e.view.layoutParams = lp
                        invalidate()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (resizing && ev.pointerCount <= 2) {
                    // Pinch over: commit the size hint, end this gesture's work
                    // (continuing with one finger must not jump-drag).
                    active?.let { commitSizeHint(it) }
                    removeCallbacks(longPress)
                    active = null
                    resizing = false
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                pendingBadge?.let { e ->
                    pendingBadge = null
                    if (ev.actionMasked == MotionEvent.ACTION_UP) confirmRemove(e)
                }
                active = null
                resizing = false
            }
        }
        return true
    }

    private fun hitsChrome(x: Float, y: Float): Boolean {
        if (chrome.parent !== this) return false
        return x >= chrome.left && x <= chrome.right && y >= chrome.top && y <= chrome.bottom
    }

    private fun topEntryAt(x: Float, y: Float): Entry? {
        // Topmost = last in child z-order; walk children back-to-front.
        for (i in childCount - 1 downTo 0) {
            val v = getChildAt(i)
            if (v === chrome) continue
            if (x >= v.left && x <= v.right && y >= v.top && y <= v.bottom) {
                return entries.firstOrNull { it.view === v }
            }
        }
        return null
    }

    // ---- the page on its side ----

    /** Each widget's spot as placed upright, kept while the page is on its
     *  side and the widgets stand in columns (`sideways`). Null upright. */
    private var upright: Map<Entry, IntArray>? = null

    /** The spot of `e` as placed upright, which is what the layout file keeps. */
    fun uprightSpot(e: Entry): IntArray {
        upright?.get(e)?.let { return it }
        val lp = e.view.layoutParams as LayoutParams
        return intArrayOf(lp.leftMargin, lp.topMargin, lp.width, lp.height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // A move from inside a layout pass waits for the next one.
        post { turn(width > height, height - bottomInset, topInset, width) }
    }

    /** The page is on its `side` or upright, `w` wide and `h` tall, with the
     *  status bar down to `bar`. Work only when the side changed: nothing
     *  runs while it stays as it is. */
    internal fun turn(side: Boolean, h: Int, bar: Int = 0, w: Int = Int.MAX_VALUE) {
        if (side == (upright != null)) return
        exitEdit()
        if (side) {
            val spots = entries.map { uprightSpot(it) }
            upright = entries.zip(spots).toMap()
            sideways(spots, h, bar, w).forEachIndexed { i, s -> place(entries[i], s[0], s[1]) }
        } else {
            upright?.forEach { (e, s) -> place(e, s[0], s[1]) }
            upright = null
        }
    }

    private fun place(e: Entry, x: Int, y: Int) {
        val lp = e.view.layoutParams as LayoutParams
        lp.leftMargin = x
        lp.topMargin = y
        e.view.layoutParams = lp
    }

    // ---- widget add / restore / remove / resize ----

    /** Add a freshly picked+configured widget, centered, at its default size. */
    fun addWidget(appWidgetId: Int, info: AppWidgetProviderInfo) {
        val h = widgetHost ?: return
        val view = h.createView(context, appWidgetId, info)
        // minWidth/minHeight are dp; convert with our metrics. No grid, so
        // ignore targetCellWidth/Height entirely. Clamp into the surface.
        val w = (info.minWidth * density).roundToInt()
            .coerceIn(minSizePx, if (width > 0) width else Int.MAX_VALUE)
        val hh = (info.minHeight * density).roundToInt()
            .coerceIn(minSizePx, if (height > 0) height else Int.MAX_VALUE)
        val lp = LayoutParams(w, hh).apply {
            leftMargin = ((if (width > 0) width else w) - w) / 2
            topMargin = ((if (height > 0) height else hh) - hh) / 2
        }
        addView(view, lp)
        val entry = Entry(appWidgetId, info.provider.flattenToString(), view)
        entries.add(entry)
        commitSizeHint(entry)
        if (chrome.parent === this) chrome.bringToFront()
        onPersist?.invoke()
    }

    /** Re-create a widget from the persisted layout. False if its provider is
     *  gone (caller drops the entry from the layout). */
    fun restoreWidget(appWidgetId: Int, provider: String, x: Int, y: Int, w: Int, h: Int): Boolean {
        val host = widgetHost ?: return false
        val info = widgetManager?.getAppWidgetInfo(appWidgetId) ?: return false
        val view = host.createView(context, appWidgetId, info)
        (view as? KeysView)?.load(Prefs.keys(context, appWidgetId))
        val lp = LayoutParams(w.coerceAtLeast(minSizePx), h.coerceAtLeast(minSizePx)).apply {
            leftMargin = x
            topMargin = y
        }
        addView(view, lp)
        val entry = Entry(appWidgetId, provider, view)
        entries.add(entry)
        commitSizeHint(entry)
        return true
    }

    private fun removeWidget(e: Entry) {
        removeView(e.view)
        entries.remove(e)
        widgetHost?.deleteAppWidgetId(e.appWidgetId)
        Prefs.setKeys(context, e.appWidgetId, null)
        invalidate()
        onPersist?.invoke()
    }

    private fun applySize(e: Entry, w: Int, h: Int) {
        val lp = e.view.layoutParams as LayoutParams
        lp.width = w.coerceIn(minSizePx, width.coerceAtLeast(minSizePx))
        lp.height = h.coerceIn(minSizePx, height.coerceAtLeast(minSizePx))
        e.view.layoutParams = lp
        invalidate()
    }

    /** Tell the provider its new size so it can pick the right RemoteViews
     *  layout. Event-driven: only on add/restore/resize-commit. */
    private fun commitSizeHint(e: Entry) {
        val lp = e.view.layoutParams as LayoutParams
        val keys = e.view as? KeysView
        val wDp = ((keys?.layoutW(lp.width) ?: lp.width) / density).roundToInt()
        val hDp = ((keys?.layoutH(lp.height) ?: lp.height) / density).roundToInt()
        @Suppress("DEPRECATION")
        e.view.updateAppWidgetSize(null, wDp, hDp, wDp, hDp)
    }

    // ---- long-press popup: Buttons, Remove ----
    // Resize is pinch-only (two-finger, per-axis): a dialog control adds
    // nothing pinch doesn't already do.

    /** Popups over a Theme.Wallpaper activity need a real theme. */
    private fun dialogContext(): Context =
        android.view.ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    /** Deleting a widget also drops whatever it was configured with, and
     *  setting that up again is the tedious part. One tap to confirm. */
    private fun confirmRemove(e: Entry) {
        android.app.AlertDialog.Builder(dialogContext())
            .setTitle("Remove widget?")
            .setMessage(e.provider.substringAfterLast('/').substringAfterLast('.'))
            .setPositiveButton("Remove") { _, _ -> removeWidget(e) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWidgetMenu(e: Entry) {
        val menu = PopupMenu(dialogContext(), e.view)
        val keys = e.view as? KeysView
        if (keys != null && keys.buttons().isNotEmpty()) menu.menu.add("Buttons…")
        menu.menu.add("Remove")
        menu.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "Remove" -> removeWidget(e)
                "Buttons…" -> if (keys != null) pickKeys(e, keys)
            }
            true
        }
        menu.show()
    }

    /** Tick the buttons the widget shows alone; none gives the whole widget back. */
    private fun pickKeys(e: Entry, v: KeysView) {
        val all = v.buttons()
        val on = BooleanArray(all.size) { all[it] in v.keys }
        android.app.AlertDialog.Builder(dialogContext())
            .setTitle("Show only these buttons")
            .setMultiChoiceItems(all.toTypedArray(), on) { _, i, checked -> on[i] = checked }
            .setPositiveButton("OK") { _, _ ->
                v.pick(all.filterIndexed { i, _ -> on[i] })
                Prefs.setKeys(context, e.appWidgetId, v.saved())
                commitSizeHint(e)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- edit-mode borders ----

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!editMode) return
        for (e in entries) {
            val v = e.view
            canvas.drawRect(
                v.left.toFloat(), v.top.toFloat(),
                v.right.toFloat(), v.bottom.toFloat(),
                borderPaint,
            )
            val cx = badgeCx(v)
            val cy = badgeCy(v)
            canvas.drawCircle(cx, cy, badgeRadius, badgeFill)
            val arm = badgeRadius * 0.42f
            canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, badgeGlyph)
            canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, badgeGlyph)
        }
    }
}
