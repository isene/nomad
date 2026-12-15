package com.isene.pointer

import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.system.exitProcess

/**
 * The helper Shizuku runs as the phone's shell user, which Android still
 * lets into Android/data and Android/obb. It only reads: it lists a folder
 * and opens a file for pointer to copy from. Every write is pointer's own,
 * with pointer's own rights. It answers for those two folders alone.
 */
class Shell : IShell.Stub() {
    override fun destroy() = exitProcess(0)

    override fun list(dir: String): String? =
        File(dir).takeIf(::mine)?.listFiles()?.joinToString("\n") {
            "${it.name}\t${if (it.isDirectory) 1 else 0}\t${it.length()}\t${it.lastModified() / 1000}"
        }

    override fun open(path: String): ParcelFileDescriptor? =
        File(path).takeIf(::mine)?.let {
            runCatching { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
        }

    private fun mine(f: File): Boolean = runCatching { f.canonicalPath }.getOrNull()
        ?.let { it.startsWith("/storage/") && isClosed(it) } == true
}

/** Inside Android/data or Android/obb, on any volume. */
fun isClosed(path: String): Boolean {
    val p = path.trimEnd('/')
    return listOf("/Android/data", "/Android/obb").any { p.endsWith(it) || p.contains("$it/") }
}
