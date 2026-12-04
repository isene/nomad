package com.isene.zone

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.LocalDate
import java.util.Date
import kotlin.random.Random

// Three sizes and two weights, one typeface.
private val TITLE = 30.sp
private val BIG = 20.sp
private val BODY = 16.sp

// Screen brightness while a timed drill runs: nobody reads the phone then.
private const val DIM = 0.1f

/** The colours of one mode. Each drill and each rating has its own on top. */
class Ink(val dark: Boolean, val bg: Color, val fg: Color, val brand: Color) {
    fun of(d: Drill) = Color(if (dark) d.dark else d.light)
    fun of(r: Rating) = Color(if (dark) r.dark else r.light)
}

private val LIGHT = Ink(false, Color(0xFFFAFAF7), Color(0xFF1A1A2E), Color(0xFFB7410E))
private val DARK = Ink(true, Color(0xFF0A0A14), Color(0xFFE8E8F0), Color(0xFFF74C00))
private val LocalInk = staticCompositionLocalOf { LIGHT }

sealed interface Screen {
    data object Home : Screen
    data object Log : Screen
    data object About : Screen
    data class Open(val d: Drill) : Screen
    data class Run(val d: Drill, val pick: Int) : Screen
    data class Rate(val d: Drill, val amount: Int?) : Screen
}

/**
 * Where the app is, and the one running drill. Nothing runs between drills:
 * a timed drill posts two delayed calls (its start and its end), and the
 * screen stays on only while a drill is on screen.
 */
class Coach(private val act: ComponentActivity) {
    var screen by mutableStateOf<Screen>(Screen.Home)
    var going by mutableStateOf(false)      // a timed drill is past "Get ready"
    var endsAt by mutableLongStateOf(0L)    // wall clock, for "Ends at"
    var at by mutableIntStateOf(0)          // the line (X3, X4) or the step (X5) on screen
    private var began = 0L                  // when the timed part began, elapsedRealtime
    private var ring: Ringtone? = null
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = act.getSharedPreferences("zone", Context.MODE_PRIVATE)
    val logFile = File(act.filesDir, "log.tsv")

    /** The minutes or the step chosen last time. */
    fun pick(d: Drill) = prefs.getInt(d.id, d.choices.firstOrNull() ?: 0)

    fun start(d: Drill, pick: Int) {
        if (d.choices.isNotEmpty() && pick != pick(d)) prefs.edit().putInt(d.id, pick).apply()
        awake(true, dim = d.pick == Pick.MINUTES)
        going = false
        at = if (d.pick == Pick.STEP) pick - 1 else Random.nextInt(ALICE.size)
        screen = Screen.Run(d, pick)
        if (d.pick == Pick.MINUTES) handler.postDelayed(::begin, READY_MS)
    }

    private fun begin() {
        val run = screen as? Screen.Run ?: return
        bell()
        began = SystemClock.elapsedRealtime()
        endsAt = System.currentTimeMillis() + run.pick * 60_000L
        going = true
        handler.postDelayed(::end, run.pick * 60_000L)
    }

    private fun end() {
        val run = screen as? Screen.Run ?: return
        bell()
        quiet()
        screen = Screen.Rate(run.d, run.pick)
    }

    /** Stop, Done, Back, or the app leaving the screen while a drill runs. */
    fun stop() {
        val run = screen as? Screen.Run ?: return
        val d = run.d
        val timed = d.pick == Pick.MINUTES
        val started = going
        quiet()
        screen = when {
            timed && !started -> Screen.Open(d)
            timed -> Screen.Rate(d, minutesDone(SystemClock.elapsedRealtime() - began))
            d.pick == Pick.STEP -> Screen.Rate(d, at + 1)
            else -> Screen.Rate(d, null)
        }
    }

    /** The next line, or the next step of X5. */
    fun next() {
        val run = screen as? Screen.Run ?: return
        if (run.d.pick != Pick.STEP || at < run.d.steps.size - 1) at++
    }

    fun rate(r: Rating, note: String = "") {
        val rate = screen as? Screen.Rate ?: return
        logFile.appendText(Entry(LocalDate.now(), rate.d.id, rate.amount, r, note).line() + "\n")
        screen = Screen.Open(rate.d)
    }

    fun log(): List<Entry> = if (logFile.exists()) readLog(logFile.readText()) else emptyList()

