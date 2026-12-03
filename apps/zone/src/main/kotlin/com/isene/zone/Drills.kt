package com.isene.zone

import java.time.LocalDate

// The drills X0 to X5 as Geir gives them in "Coaching and mental training"
// and the OnePageBook "Mental training: the core". Touches no Android class,
// so the tests run on the laptop.

/** What the drill screen offers to choose before Start. */
enum class Pick { NONE, MINUTES, STEP }

/** How a drill went: one tap after it ends. Colours are ARGB, light and dark. */
enum class Rating(val word: String, val light: Long, val dark: Long) {
    HARD("Hard", 0xFFB91C1C, 0xFFF87171),
    OK("OK", 0xFFC2410C, 0xFFFB923C),
    GOOD("Good", 0xFF15803D, 0xFF4ADE80),
}

class Drill(
    val id: String,
    val name: String,
    val light: Long,
    val dark: Long,
    val lines: List<String>,
    val goal: String,
    val pick: Pick = Pick.NONE,
    val steps: List<String> = emptyList(),
) {
    val choices: List<Int> = when (pick) {
        Pick.MINUTES -> listOf(1, 5, 10, 15, 30)
        Pick.STEP -> (1..steps.size).toList()
        Pick.NONE -> emptyList()
    }
}

/** A timed drill waits this long after Start, so the person can settle. */
const val READY_MS = 10_000L

val DRILLS = listOf(
    Drill(
        "X0", "Be here", 0xFF1D4ED8, 0xFF60A5FA,
        listOf(
            "Sit in a comfortable chair and close your eyes.",
            "Stay awake and alert, and do nothing in your mind.",
            "This is not meditation. No thinking, picturing or counting.",
            "Don't fight your thoughts either. That would be doing something.",
            "Breathing and a small shift are fine.",
            "Start with 1 minute. Build up to 5, 10, 15 and 30.",
            "Then try a noisy place, then open eyes on a spot.",
        ),
        "Goal: 30 minutes, still and alert, with no discomfort.",
        Pick.MINUTES,
    ),
    Drill(
        "X1", "Face someone", 0xFF0F766E, 0xFF2DD4BF,
        listOf(
            "Sit facing your trainer, and look at them.",
            "Stay calm and alert, and do nothing, as in X0.",
            "Blinking, breathing and a small shift are fine.",
            "The trainer points out twitching, moving, dozing off and busy thinking.",
        ),
        "Goal: 30 minutes, looking at another person, with no discomfort.",
        Pick.MINUTES,
    ),
    Drill(
        "X2", "Hold your ground", 0xFF6D28D9, 0xFFA78BFA,
        listOf(
            "Sit and look at your trainer, as in X1.",
            "The trainer tries to make you react, with words or acts. No touching.",
            "When you react, the trainer repeats exactly that, until it no longer works.",
            "The point is not to become a robot. It is to stand your ground.",
        ),
        "Goal: 30 minutes, calm, whatever the trainer does.",
        Pick.MINUTES,
    ),
    Drill(
        "X3", "Acknowledge", 0xFFA16207, 0xFFFACC15,
        listOf(
            "The trainer reads a line and says it to you as their own.",
            "Answer so they know you got it, and it is done: \"Thanks\", \"Good\", \"OK\".",
            "Too soft or too hard? The trainer says the line again.",
            "Afterwards, ask: how can I close my own thoughts and tasks like this?",
            "Start shows lines from Alice in Wonderland.",
        ),
        "Goal: you can acknowledge anyone, with ease.",
    ),
    Drill(
        "X4", "Deliver", 0xFF4D7C0F, 0xFFA3E635,
        listOf(
            "Read a line, then look at your trainer and say it as your own.",
            "Be direct and plain: no acting, no drama.",
            "If it does not sound meant or natural, the trainer asks you again.",
            "Start shows lines from Alice in Wonderland.",
        ),
        "Goal: you speak clearly and directly.",
    ),
    Drill(
        "X5", "Intention", 0xFFBE185D, 0xFFF472B6,
        listOf(
            "Face a chair with an ashtray, or any small thing, on it.",
            "Say \"Move up\" and lift it. Say \"Thank you\".",
            "Say \"Move down\" and set it down. Say \"Thank you\".",
            "There are five steps. Master each one before the next.",
        ),
        "Goal: full focus and intention, even when it is hard.",
        Pick.STEP,
        listOf(
            "Shout the commands while you move it with your hands. Keep going until your intention is strong. This trains focus and resolve.",
            "The same, while the trainer tries to throw you off.",
            "Use a normal voice, with the same resolve. Then with the trainer throwing you off. Resolve needs no force.",
            "Do it silently, with the same resolve. Then with the trainer throwing you off. Resolve needs no voice.",
            "Wrong words, right intention: say \"Thank you\" while you make it move up. Then with the trainer throwing you off. Resolve needs no words at all.",
        ),
    ),
)

fun drill(id: String): Drill? = DRILLS.firstOrNull { it.id == id }

