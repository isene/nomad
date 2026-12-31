package com.isene.ferry

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.system.Os
import java.io.File
import kotlin.concurrent.thread

/** ferry's Rust sync loop, from libferry_jni.so. */
object Native {
    init {
        System.loadLibrary("ferry_jni")
    }

    /** Syncs until the process ends; returns only when ferry cannot start. */
    @JvmStatic external fun run()
}

/**
 * Runs ferry in the ":sync" process with a quiet notice, so it keeps one
 * sleeping connection to the relay with the screen off. Android stops a
 * service by ending it; this one ends its whole process, and with it the
 * Rust thread, so new settings apply when it starts again.
 */
class Sync : Service() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(QUIET, "Syncing", NotificationManager.IMPORTANCE_MIN))
        val notice = Notification.Builder(this, QUIET)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle("Syncing folders through the relay")
            .build()
        try {
            startForeground(1, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (_: Exception) {
            stopSelf()
            return
        }
        val home = home(this)
        if (!home.ready() || !Environment.isExternalStorageManager()) {
            stopSelf()
            return
        }
        if (started) return
        started = true
        home.trimLog()
        home.publish()
        Os.setenv("FERRY_HOME", home.dir.path, true)
        Os.setenv("FERRY_LOG", home.log.path, true)
        thread(name = "ferry") {
            Native.run()
            Handler(Looper.getMainLooper()).post { stopSelf() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        super.onDestroy()
        // The Rust thread cannot be stopped from here; the process can.
        Process.killProcess(Process.myPid())
    }

    companion object {
        private const val QUIET = "sync"
        @Volatile private var started = false

        /** ferry's files, and the list of its folders for other apps in shared storage. */
        fun home(ctx: Context) = Home(File(ctx.filesDir, "ferry"),
            File(Environment.getExternalStorageDirectory(), ".ferry/folders"))

        /** Start syncing, if the setup is done and the folders may be read. */
        fun up(ctx: Context) {
            if (!home(ctx).ready() || !Environment.isExternalStorageManager()) return
            try {
                ctx.startForegroundService(Intent(ctx, Sync::class.java))
            } catch (_: Exception) {
                // Android refuses a start from the background at some moments;
                // opening the app starts it.
            }
        }

        /** New settings: end the sync process and start a fresh one. */
        fun restart(ctx: Context) {
            ctx.stopService(Intent(ctx, Sync::class.java))
            Handler(Looper.getMainLooper()).postDelayed({ up(ctx) }, 1500)
        }
    }
}

/** After a restart of the phone or an update of the app. */
class Boot : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = Sync.up(ctx)
}