    /** Hands the log as text to an app the person picks, such as mail or a chat. zone sends nothing itself. */
    fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "zone log")
            .putExtra(Intent.EXTRA_TEXT, shareText(log()))
        act.startActivity(Intent.createChooser(send, "Share log"))
    }

    fun back() {
        when (val s = screen) {
            is Screen.Run -> stop()
            is Screen.Rate -> screen = Screen.Open(s.d)
            else -> screen = Screen.Home
        }
    }

    fun close() {
        quiet()
        ring?.stop()
    }

    private fun quiet() {
        handler.removeCallbacksAndMessages(null)
        going = false
        awake(false, dim = false)
    }

    private fun awake(on: Boolean, dim: Boolean) {
        val w = act.window
        if (on) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        w.attributes = w.attributes.apply {
            screenBrightness = if (dim) DIM else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    /** The phone's own notice sound and a soft buzz. A missing sound never stops a drill. */
    private fun bell() {
        ring?.stop()
        ring = runCatching {
            RingtoneManager.getRingtone(act, Settings.System.DEFAULT_NOTIFICATION_URI)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        }.getOrNull()
        act.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(250, 80))
    }

    fun clock(ms: Long): String = DateFormat.getTimeFormat(act).format(Date(ms))
}

class MainActivity : ComponentActivity() {
    lateinit var coach: Coach

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        coach = Coach(this)
        setContent {
            val ink = if (isSystemInDarkTheme()) DARK else LIGHT
            CompositionLocalProvider(LocalInk provides ink) { App(coach) }
        }
    }

    // A drill ends when the app leaves the screen, so nothing runs unseen.
    override fun onStop() {
        super.onStop()
        coach.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        coach.close()
    }
}

@Composable
fun App(c: Coach) {
    val ink = LocalInk.current
    BackHandler(enabled = c.screen != Screen.Home) { c.back() }
    Box(Modifier.fillMaxSize().background(ink.bg).safeDrawingPadding().padding(16.dp)) {
        when (val s = c.screen) {
            Screen.Home -> Home(c)
            Screen.Log -> LogScreen(c)
            Screen.About -> About()
            is Screen.Open -> Open(c, s.d)
            is Screen.Run -> when (s.d.pick) {
                Pick.MINUTES -> Timed(c, s)
                Pick.STEP -> Steps(c, s.d)
                Pick.NONE -> Lines(c, s.d)
            }
            is Screen.Rate -> Rate(c, s)
        }
    }
}

