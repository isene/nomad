package com.isene.onepage

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import kotlin.math.abs
import kotlin.math.min

/**
 * A hosted widget that may show only some of its buttons. With [keys] set,
 * none of the widget's own layout is drawn: the picture of each kept button
 * sits in a row on a clear background, and a tap on it presses the button.
 * The widget's views stay laid out at the size they had when the buttons
 * were picked, so a smaller box never makes the widget switch to a layout
 * without them. With no keys it is a plain widget.
 */
class KeysView(context: Context) : AppWidgetHostView(context) {

    /** The kept buttons, by the content description Android reads out for each. */
    var keys: List<String> = emptyList()
        private set
    private var fullW = 0
    private var fullH = 0

    /** Each kept button that the widget has now, with its picture. */
    private var shown: List<Pair<View, Drawable?>> = emptyList()

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    /** Every button a tap can reach, named by its content description. */
    fun buttons(): List<String> = walk(this)
        .filter { it !== this && !it.contentDescription.isNullOrEmpty() && pressable(it) != null }
        .map { it.contentDescription.toString() }
        .distinct()
        .toList()

    /** Keep these buttons, or the whole widget again when the list is empty. */
    fun pick(next: List<String>) {
        if (keys.isEmpty() && next.isNotEmpty()) {
            fullW = width
            fullH = height
        }
        keys = next
        requestLayout()
        invalidate()
    }

    /** The size the provider should lay out for. */
    fun layoutW(boxW: Int) = if (keys.isEmpty()) boxW else maxOf(boxW, fullW)
    fun layoutH(boxH: Int) = if (keys.isEmpty()) boxH else maxOf(boxH, fullH)

    /** "w h" on the first line, then one button a line; null for none. */
    fun saved(): String? = if (keys.isEmpty()) null else (listOf("$fullW $fullH") + keys).joinToString("\n")

    fun load(saved: String?) {
        val lines = saved?.lines() ?: return
        val size = lines.first().split(' ').mapNotNull { it.toIntOrNull() }
        if (size.size != 2 || lines.size < 2) return
        fullW = size[0]
        fullH = size[1]
        keys = lines.drop(1)
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        super.updateAppWidget(remoteViews)
        if (keys.isNotEmpty()) find()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (keys.isEmpty()) return
        val w = MeasureSpec.makeMeasureSpec(maxOf(measuredWidth, fullW), MeasureSpec.EXACTLY)
        val h = MeasureSpec.makeMeasureSpec(maxOf(measuredHeight, fullH), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (keys.isEmpty()) return super.onLayout(changed, left, top, right, bottom)
        super.onLayout(changed, left, top, maxOf(right, left + fullW), maxOf(bottom, top + fullH))
        find()
    }

    private fun find() {
        shown = keys.mapNotNull { k ->
            val v = walk(this).firstOrNull { it !== this && it.contentDescription?.toString() == k }
            v?.let { pressable(it) }?.let { it to picture(it) }
        }
        invalidate()
    }

    /** The view itself or the nearest one above it that takes a tap. */
    private fun pressable(v: View): View? {
        var p: View? = v
        while (p != null && p !== this) {
            if (p.isClickable) return p
            p = p.parent as? View
        }
        return null
    }

    /** A grey copy of the button's first picture, so drawing it here leaves
     *  the original be. */
    private fun picture(button: View): Drawable? {
        val image = walk(button).filterIsInstance<ImageView>().firstOrNull { it.drawable != null } ?: return null
        val d = image.drawable.constantState?.newDrawable()?.mutate() ?: image.drawable
        d.colorFilter = null
        d.setTint(GREY)
        return d
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (keys.isEmpty()) return super.dispatchDraw(canvas)
        if (shown.isEmpty()) return
        val cell = width / shown.size.toFloat()
        val half = min(min(cell, height.toFloat()) * 0.4f, ICON_DP / 2 * resources.displayMetrics.density)
        val cy = height / 2f
        shown.forEachIndexed { i, (_, d) ->
            val cx = cell * i + cell / 2
            d?.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            d?.draw(canvas)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        keys.isNotEmpty() || super.onInterceptTouchEvent(ev)

    /** A touch between the buttons is not ours: it goes on to the home
     *  page, where a long press starts editing. */
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (keys.isEmpty()) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (keyAt(ev.x, ev.y) < 0) return false
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_UP -> if (abs(ev.x - downX) < slop && abs(ev.y - downY) < slop) {
                shown.getOrNull(keyAt(ev.x, ev.y))?.first?.performClick()
            }
        }
        return true
    }

    /** The button under a finger: a square round each picture, as wide as
     *  the box is high. -1 between them. */
    private fun keyAt(x: Float, y: Float): Int {
        if (shown.isEmpty()) return -1
        val cell = width / shown.size.toFloat()
        val i = (x / cell).toInt().coerceIn(0, shown.size - 1)
        val r = min(cell, height.toFloat()) / 2
        return if (abs(x - (cell * i + cell / 2)) <= r && abs(y - height / 2f) <= r) i else -1
    }

    private companion object {
        /** Quiet beside the text of the other widgets on a dark page. */
        const val GREY = 0xFF7A7A7A.toInt()
        /** The size of an icon in Android's own bars. */
        const val ICON_DP = 24f
    }

    private fun walk(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(walk(v.getChildAt(i)))
    }
}
