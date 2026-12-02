package com.isene.onepage

import android.appwidget.AppWidgetHostView
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The home page turned on its side and back, on Android's own view code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h792dp-xxhdpi")
class HomeOnAndroidTest {
    @Test fun the_widgets_stand_in_columns_on_the_side_and_come_back_upright() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val page = HomeSurface(activity)
        val spots = listOf(
            intArrayOf(50, 110, 950, 300),
            intArrayOf(50, 410, 950, 610),
            intArrayOf(40, 1090, 1000, 200),
            intArrayOf(40, 1620, 1000, 150),
        )
        for ((i, s) in spots.withIndex()) {
            val v = AppWidgetHostView(activity)
            page.addView(v, FrameLayout.LayoutParams(s[2], s[3]).apply { leftMargin = s[0]; topMargin = s[1] })
            page.entries.add(HomeSurface.Entry(i + 1, "com.example/.W$i", v))
        }
        val at = { page.entries.map { (it.view.layoutParams as FrameLayout.LayoutParams).let { lp -> lp.leftMargin to lp.topMargin } } }

        // What the page does on a change of size, which a page in no window
        // never gets to: it turns.
        page.turn(false, 2376)
        assertEquals(spots.map { it[0] to it[1] }, at())

        page.turn(true, 1080)
        assertEquals(listOf(50 to 110, 50 to 410, 1040 to 110, 1040 to 640), at())
        // The file keeps the upright spots, and widgets are arranged upright.
        assertEquals(spots.map { it.toList() }, page.entries.map { page.uprightSpot(it).toList() })
        page.enterEdit()
        assertFalse(page.isEditMode())

        page.turn(false, 2376)
        assertEquals(spots.map { it[0] to it[1] }, at())
    }
}
