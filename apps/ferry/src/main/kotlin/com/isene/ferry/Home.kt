package com.isene.ferry

import java.io.File

/** What the screen shows for one folder. An empty path means "not set yet". */
data class Shown(val name: String, val path: String, val files: Int, val last: Long)

/** A file another device deleted, kept in ferry's trash on this phone. */
data class Trashed(val folder: String, val day: String, val rel: String, val file: File)

/**
 * ferry's home on the phone: the same files as `~/.ferry` on the laptop
 * (key, config, state/, trash/, log), in the app's private folder. The
 * Rust sync loop reads and writes them; this class is all the screen needs.
 */
class Home(val dir: File, private val list: File? = null) {
    val config = File(dir, "config")
    val key = File(dir, "key")
    val log = File(dir, "log")
    // Every folder the setup named, set or not: "name hint" per line.
    private val wanted = File(dir, "wanted")

    fun ready() = key.exists() && folders().isNotEmpty()

    /** The folders in the config: name to path. */
    fun folders(): Map<String, String> = lines(config)
        .filter { it.first == "folder" }
        .mapNotNull { (_, v) ->
            val i = v.indexOfFirst { it.isWhitespace() }
            if (i < 0) null else v.substring(0, i) to v.substring(i).trim()
        }
        .toMap()

    /** Every folder, set or not, with what ferry knows of it. */
    fun shown(): List<Shown> {
        val set = folders()
        val names = (lines(wanted).map { it.first } + set.keys).distinct()
        return names.map { name ->
            val st = File(dir, "state/$name")
            val files = if (st.exists()) st.readLines().count { '\t' in it } else 0
            Shown(name, set[name] ?: "", files, if (st.exists()) st.lastModified() else 0)
        }
    }

    /**
     * Take a setup file made on the laptop: relay, token, device, key and
     * the folder names, each with a hint of its folder name on the phone.
     * Each folder gets the Syncthing folder that matches its hint, or else
     * a folder of its own name under [newFolders]. A folder added later on
     * another device lands under [newFolders] too.
     */
    fun import(text: String, candidates: List<File>, newFolders: File): String? {
        val got = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { l -> l.substringBefore(' ') to l.substringAfter(' ', "").trim() }
        if (got.firstOrNull()?.first != "ferry-setup") return "This is no ferry setup file."
        val one = got.associate { it }
        val keyHex = one["key"] ?: return "The setup file has no key."
        if (!Regex("[0-9a-f]{64}").matches(keyHex)) return "The key in the setup file is broken."
        val relay = one["relay"] ?: return "The setup file has no relay."
        val token = one["token"] ?: return "The setup file has no token."
        dir.mkdirs()
        key.writeText(keyHex + "\n")
        val folders = got.filter { it.first == "folder" }.map { (_, v) ->
            v.substringBefore(' ') to v.substringAfter(' ', v.substringBefore(' ')).trim()
        }
        wanted.writeText(folders.joinToString("") { (n, h) -> "$n $h\n" })
        val paths = folders.map { (n, h) -> n to (match(h, n, candidates) ?: File(newFolders, n)).path }
        writeConfig(relay, token, one["device"] ?: "phone", newFolders.path, paths)
        return null
    }

    /** Set or change one folder's path; an empty path leaves it out. */
    fun setPath(name: String, path: String) {
        val s = lines(config).associate { it }
        val paths = (folders() + (name to path)).filter { it.value.isNotEmpty() }.toList()
        writeConfig(s["relay"] ?: "", s["token"] ?: "", s["device"] ?: "phone", s["new_folders"] ?: "", paths)
    }

    private fun writeConfig(relay: String, token: String, device: String, newFolders: String,
                            paths: List<Pair<String, String>>) {
        val b = StringBuilder("# ferry settings, written by the phone app\n")
        b.append("relay $relay\ntoken $token\ndevice $device\n")
        if (newFolders.isNotEmpty()) b.append("new_folders $newFolders\n")
        for ((n, p) in paths) b.append("folder $n $p\n")
        config.writeText(b.toString())
        publish()
    }

    /**
     * Write the folder paths, one per line, to [list] in shared storage, so
     * other apps (the phone pointer) can show them. Only when they changed.
     */
    fun publish() {
        val f = list ?: return
        val text = folders().values.sorted().joinToString("") { "$it\n" }
        runCatching {
            if (f.exists() && f.readText() == text) return
            f.parentFile?.mkdirs()
            f.writeText(text)
        }
    }

    /** Files other devices deleted, newest day first. */
    fun trash(): List<Trashed> {
        val root = File(dir, "trash")
        val out = mutableListOf<Trashed>()
        root.listFiles()?.forEach { f ->
            f.listFiles()?.forEach { day ->
                day.walkTopDown().filter { it.isFile }.forEach {
                    out += Trashed(f.name, day.name, it.relativeTo(day).path, it)
                }
            }
        }
        return out.sortedWith(compareByDescending<Trashed> { it.day }.thenBy { it.rel })
    }

    /** Put a deleted file back in its folder, beside a newer one if that came back. */
    fun restore(t: Trashed): File? {
        val root = folders()[t.folder] ?: return null
        var dest = File(root, t.rel)
        if (dest.exists()) {
            val ext = dest.extension.let { if (it.isEmpty()) "" else ".$it" }
            dest = File(dest.parentFile, dest.nameWithoutExtension + " (restored)" + ext)
        }
        dest.parentFile?.mkdirs()
        t.file.copyTo(dest, overwrite = true)
        t.file.delete()
        var d = t.file.parentFile
        while (d != null && d != File(dir, "trash") && d.list()?.isEmpty() == true) {
            d.delete()
            d = d.parentFile
        }
        return dest
    }

    /** The last line ferry wrote, without its time stamp. */
    fun lastLog(): String = if (!log.exists()) "" else
        log.readLines().lastOrNull { it.isNotBlank() }?.substringAfter("] ") ?: ""

    /** The last line about the relay link: connected, lost or out of reach, with its time. */
    fun link(): String = if (!log.exists()) "" else
        log.readLines().lastOrNull { "the relay" in it && "] " in it }?.let {
            it.substringAfter("] ") + " (" + it.substringAfter("[").substringBefore("]").substringAfter(' ') + ")"
        } ?: ""

    /** Keep the log short: the newest 200 lines once it passes 100 KB. */
    fun trimLog() {
        if (log.length() > 100_000) log.writeText(log.readLines().takeLast(200).joinToString("\n", postfix = "\n"))
    }

    companion object {
        /** Folders Syncthing keeps on this phone: those with a .stfolder inside. */
        fun syncthingFolders(top: File, depth: Int = 4): List<File> {
            val out = mutableListOf<File>()
            fun walk(d: File, left: Int) {
                if (File(d, ".stfolder").exists()) out += d
                if (left == 0) return
                d.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }
                    ?.forEach { walk(it, left - 1) }
            }
            walk(top, depth)
            return out.sortedBy { it.path }
        }

        /** The folder whose name is the hint or the name, or holds one of them. */
        fun match(hint: String, name: String, candidates: List<File>): File? {
            fun k(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
            val keys = listOf(k(hint), k(name)).filter { it.isNotEmpty() }
            return candidates.firstOrNull { k(it.name) in keys }
                ?: candidates.firstOrNull { c -> keys.any { k(c.name).contains(it) || it.contains(k(c.name)) } }
        }

        private fun lines(f: File): List<Pair<String, String>> = if (!f.exists()) emptyList() else
            f.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { l -> l.substringBefore(' ') to l.substringAfter(' ', "").trim() }
    }
}
