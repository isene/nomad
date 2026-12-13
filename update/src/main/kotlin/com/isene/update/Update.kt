package com.isene.update

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONObject

/**
 * Offers a newer version of the app. `tools/publish` keeps the list: for
 * each app, its newest version and the link to its APK.
 *
 * One request when the app opens, at most once an hour, about 2 KB, on a
 * thread of its own. A process can live for days (gluon's mail service
 * keeps it), so the hour counts, not the process. Nothing runs after it,
 * and an offline phone shows nothing.
 */
object Update {
    const val LIST = "https://github.com/isene/nomad/releases/download/apk/versions.json"

    const val AGAIN = 3_600_000L
    internal var askedAt = 0L

    /** Reads the list once, and shows "Update to x.y" when it holds a
     *  newer version of this app. Call it from onCreate. */
    fun check(activity: Activity, list: String = LIST) {
        val now = System.currentTimeMillis()
        if (askedAt != 0L && now - askedAt < AGAIN) return
        askedAt = now
        ask(activity, list, tell = false)
    }

    /** Asks now, whatever the hour, from a menu: offers the update, or says
     *  in a short note that this is the newest, or that the list was out
     *  of reach. */
    fun checkNow(activity: Activity, list: String = LIST) {
        askedAt = System.currentTimeMillis()
        ask(activity, list, tell = true)
    }

    private fun ask(activity: Activity, list: String, tell: Boolean) {
        val app = activity.packageName.substringAfterLast('.')
        @Suppress("DEPRECATION")
        val mine = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: return
        thread(isDaemon = true) {
            val found = runCatching { newer(open(list).use { it.reader().readText() }, app, mine) }
            val update = found.getOrNull()
            if (update == null && !tell) return@thread
            activity.runOnUiThread {
                when {
                    update != null -> offer(activity, update.first, update.second)
                    found.isFailure -> note(activity, "Could not reach the update list. Try again later.")
                    else -> note(activity, "$app $mine is the newest.")
                }
            }
        }
    }

    /** The version and APK link that [list] holds for [app], when it is
     *  later than [mine]. */
    fun newer(list: String, app: String, mine: String): Pair<String, String>? {
        val entry = JSONObject(list).optJSONObject(app) ?: return null
        val version = entry.getString("version")
        return if (later(version, mine)) version to entry.getString("url") else null
    }

    /** True when version [a] is later than [b]: 0.10.0 is later than 0.9.9. */
    fun later(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private fun open(url: String): InputStream =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 10_000
        }.inputStream

    private fun offer(activity: Activity, version: String, url: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        AlertDialog.Builder(activity)
            .setMessage("A new version is out.")
            .setPositiveButton("Update to $version") { _, _ -> install(activity.applicationContext, url, version) }
            .setNegativeButton("Later", null)
            .show()
    }

    /** Streams the APK into Android's package installer, which asks the
     *  user to confirm. No file is left behind. */
    private fun install(ctx: Context, url: String, version: String) {
        Toast.makeText(ctx, "Downloading $version", Toast.LENGTH_SHORT).show()
        thread(isDaemon = true) {
            val installer = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            var id = -1
            runCatching {
                id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    open(url).use { input ->
                        session.openWrite("app.apk", 0, -1).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                    session.commit(sender(ctx))
                }
            }.onFailure {
                if (id >= 0) runCatching { installer.abandonSession(id) }
                ContextCompat.getMainExecutor(ctx).execute { failed(ctx) }
            }
        }
    }

    /** Where the installer reports back. It first asks for the user's
     *  confirmation, which this shows. */
    private fun sender(ctx: Context): IntentSender {
        val action = ctx.packageName + ".UPDATE"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val confirm = IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirm != null) {
                    c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                }
                c.unregisterReceiver(this)
                if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) failed(c)
            }
        }
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val intent = Intent(action).setPackage(ctx.packageName)
        val flags = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getBroadcast(ctx, 0, intent, flags).intentSender
    }

    private fun note(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()

    private fun failed(ctx: Context) =
        Toast.makeText(ctx, "The update failed. Try again later.", Toast.LENGTH_LONG).show()
}
