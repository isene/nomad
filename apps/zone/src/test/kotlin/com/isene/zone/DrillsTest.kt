package com.isene.zone

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrillsTest {
    @Test fun six_drills_in_order_each_with_its_own_colour() {
        assertEquals(listOf("X0", "X1", "X2", "X3", "X4", "X5"), DRILLS.map { it.id })
        assertEquals(6, DRILLS.map { it.light }.toSet().size)
        assertEquals(6, DRILLS.map { it.dark }.toSet().size)
    }

    @Test fun the_first_three_are_timed_and_x5_has_five_steps() {
        assertEquals(listOf("X0", "X1", "X2"), DRILLS.filter { it.pick == Pick.MINUTES }.map { it.id })
        assertEquals(listOf(1, 5, 10, 15, 30), drill("X0")!!.choices)
        assertEquals((1..5).toList(), drill("X5")!!.choices)
        assertTrue(drill("X3")!!.choices.isEmpty())
    }

    // The app's own words are for a 14-year-old: short sentences, no em-dash.
    @Test fun every_sentence_is_short_and_plain() {
        val text = DRILLS.flatMap { it.lines + it.goal + it.steps + it.name }
        for (t in text) {
            assertFalse("em-dash in: $t", '—' in t)
            for (s in t.split(Regex("(?<=[.!?:])\\s+"))) {
                val words = s.split(' ').count { it.isNotBlank() }
                assertTrue("$words words: $s", words < 22)
            }
        }
    }

    @Test fun a_log_line_reads_back_the_same() {
        val e = Entry(LocalDate.of(2026, 12, 3), "X0", 10, Rating.GOOD)
        assertEquals("2026-12-03\tX0\t10\tgood", e.line())
        assertEquals(listOf(e), readLog(e.line() + "\n"))
        val none = Entry(LocalDate.of(2026, 12, 3), "X3", null, Rating.HARD)
        assertEquals(listOf(none), readLog(none.line()))
    }

    @Test fun the_log_is_newest_first_and_skips_bad_lines() {
        val text = listOf(
            "2026-12-01\tX0\t5\tok",
            "not a line",
            "2026-13-40\tX0\t5\tok",
            "2026-12-02\tX9\t5\tok",
            "2026-12-02\tX1\t\tgreat",
            "2026-12-03\tX5\t2\thard",
        ).joinToString("\n")
        val log = readLog(text)
        assertEquals(listOf("X5", "X0"), log.map { it.drill })
        assertEquals(2, log[0].amount)
    }

    @Test fun amounts_read_as_minutes_or_steps() {
        assertEquals("10 min", amountText(drill("X0"), 10))
        assertEquals("step 3", amountText(drill("X5"), 3))
        assertEquals("", amountText(drill("X3"), null))
    }

    @Test fun minutes_done_round_to_the_nearest() {
        assertEquals(0, minutesDone(29_000))
        assertEquals(1, minutesDone(30_000))
        assertEquals(3, minutesDone(150_000))
        assertEquals(10, minutesDone(600_000))
    }
}