/** The four commands of X5, in order. */
val COMMANDS = listOf("Move up", "Thank you", "Move down", "Thank you")

/** Lines for X3 and X4, from Alice's Adventures in Wonderland (public domain). */
val ALICE = listOf(
    "Curiouser and curiouser!",
    "Oh dear! Oh dear! I shall be late!",
    "Who in the world am I? Ah, that's the great puzzle!",
    "We're all mad here. I'm mad. You're mad.",
    "Begin at the beginning, and go on till you come to the end: then stop.",
    "I can't explain myself, I'm afraid, sir, because I'm not myself, you see.",
    "Everything's got a moral, if only you can find it.",
    "If everybody minded their own business, the world would go round a deal faster than it does.",
    "Take care of the sense, and the sounds will take care of themselves.",
    "It's no use going back to yesterday, because I was a different person then.",
    "Would you tell me, please, which way I ought to go from here?",
    "That depends a good deal on where you want to get to.",
    "Then it doesn't matter which way you go.",
    "Oh, you're sure to do that, if you only walk long enough.",
    "Then you should say what you mean.",
    "Not the same thing a bit!",
    "Why is a raven like a writing-desk?",
    "Twinkle, twinkle, little bat! How I wonder what you're at!",
    "Speak English! I don't know the meaning of half those long words, and, what's more, I don't believe you do either!",
    "Keep your temper.",
    "It's very easy to take more than nothing.",
    "Nobody asked your opinion.",
    "No room! No room!",
    "There's plenty of room!",
    "I don't think they play at all fairly.",
    "What is the use of a book without pictures or conversations?",
    "Be what you would seem to be.",
    "It was much pleasanter at home.",
    "Do cats eat bats, I wonder?",
    "If you knew Time as well as I do, you wouldn't talk about wasting it.",
    "I've a right to think.",
    "The best way to explain it is to do it.",
    "Everybody has won, and all must have prizes.",
    "Visit either you like: they're both mad.",
    "It's always six o'clock now.",
    "I'm sure those are not the right words.",
    "Sentence first, verdict afterwards.",
    "Stuff and nonsense!",
    "Would you like cats if you were me?",
    "Consider your verdict.",
    "Off with her head!",
    "Have some wine.",
    "I don't see any wine.",
    "Your hair wants cutting.",
    "You should learn not to make personal remarks.",
    "I want a clean cup. Let's all move one place on.",
    "It's the oldest rule in the book.",
    "Then it ought to be Number One.",
    "Who cares for you? You're nothing but a pack of cards!",
    "Take off your hat.",
    "It isn't mine.",
    "Tell us a story!",
    "That's very important.",
    "I can't go no lower. I'm on the floor, as it is.",
    "Why, there's hardly enough of me left to make one respectable person!",
)

/** One line of the log: the day, the drill, minutes or step (or none), the rating, a note. */
data class Entry(val date: LocalDate, val drill: String, val amount: Int?, val rating: Rating, val note: String = "") {
    // A line with no note keeps the old four fields.
    fun line() = listOf(date, drill, amount ?: "", rating.name.lowercase(), oneLine(note))
        .joinToString("\t").trimEnd('\t')
}

/** A note on one line: tabs and line breaks become spaces, so the log stays one line a drill. */
fun oneLine(s: String) = s.replace(Regex("\\s+"), " ").trim()

/** The log file, newest first. A line that cannot be read is left out. */
fun readLog(text: String): List<Entry> = text.lineSequence().mapNotNull { line ->
    val f = line.split('\t')
    if (f.size !in 4..5) return@mapNotNull null
    val date = runCatching { LocalDate.parse(f[0]) }.getOrNull() ?: return@mapNotNull null
    val rating = Rating.entries.firstOrNull { it.name.equals(f[3], ignoreCase = true) } ?: return@mapNotNull null
    if (drill(f[1]) == null) return@mapNotNull null
    Entry(date, f[1], f[2].toIntOrNull(), rating, f.getOrElse(4) { "" })
}.toList().asReversed()

/** The log as plain lines for a coach to read, newest first. */
fun shareText(log: List<Entry>): String = "zone log\n\n" + log.joinToString("\n") { e ->
    val d = drill(e.drill)
    val line = listOf(e.date.toString(), "${e.drill} ${d?.name ?: ""}".trim(), amountText(d, e.amount), e.rating.word)
        .filter { it.isNotEmpty() }.joinToString("  ")
    if (e.note.isEmpty()) line else "$line: ${e.note}"
}

/** "10 min", "step 3" or nothing, by what the drill counts. */
fun amountText(d: Drill?, n: Int?): String = when {
    n == null || d == null -> ""
    d.pick == Pick.MINUTES -> "$n min"
    d.pick == Pick.STEP -> "step $n"
    else -> ""
}

/** Whole minutes done in a timed drill that was stopped early, to the nearest. */
fun minutesDone(ms: Long): Int = ((ms + 30_000) / 60_000).toInt()