@Composable
private fun Home(c: Coach) {
    val ink = LocalInk.current
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("zone", color = ink.brand, fontSize = TITLE, fontWeight = FontWeight.Bold)
            Body("Mental training for athletes and gamers.")
            Body("Do the drills in order. Master one before the next.")
            Spacer(Modifier.height(4.dp))
            DRILLS.forEach { d -> Bar("${d.id}   ${d.name}", ink.of(d)) { c.screen = Screen.Open(d) } }
            Spacer(Modifier.height(4.dp))
            Link("Log", ink.brand) { c.screen = Screen.Log }
        }
        // The menu is drawn on the screen itself, flat and square, not in a window of its own.
        Column(Modifier.align(Alignment.TopEnd), horizontalAlignment = Alignment.End) {
            Text(
                "⋮", color = ink.brand, fontSize = TITLE, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { menu = !menu }.padding(horizontal = 12.dp),
            )
            if (menu) Text(
                "About", color = ink.brand, fontSize = BIG, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(ink.bg).border(2.dp, ink.brand)
                    .clickable { menu = false; c.screen = Screen.About }.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun About() {
    val ink = LocalInk.current
    val uri = LocalUriHandler.current
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("zone ${BuildConfig.VERSION_NAME}", color = ink.brand, fontSize = TITLE, fontWeight = FontWeight.Bold)
        Body("Mental training for athletes and gamers: Geir Isene's six drills, X0 to X5, from his book \"Coaching and mental training\".")
        Body("No account, no tracking, no network. The log stays on the phone until you send it with Share log, under Log.")
        Body("Public domain.")
        Link("The drills: isene.org/mental-training", ink.brand) { uri.openUri("https://isene.org/mental-training/") }
        Link("All nomad apps: isene.org/nomad", ink.brand) { uri.openUri("https://isene.org/nomad/") }
    }
}

@Composable
private fun Open(c: Coach, d: Drill) {
    val ink = LocalInk.current
    val color = ink.of(d)
    var pick by remember(d) { mutableIntStateOf(c.pick(d)) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(d, color)
        d.lines.forEach { Body(it) }
        Text(d.goal, color = ink.fg, fontSize = BODY, fontWeight = FontWeight.Bold)
        if (d.choices.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Body(if (d.pick == Pick.MINUTES) "Minutes" else "Start at step")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                d.choices.forEach { n ->
                    val on = n == pick
                    Box(
                        Modifier.weight(1f).border(2.dp, color).background(if (on) color else Color.Transparent)
                            .clickable { pick = n }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$n", color = if (on) ink.bg else color, fontSize = BIG, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Bar("Start", color) { c.start(d, pick) }
    }
}

/** X0 to X2: no clock ticks on screen. It shows when the drill ends, and a bell marks it. */
@Composable
private fun Timed(c: Coach, run: Screen.Run) {
    val ink = LocalInk.current
    val color = ink.of(run.d)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(run.d, color)
        Text("${run.pick} min", color = ink.fg, fontSize = BIG, fontWeight = FontWeight.Bold)
        if (c.going) {
            Body("Running. A bell marks the end.")
            Text("Ends at ${c.clock(c.endsAt)}", color = color, fontSize = BIG, fontWeight = FontWeight.Bold)
        } else {
            Body("Get ready. A bell marks the start, in ${READY_MS / 1000} seconds.")
        }
        Spacer(Modifier.height(8.dp))
        Link("Stop", color) { c.stop() }
    }
}

/** X3 and X4: one line from the book at a time. */
@Composable
private fun Lines(c: Coach, d: Drill) {
    val ink = LocalInk.current
    val color = ink.of(d)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(d, color)
        Body(if (d.id == "X3") "Trainer: say this as your own." else "Say this to your trainer as your own.")
        Text(ALICE[c.at % ALICE.size], color = ink.fg, fontSize = TITLE, lineHeight = 38.sp)
        Spacer(Modifier.height(8.dp))
        Bar("Next line", color) { c.next() }
        Link("Done", color) { c.stop() }
    }
}

/** X5: one step at a time, with the four commands. */
@Composable
private fun Steps(c: Coach, d: Drill) {
    val ink = LocalInk.current
    val color = ink.of(d)
    val last = c.at >= d.steps.size - 1
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(d, color)
        Text("Step ${c.at + 1} of ${d.steps.size}", color = ink.fg, fontSize = BIG, fontWeight = FontWeight.Bold)
        Body(d.steps[c.at])
        COMMANDS.forEach { Text(it, color = color, fontSize = BIG, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(8.dp))
        if (last) Bar("Done", color) { c.stop() } else {
            Bar("Next step", color) { c.next() }
            Link("Done", color) { c.stop() }
        }
    }
}

@Composable
private fun Rate(c: Coach, rate: Screen.Rate) {
    val ink = LocalInk.current
    val color = ink.of(rate.d)
    val keys = LocalSoftwareKeyboardController.current
    var note by remember(rate) { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("How did it go?", color = ink.fg, fontSize = TITLE, fontWeight = FontWeight.Bold)
        val amount = amountText(rate.d, rate.amount)
        Text(
            listOf("${rate.d.id} ${rate.d.name}", amount).filter { it.isNotEmpty() }.joinToString("  ·  "),
            color = color, fontSize = BIG, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            note, { note = it },
            textStyle = TextStyle(color = ink.fg, fontSize = BODY),
            cursorBrush = SolidColor(color),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keys?.hide() }),
            modifier = Modifier.fillMaxWidth().border(2.dp, color).padding(12.dp),
            decorationBox = { field ->
                Box {
                    if (note.isEmpty()) Text("A note, if you like", color = ink.fg.copy(alpha = 0.5f), fontSize = BODY)
                    field()
                }
            },
        )
        Rating.entries.forEach { r ->
            Bar(r.word, ink.of(r)) {
                keys?.hide()
                c.rate(r, note)
            }
        }
    }
}

@Composable
private fun LogScreen(c: Coach) {
    val ink = LocalInk.current
    // A line a drill: a year of daily drills is about 10 KB, read at once.
    val list = remember { c.log() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Log", color = ink.brand, fontSize = TITLE, fontWeight = FontWeight.Bold)
        if (list.isEmpty()) Body("Nothing here yet. Do a drill, then rate it.")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list) { e ->
                val d = drill(e.drill)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.date.toString(), color = ink.fg, fontSize = BODY, modifier = Modifier.width(110.dp))
                    Text(e.drill, color = d?.let(ink::of) ?: ink.fg, fontSize = BODY, fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
                    Text(amountText(d, e.amount), color = ink.fg, fontSize = BODY, modifier = Modifier.weight(1f))
                    Text(e.rating.word, color = ink.of(e.rating), fontSize = BODY, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                }
                if (e.note.isNotEmpty()) Text(e.note, color = ink.fg, fontSize = BODY, modifier = Modifier.padding(start = 110.dp))
            }
        }
        if (list.isNotEmpty()) Bar("Share log", ink.brand) { c.share() }
    }
}

@Composable
private fun Title(d: Drill, color: Color) =
    Text("${d.id}  ${d.name}", color = color, fontSize = TITLE, fontWeight = FontWeight.Bold)

@Composable
private fun Body(text: String) = Text(text, color = LocalInk.current.fg, fontSize = BODY)

/** The main action of a screen: a bar in its colour. Square, flat. */
@Composable
private fun Bar(text: String, color: Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().background(color).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(text, color = LocalInk.current.bg, fontSize = BIG, fontWeight = FontWeight.Bold)
    }
}

/** A second action: a word in colour. */
@Composable
private fun Link(text: String, color: Color, onClick: () -> Unit) =
    Text(
        text, color = color, fontSize = BIG, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 8.dp),
    )
