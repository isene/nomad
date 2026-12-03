package com.isene.mail.widget

import com.isene.gluon.openTab
import com.isene.gluon.Tab
import androidx.glance.appwidget.action.actionStartActivity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.LocalContext
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.isene.mail.data.WidgetStore
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.background
import com.isene.mail.data.Scope
import com.isene.mail.data.Settings

// Fixed colours rather than GlanceTheme's. With no panel behind it the
// text sits directly on the wallpaper, where a colour that follows the
// system light/dark theme is invisible half the time.
private val NAME = ColorProvider(Color(0xFFCFE3F0))
private val BODY = ColorProvider(Color.White)
private val GREY = ColorProvider(Color(0xFF666666))

/** One point under the system's 14. */
private val TEXT = 13.sp

/** The summary this widget is drawing, in the widget's own state. */
internal val SUMMARY = stringPreferencesKey("summary")

/** The colour behind the widget, as ARGB. 0 is none: the wallpaper shows
 *  through. */
internal val BACK = intPreferencesKey("back")

/** The colour of the header line, as ARGB. */
internal val HEAD = intPreferencesKey("head")

/** The header: the names of the views it shows. */
internal val TITLE = stringPreferencesKey("title")

/**
 * Unread mail on the home screen: a count and who it is from.
 *
 * Reads only the small summary the app writes when the count moves, so a
 * launcher redraw costs one short read. A tap on a line opens that
 * message; anywhere else opens the app.
 *
 * The summary comes through Glance's own state, read inside the
 * composition. Anything read in `provideGlance` is read once per session
 * and an update to a widget that already has one only recomposes — so
 * with the file read out here, every redraw drew the same bytes again
 * and the widget sat on the state it had when the session started.
 * That was the lag: a scope change redrew nothing, and only a new
 * session (leaving the app long enough, a restart) ever caught up.
 */
class MailWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            // Falling back to the file covers a widget just placed on the
            // home screen, whose state nobody has written yet.
            val prefs = currentState<Preferences>()
            val ctx = LocalContext.current
            val state = WidgetStore.parse(prefs[SUMMARY] ?: WidgetStore.text(ctx))
            val back = prefs[BACK] ?: Settings(ctx).widgetBack
            val head = prefs[HEAD] ?: Settings(ctx).widgetHead
            val title = prefs[TITLE] ?: Scope.homeTitle(Settings(ctx))
            GlanceTheme { WidgetContent(title, state.unread, state.rows, back, head) }
        }
    }
}

@Composable
private fun WidgetContent(
    title: String,
    unread: Int,
    rows: List<com.isene.mail.data.WidgetRow>,
    back: Int,
    head: Int,
) {
    // The first three views together, whatever scope the app has picked.
    val openApp = actionStartActivity(openTab(LocalContext.current, Tab.Mail))
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            // No background until the user chooses one: the wallpaper
            // shows through.
            .let { if (back ushr 24 == 0) it else it.background(Color(back)) }
            .padding(8.dp)
            .clickable(openApp),
        contentAlignment = Alignment.TopStart,
    ) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            // Always the first line, always at the left edge: the header
            // says which scope this is, and a title that moves when the
            // list empties reads as a different widget.
            Text(
                if (rows.isEmpty()) title else "$title  $unread",
                style = TextStyle(
                    fontWeight = FontWeight.Bold,
                    color = ColorProvider(Color(head)),
                    fontSize = TEXT,
                ),
                maxLines = 1,
                modifier = GlanceModifier.padding(bottom = 4.dp).clickable(openApp),
            )
            if (rows.isEmpty()) {
                Text(
                    if (unread == 0) "Nothing unread" else "Open the app",
                    style = TextStyle(color = if (unread == 0) GREY else BODY, fontSize = TEXT),
                )
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                    items(rows.size) { idx ->
                        val row = rows[idx]
                        Row(
                            // A Glance LazyColumn row swallows the parent
                            // Box's click, so each one needs its own.
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clickable(
                                    if (row.id.isEmpty()) openApp
                                    else actionStartActivity(com.isene.mail.work.MailNotices.open(LocalContext.current, row.id)),
                                ),
                        ) {
                            Text(
                                text = row.from,
                                style = TextStyle(
                                    fontWeight = FontWeight.Medium,
                                    color = NAME,
                                    fontSize = TEXT,
                                ),
                                modifier = GlanceModifier.width(96.dp),
                                maxLines = 1,
                            )
                            Text(
                                text = row.subject,
                                style = TextStyle(color = BODY, fontSize = TEXT),
                                maxLines = 1,
                                modifier = GlanceModifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
