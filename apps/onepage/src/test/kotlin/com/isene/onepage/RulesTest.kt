package com.isene.onepage

import org.junit.Assert.assertEquals
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test fun a_swipe_up_is_long_enough_and_more_up_than_sideways() {
        assertTrue(swipedUp(0f, -100f, 96f))
        // Too short, downwards, sideways.
        assertFalse(swipedUp(0f, -50f, 96f))
        assertFalse(swipedUp(0f, 100f, 96f))
        assertFalse(swipedUp(-150f, -100f, 96f))
        // A thumb's slanted stroke.
        assertTrue(swipedUp(60f, -100f, 96f))
    }

    @Test fun a_folder_shows_its_first_letter_or_emoji() {
        assertEquals("T", face("Travel"))
        assertEquals("T", face("  Travel"))
        assertEquals("✈", face("✈ Travel"))
        // A wrench is two chars in a Kotlin string, and one sign.
        assertEquals("🔧", face("🔧 Tools"))
        assertEquals("?", face(""))
        assertEquals("?", face("   "))
    }

    @Test fun the_panel_is_as_wide_as_fits_along_the_bottom_and_three_at_a_side() {
        // A phone 1080 wide, a rim of 30 each side, 138 from icon to icon.
        assertEquals(7, columns(BOTTOM, 1020, 138))
        assertEquals(3, columns(RIGHT, 1020, 138))
        assertEquals(3, columns(LEFT, 1020, 138))
        // Never narrower than three, whatever the screen.
        assertEquals(3, columns(BOTTOM, 200, 138))
        assertEquals(3, columns(BOTTOM, 1020, 0))
    }

    @Test fun only_the_bottom_of_the_left_half_opens_the_panel() {
        // A page 1080 by 2376, with 300 at its bottom for the bar and the band.
        assertTrue(opensPanel(100f, 2300f, 1080, 2376, 300f))
        assertFalse(opensPanel(900f, 2300f, 1080, 2376, 300f))
        assertFalse(opensPanel(100f, 1000f, 1080, 2376, 300f))
        assertFalse(opensPanel(540f, 2300f, 1080, 2376, 300f))
    }

    @Test fun the_places_come_round_and_an_unknown_one_goes_to_the_bottom() {
        assertEquals(RIGHT, nextPlace(BOTTOM))
        assertEquals(LEFT, nextPlace(RIGHT))
        assertEquals(BOTTOM, nextPlace(LEFT))
        assertEquals(BOTTOM, nextPlace("top"))
    }

    @Test fun a_folder_is_as_wide_as_chosen_where_it_fits() {
        // Icons 138 apart on a screen with room for seven.
        assertEquals(4, folderColumns(4, 1020, 138))
        assertEquals(5, folderColumns(5, 1020, 138))
        assertEquals(6, folderColumns(9, 1020, 138))
        assertEquals(3, folderColumns(1, 1020, 138))
        // A narrow screen holds four: five is cut to four.
        assertEquals(4, folderColumns(5, 600, 138))
        assertEquals(3, folderColumns(5, 600, 0))
    }

    @Test fun a_tap_steps_the_folder_width_and_starts_over() {
        assertEquals(5, nextFolderColumns(4, 1020, 138))
        assertEquals(6, nextFolderColumns(5, 1020, 138))
        assertEquals(3, nextFolderColumns(6, 1020, 138))
        assertEquals(4, nextFolderColumns(3, 1020, 138))
        // Where only four fit, four is followed by three.
        assertEquals(3, nextFolderColumns(4, 600, 138))
    }

    @Test fun a_finger_over_the_grid_is_over_one_slot() {
        // Slots 145 wide and 138 tall, seven a row, three rows.
        assertEquals(0, slotAt(0f, 0f, 145, 138, 7, 3))
        assertEquals(6, slotAt(1014f, 137f, 145, 138, 7, 3))
        assertEquals(7, slotAt(10f, 138f, 145, 138, 7, 3))
        assertEquals(20, slotAt(1014f, 413f, 145, 138, 7, 3))
        // Left of it, above it, right of it, below it.
        assertNull(slotAt(-1f, 10f, 145, 138, 7, 3))
        assertNull(slotAt(10f, -1f, 145, 138, 7, 3))
        assertNull(slotAt(1015f, 10f, 145, 138, 7, 3))
        assertNull(slotAt(10f, 414f, 145, 138, 7, 3))
        assertNull(slotAt(10f, 10f, 0, 138, 7, 3))
    }

    @Test fun a_contacts_picture_is_named_by_the_digits_of_the_number() {
        assertEquals("face_15550100.png", faceFile("+1 555 0100"))
        assertEquals("face_15550100.png", faceFile("(1) 555-0100"))
        assertEquals("face_.png", faceFile("../../x"))
    }

    @Test fun every_sign_in_the_table_can_be_drawn() {
        val lines = File("src/main/assets/signs.txt").readLines()
        val written = lines.count { it.isNotBlank() && !it.startsWith("#") }
        val table = signTable(lines.asSequence())
        // None was dropped as broken.
        assertEquals(written, table.size)
        assertTrue(table.size >= 90)
        // The mark on an icon that calls.
        assertTrue("phone" in table)
        for ((name, steps) in table) {
            assertEquals(name, 'M', steps.first().kind)
            // Drawn in a box of 24 by 24.
            for (step in steps) for (v in step.at) assertTrue(name, v > -1f && v < 25f)
        }
    }

    @Test fun a_broken_outline_is_refused() {
        assertEquals(3, signSteps("M 1 2 C 1 2 3 4 5 6 Z")!!.size)
        // No move first, a number short, no such step, no number.
        assertNull(signSteps("L 1 2"))
        assertNull(signSteps("M 1"))
        assertNull(signSteps("M 1 2 X 3"))
        assertNull(signSteps("M 1 x"))
        assertNull(signSteps(""))
        // A broken line of the table is left out, the rest is read.
        assertEquals(listOf("a"), signTable(sequenceOf("# note", "a\tM 1 2 L 3 4", "b\tL 1 2", "c")).keys.toList())
    }

    @Test fun a_finger_drags_only_after_it_has_moved_past_the_slop() {
        val drag = Drag(24f)
        drag.down(100f, 100f)
        assertFalse(drag.move(110f, 110f))
        assertFalse(drag.on)
        assertTrue(drag.move(130f, 100f))
        assertTrue(drag.on)
        // Only the first such move starts it.
        assertFalse(drag.move(200f, 100f))
        assertTrue(drag.on)
        assertEquals(100f, drag.dx(200f), 0f)
        assertEquals(-40f, drag.dy(60f), 0f)
    }

    @Test fun a_drop_ends_the_drag_so_the_cancel_after_it_finds_none() {
        // The drop draws the panel again, and Android cancels the touch of
        // the icon that drawing removed. In 0.6.0 that cancel still saw a
        // drag and drew the panel a second time, inside the first.
        val drag = Drag(24f)
        drag.down(0f, 0f)
        drag.move(50f, 0f)
        assertTrue(drag.end())
        assertFalse(drag.end())
        assertFalse(drag.on)
        // A tap was never a drag, and a new touch starts as a tap.
        drag.down(0f, 0f)
        assertFalse(drag.end())
    }

    /** The page as in his portrait: a clock row, the agenda, then tasks and
     *  messages below what a page on its side shows. */
    @Test fun widgets_below_a_page_on_its_side_move_to_a_column_at_the_right() {
        val spots = listOf(
            intArrayOf(50, 110, 950, 300), // clock
            intArrayOf(50, 410, 950, 610), // agenda, ends at 1020
            intArrayOf(40, 1090, 1000, 200), // tasks
            intArrayOf(40, 1620, 1000, 150), // messages
        )
        val side = sideways(spots, 1080)
        assertEquals(listOf(50 to 110, 50 to 410, 1040 to 110, 1040 to 640), side.map { it[0] to it[1] })
        // Upright, all fit and none moves.
        assertEquals(spots.map { it[0] to it[1] }, sideways(spots, 2376).map { it[0] to it[1] })
    }

    @Test fun a_second_column_that_ends_below_makes_a_third() {
        val spots = listOf(
            intArrayOf(0, 0, 100, 500),
            intArrayOf(0, 500, 100, 500),
            intArrayOf(0, 1000, 100, 500),
        )
        assertEquals(listOf(0 to 0, 100 to 0, 200 to 0), sideways(spots, 600).map { it[0] to it[1] })
        // Taller than the page: each still heads a column, and the loop ends.
        assertEquals(listOf(0 to 0, 100 to 0, 200 to 0), sideways(spots, 300).map { it[0] to it[1] })
        assertEquals(emptyList<Pair<Int, Int>>(), sideways(emptyList(), 300).map { it[0] to it[1] })
    }

    @Test fun a_column_starts_under_the_status_bar_and_never_past_the_right_edge() {
        // A clock whose box starts above the screen, as on his phone.
        val spots = listOf(
            intArrayOf(0, -140, 1080, 500),
            intArrayOf(50, 400, 950, 600),
            intArrayOf(40, 1060, 1000, 560),
            intArrayOf(40, 1620, 1000, 300),
        )
        val at = sideways(spots, 1080, bar = 110, w = 2376).map { it[0] to it[1] }
        assertEquals(listOf(0 to -140, 50 to 400, 1080 to 110, 1080 to 670), at)
        // No room for a third column: the last widget stays in the second.
        val tall = spots.toMutableList().also { it[2] = intArrayOf(40, 1060, 1000, 1200) }
        val cut = sideways(tall, 1080, bar = 110, w = 2376).map { it[0] to it[1] }
        assertEquals(listOf(1080 to 110, 1080 to 670), cut.drop(2))
    }
}
