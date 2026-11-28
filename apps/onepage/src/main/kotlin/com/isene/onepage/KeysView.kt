package com.isene.onepage

import android.animation.ValueAnimator
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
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
 * none of the widget's own layout is drawn, only a drawer: the widget app's
 * icon in grey, and a tap on it slides the kept buttons out beside it. A tap
 * on a button presses the widget's own button and shuts the drawer.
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

    /** The drawer's handle, and how far its buttons are out: 0 shut, 1 open. */
    private var handle: Drawable? = null
    private var handleScale = 1f
    private var open = false
    private var slid = 0f
    private var slide: ValueAnimator? = null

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
        if (handle == null) handle = appIcon() ?: shown.firstOrNull()?.let { picture(it.first) }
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

    /** The widget app's own icon, grey and dim like the buttons, without the
     *  tile Android puts behind it: the one-colour layer an app gives for
     *  themed icons, or else its front layer in grey. */
    private fun appIcon(): Drawable? {
        val pkg = appWidgetInfo?.provider?.packageName ?: return null
        val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull() ?: return null
        val grey = ColorMatrix().apply { setSaturation(0f) }
        grey.postConcat(ColorMatrix().apply { setScale(DIM, DIM, DIM, 1f) })
        val adaptive = icon as? AdaptiveIconDrawable
            ?: return icon.mutate().apply { colorFilter = ColorMatrixColorFilter(grey) }
        val mono = if (Build.VERSION.SDK_INT >= 33) adaptive.monochrome else null
        val layer = mono?.mutate()?.apply { setTint(GREY) }
            ?: adaptive.foreground?.mutate()?.apply { colorFilter = ColorMatrixColorFilter(grey) }
            ?: return null
        handleScale = LAYER
        return layer
    }

    private fun slideTo(next: Boolean) {
        open = next
        slide?.cancel()
        slide = ValueAnimator.ofFloat(slid, if (next) 1f else 0f).apply {
            duration = SLIDE_MS
            addUpdateListener { slid = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** The handle sits at the end of the box nearer its side of the screen,
     *  and the buttons come out toward the middle. */
    private fun fromRight() = (parent as? View)?.let { left + width / 2 > it.width / 2 } == true

    private fun cell() = width / (shown.size + 1f)

    /** The middle of slot s: 0 is the handle, 1 to n the buttons. */
    private fun slotX(s: Int): Float {
        val x = cell() * s + cell() / 2
        return if (fromRight()) width - x else x
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (keys.isEmpty()) return super.dispatchDraw(canvas)
        val half = min(min(cell(), height.toFloat()) * 0.4f, ICON_DP / 2 * resources.displayMetrics.density)
        val cy = height / 2f
        fun put(d: Drawable?, cx: Float, scale: Float = 1f) {
            val h = half * scale
            d?.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
            d?.draw(canvas)
        }
        put(handle, slotX(0), handleScale)
        if (slid > 0f) shown.forEachIndexed { i, (_, d) ->
            d?.alpha = (slid * 255).toInt()
            put(d, slotX(0) + (slotX(i + 1) - slotX(0)) * slid)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        keys.isNotEmpty() || super.onInterceptTouchEvent(ev)

    /** A touch beside the handle and the open buttons is not ours: it goes
     *  on to the home page, where a long press starts editing. */
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (keys.isEmpty()) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (slotAt(ev.x, ev.y) < 0) return false
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_UP -> if (abs(ev.x - downX) < slop && abs(ev.y - downY) < slop) {
                when (val s = slotAt(ev.x, ev.y)) {
                    0 -> slideTo(!open)
                    in 1..shown.size -> {
                        shown[s - 1].first.performClick()
                        slideTo(false)
                    }
                }
            }
        }
        return true
    }

    /** The slot under a finger: a square round each picture, as wide as the
     *  box is high. The buttons count only while the drawer is open; -1 for
     *  none. */
    private fun slotAt(x: Float, y: Float): Int {
        val r = min(cell(), height.toFloat()) / 2
        if (abs(y - height / 2f) > r) return -1
        return (0..(if (open) shown.size else 0)).firstOrNull { abs(x - slotX(it)) <= r } ?: -1
    }

    private companion object {
        /** Quiet beside the text of the other widgets on a dark page. */
        const val GREY = 0xFF7A7A7A.toInt()
        /** The size of an icon in Android's own bars. */
        const val ICON_DP = 24f
        /** How bright the grey app icon is, against its own colours. */
        const val DIM = 0.55f
        const val SLIDE_MS = 150L
        /** A layer of an app icon is 108 dp round the 72 dp middle that shows. */
        const val LAYER = 1.5f
    }

    private fun walk(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(walk(v.getChildAt(i)))
    }
}
