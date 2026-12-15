package com.isene.pointer

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import uniffi.fe2o3_mobile_core.Done
import uniffi.fe2o3_mobile_core.Undo
import uniffi.fe2o3_mobile_core.UndoKind
import uniffi.fe2o3_mobile_core.pointerMove

/**
 * Android/data and Android/obb, which Android keeps closed to every app
 * since Android 13. pointer reaches them through Shizuku, which lends an
 * app the rights of the phone's shell user. Its helper ([Shell]) lists and
 * opens; pointer copies out with its own rights and never writes inside.
 */
object Closed {
    enum class State { NO_SHIZUKU, NOT_ALLOWED, READY }

    fun isClosed(path: String) = com.isene.pointer.isClosed(path)

    fun state(): State = when {
        !runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> State.NO_SHIZUKU
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> State.NOT_ALLOWED
        else -> State.READY
    }

    /** Ask Shizuku to let pointer in; `then` runs once you answered yes. */
    fun ask(then: () -> Unit) {
        val heard = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                Shizuku.removeRequestPermissionResultListener(this)
                if (grantResult == PackageManager.PERMISSION_GRANTED) then()
            }
        }
        Shizuku.addRequestPermissionResultListener(heard)
        Shizuku.requestPermission(1)
    }

    /** The helper while it is bound; null before the first closed folder. */
    @Volatile var shell: IShell? = null
        private set
    private var args: Shizuku.UserServiceArgs? = null
    private var link: ServiceConnection? = null

    /** Start the helper, or take the one running. */
    suspend fun bind(ctx: Context): IShell? {
        shell?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        val a = args ?: Shizuku.UserServiceArgs(ComponentName(ctx.packageName, Shell::class.java.name))
            .daemon(false).processNameSuffix("shell").version(BuildConfig.VERSION_CODE).also { args = it }
        return withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { cont ->
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val s = binder?.takeIf { it.pingBinder() }?.let { IShell.Stub.asInterface(it) }
                        shell = s
                        if (cont.isActive) cont.resume(s)
                    }
                    override fun onServiceDisconnected(name: ComponentName?) { shell = null }
                }
                link = conn
                runCatching { Shizuku.bindUserService(a, conn) }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    /** For the tests: a helper that is not Shizuku's. */
    internal fun use(s: IShell) { shell = s }

    /** pointer left the screen: the helper ends until the next closed folder. */
    fun drop() {
        val (a, c) = (args ?: return) to (link ?: return)
        shell = null
        link = null
        runCatching { Shizuku.unbindUserService(a, c, true) }
    }

    suspend fun list(ctx: Context, dir: String): String? =
        bind(ctx)?.let { s -> withContext(Dispatchers.IO) { runCatching { s.list(dir) }.getOrNull() } }

    /** Copy a file or a folder out of a closed folder, whole, into `into`,
     *  which must not exist yet. False, and nothing left, when it failed. */
    fun fetch(src: String, into: File, stop: () -> Boolean): Boolean {
        val s = shell ?: return false
        val ok = runCatching { fetchOne(s, src, into, stop) }.getOrDefault(false)
        if (!ok) into.deleteRecursively()
        return ok
    }

    private fun fetchOne(s: IShell, src: String, into: File, stop: () -> Boolean): Boolean {
        if (stop()) return false
        val items = s.list(src)
        if (items != null) {
            if (!into.mkdirs()) return false
            return items.lines().filter { it.isNotEmpty() }.all { l ->
                val name = l.substringBefore('\t')
                name.isNotEmpty() && fetchOne(s, "$src/$name", File(into, name), stop)
            }
        }
        val pfd = s.open(src) ?: return false
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { inp ->
            FileOutputStream(into).use { inp.copyTo(it) }
        }
        return true
    }

    /**
     * Copy an item out of a closed folder into `destDir`, as pointer's own
     * copy does it: a taken name gets a number, and nothing is left half
     * done. It is fetched into a hidden folder beside the target, then
     * moved into place, which on one disk is a rename.
     */
    fun copyOut(src: String, destDir: String, stop: () -> Boolean): Done {
        if (shell == null) return Done("Shizuku is not running.", null)
        val name = src.trimEnd('/').substringAfterLast('/')
        val part = File(destDir, ".pointer-part-${System.nanoTime()}")
        try {
            if (!part.mkdir()) return Done("No permission.", null)
            if (!fetch(src, File(part, name), stop)) return Done(if (stop()) "Cancelled." else "Shizuku could not read it.", null)
            val moved = pointerMove(File(part, name).path, destDir)
            val to = moved.undo?.to ?: return Done(moved.error, null)
            return Done("", Undo(UndoKind.COPIED, src, to))
        } finally {
            part.deleteRecursively()
        }
    }
}
