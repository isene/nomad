package com.isene.onepage

import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.hypot

/** True when a finger has moved up by `min`, and more up than sideways.
 *  `dx` and `dy` are counted from where it came down; up is negative. */
fun swipedUp(dx: Float, dy: Float, min: Float): Boolean = -dy >= min && -dy > abs(dx)

/** True when a finger comes down where a swipe up may open the panel:
 *  in the left half of a `w` by `h` page, and within `band` of its bottom. */
fun opensPanel(x: Float, y: Float, w: Int, h: Int, band: Float): Boolean = x < w / 2f && y >= h - band

/** What a folder shows in the panel: the first letter of its name, or the
 *  emoji it starts with. */
fun face(name: String): String {
    val text = name.trim()
    val chars = BreakIterator.getCharacterInstance()
    chars.setText(text)
    val end = chars.next()
    return if (end == BreakIterator.DONE || end == 0) "?" else text.substring(0, end)
}

// ---- where the panel is ----

const val BOTTOM = "bottom"
const val RIGHT = "right"
const val LEFT = "left"

/** The place after this one, as the user steps through them. */
fun nextPlace(place: String): String = when (place) {
    BOTTOM -> RIGHT
    RIGHT -> LEFT
    else -> BOTTOM
}

/** How many icons wide the panel is: as many as fit in `room` along the
 *  bottom, three at a side. `pitch` is from one icon to the next. */
fun columns(place: String, room: Int, pitch: Int): Int =
    if (place == BOTTOM && pitch > 0) maxOf(3, room / pitch) else 3

/** How many icons wide a folder is: what the user chose, but never
 *  under three and never more than fit in `room`. */
fun folderColumns(chosen: Int, room: Int, pitch: Int): Int {
    val fit = if (pitch > 0) maxOf(3, room / pitch) else 3
    return chosen.coerceIn(3, minOf(6, fit))
}

/** The folder width after this one, as the user steps through them:
 *  three to six, as far as they fit, then three again. */
fun nextFolderColumns(now: Int, room: Int, pitch: Int): Int {
    val most = folderColumns(6, room, pitch)
    return if (now >= most) 3 else now + 1
}

/** The slot under a point of the panel's grid, counted from the grid's top
 *  left corner. Null outside the grid. */
fun slotAt(x: Float, y: Float, cellW: Int, cellH: Int, cols: Int, rows: Int): Int? {
    if (x < 0 || y < 0 || cellW <= 0 || cellH <= 0) return null
    val col = (x / cellW).toInt()
    val row = (y / cellH).toInt()
    return if (col < cols && row < rows) row * cols + col else null
}

/**
 * A finger on an icon while the panel is edited: a tap until it has moved
 * more than `slop`, a drag from then on.
 *
 * `end` is asked both when the finger lifts and when Android takes the
 * touch away, and it ends the drag. The drop draws the panel again, that
 * removes the icon, and Android then cancels the icon's touch. That cancel
 * must find no drag, or it would draw the panel inside its own drawing.
 */
class Drag(private val slop: Float) {
    private var x0 = 0f
    private var y0 = 0f

    /** True from the first move past `slop` until the touch ends. */
    var on = false
        private set

    fun down(x: Float, y: Float) {
        x0 = x
        y0 = y
        on = false
    }

    /** The finger moved. True when this move starts the drag. */
    fun move(x: Float, y: Float): Boolean {
        if (on || hypot(x - x0, y - y0) <= slop) return false
        on = true
        return true
    }

    /** How far the finger is from where it came down. */
    fun dx(x: Float): Float = x - x0
    fun dy(y: Float): Float = y - y0

    /** The touch is over. True when it was a drag, once. */
    fun end(): Boolean = on.also { on = false }
}

/** The file a contact's picture is kept in, named by the digits of the number. */
fun faceFile(number: String): String = "face_" + number.filter { it.isDigit() } + ".png"

// ---- the signs of folders ----

/** One step of a sign's outline: M (move to), L (line to), C (curve to)
 *  or Z (close), and the numbers it takes. */
class Step(val kind: Char, val at: FloatArray)

/** Read one outline as tools/onepage-signs writes it: steps and numbers
 *  with a space between. Null when it is broken. */
fun signSteps(text: String): List<Step>? {
    val words = text.split(' ').filter { it.isNotEmpty() }
    val steps = ArrayList<Step>()
    var i = 0
    while (i < words.size) {
        val kind = words[i].singleOrNull() ?: return null
        val takes = when (kind) {
            'M', 'L' -> 2
            'C' -> 6
            'Z' -> 0
            else -> return null
        }
        if (i + takes >= words.size && takes > 0) return null
        val at = FloatArray(takes)
        for (k in 0 until takes) at[k] = words[i + 1 + k].toFloatOrNull() ?: return null
        steps.add(Step(kind, at))
        i += takes + 1
    }
    return if (steps.firstOrNull()?.kind == 'M') steps else null
}

/** Read the table of signs: a name, a tab and an outline on each line.
 *  A line that starts with # is a note. The order of the file is kept. */
fun signTable(lines: Sequence<String>): Map<String, List<Step>> {
    val table = LinkedHashMap<String, List<Step>>()
    for (line in lines) {
        if (line.isBlank() || line.startsWith("#")) continue
        val tab = line.indexOf('\t')
        if (tab <= 0) continue
        table[line.substring(0, tab)] = signSteps(line.substring(tab + 1)) ?: continue
    }
    return table
}

// ---- the home page on its side ----

/** Where the widgets go when the page turns on its side: `w` wide, `h`
 *  tall, with the status bar down to `bar`. Each spot is (x, y, w, h) as
 *  placed upright. The widgets that end below the page move as one group,
 *  keeping their spacing, to a column right of the others, starting as high
 *  as the highest widget but never under the status bar. That repeats while
 *  some still end below and the next column fits the width. A widget taller
 *  than the page heads its column. Returns the new (x, y) of each, in order. */
fun sideways(spots: List<IntArray>, h: Int, bar: Int = 0, w: Int = Int.MAX_VALUE): List<IntArray> {
    val out = spots.map { intArrayOf(it[0], it[1]) }
    if (spots.isEmpty()) return out
    // A widget whose box starts above the screen would take the column up
    // with it, and the first widget there was lost under the status bar.
    val top = maxOf(spots.minOf { it[1] }, bar)
    val gap = spots.minOf { it[0] }.coerceAtLeast(0)
    val bottom = { i: Int -> out[i][1] + spots[i][3] }
    var rest = spots.indices.toList()
    while (true) {
        var below = rest.filter { bottom(it) > h }
        if (below.isEmpty()) break
        if (below.size == rest.size) {
            // None fits: the highest stays, and the rest move on.
            below = below - below.minBy { out[it][1] }
            if (below.isEmpty()) break
        }
        val right = (rest - below.toSet()).maxOf { out[it][0] + spots[it][2] }
        val dx = right + gap - below.minOf { out[it][0] }
        val dy = top - below.minOf { out[it][1] }
        // A column off the right edge loses its widgets: they stay in the
        // last column that fits, cut at the bottom.
        if (below.any { out[it][0] + dx + spots[it][2] > w }) break
        for (i in below) {
            out[i][0] += dx
            out[i][1] += dy
        }
        rest = below
    }
    return out
}
