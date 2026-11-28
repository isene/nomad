package com.isene.onepage

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A widget that shows only some of its buttons, on Android's own view code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h792dp-xxhdpi")
class KeysViewTest {
    private val app get() = RuntimeEnvironment.getApplication()

    /** A widget's layout as a host gets it: a row of three buttons, each a
     *  clickable frame round a described picture, and a picture nobody taps. */
    private fun widget(pressed: MutableList<String>): KeysView {
        val v = KeysView(app)
        val row = LinearLayout(app).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        for (name in listOf("lock", "unlock", "climate")) {
            val button = FrameLayout(app).apply { setOnClickListener { pressed.add(name) } }
            button.addView(ImageView(app).apply { contentDescription = name; setImageDrawable(ColorDrawable(Color.WHITE)) })
            row.addView(button, LinearLayout.LayoutParams(0, -1, 1f))
        }
        row.addView(ImageView(app).apply { contentDescription = "car" })
        v.addView(row)
        return v
    }

    private fun place(v: KeysView, w: Int, h: Int) {
        v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
    }

    /** True when the widget took the touch. */
    private fun tap(v: KeysView, x: Float, y: Float): Boolean {
        val t = SystemClock.uptimeMillis()
        return listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).map { action ->
            val ev = MotionEvent.obtain(t, t, action, x, y, 0)
            v.dispatchTouchEvent(ev).also { ev.recycle() }
        }.first()
    }

    @Test
    fun the_picked_buttons_slide_out_of_a_drawer_and_each_tap_presses_its_own() {
        val pressed = mutableListOf<String>()
        val v = widget(pressed)
        place(v, 600, 300)
        assertEquals(listOf("lock", "unlock", "climate"), v.buttons())
        v.pick(listOf("lock", "climate"))
        // A lower box: the widget's views keep the size they were picked at.
        place(v, 600, 100)
        assertEquals(300, v.getChildAt(0).height)
        // Three slots of 200: the handle, lock, climate. Shut, only the handle
        // takes a touch, and the rest goes on to the home page.
        assertEquals(false, tap(v, 500f, 50f))
        assertEquals(true, tap(v, 100f, 50f))
        tap(v, 300f, 50f)
        // Pressing a button shuts the drawer.
        assertEquals(false, tap(v, 500f, 50f))
        tap(v, 100f, 50f)
        tap(v, 500f, 50f)
        assertEquals(listOf("lock", "climate"), pressed)
        tap(v, 100f, 50f)
        assertEquals(false, tap(v, 200f, 50f))
    }

    @Test
    fun the_picked_buttons_come_back_after_a_restart() {
        val v = widget(mutableListOf())
        place(v, 600, 300)
        v.pick(listOf("unlock"))
        val again = widget(mutableListOf())
        again.load(v.saved())
        assertEquals(listOf("unlock"), again.keys)
        assertEquals(600, again.layoutW(200))
        again.pick(emptyList())
        assertEquals(null, again.saved())
    }
}
