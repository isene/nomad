package com.isene.pointer

import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A closed folder is copied out whole, under a free name, or not at all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClosedTest {
    /** The helper, played by a plain folder on the laptop. */
    private class Fake(val failOn: String = "") : IShell {
        override fun asBinder() = null
        override fun destroy() {}
        override fun list(dir: String): String? = File(dir).listFiles()?.joinToString("\n") {
            "${it.name}\t${if (it.isDirectory) 1 else 0}\t${it.length()}\t0"
        }
        override fun open(path: String): ParcelFileDescriptor? =
            if (failOn.isNotEmpty() && path.endsWith(failOn)) null
            else ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun game(): File {
        val root = Files.createTempDirectory("closed").toFile()
        val data = File(root, "Android/data/com.example.game/files").apply { mkdirs() }
        File(data, "save.dat").writeText("level 7")
        File(data, "maps").mkdir()
        File(data, "maps/one.map").writeText("####")
        return root
    }

    @Test fun only_android_data_and_obb_are_closed() {
        assertTrue(isClosed("/storage/emulated/0/Android/data"))
        assertTrue(isClosed("/storage/emulated/0/Android/obb/com.x/main.obb"))
        assertFalse(isClosed("/storage/emulated/0/Android/media/com.whatsapp"))
        assertFalse(isClosed("/storage/emulated/0/Android/database"))
    }

    @Test fun a_folder_is_copied_out_whole_and_a_second_copy_gets_a_number() {
        val root = game()
        val src = File(root, "Android/data/com.example.game/files").path
        val dest = File(root, "Download").apply { mkdir() }
        Closed.use(Fake())
        val first = Closed.copyOut(src, dest.path) { false }
        assertEquals("", first.error)
        assertEquals("level 7", File(dest, "files/save.dat").readText())
        assertEquals("####", File(dest, "files/maps/one.map").readText())
        val second = Closed.copyOut(src, dest.path) { false }
        assertEquals(File(dest, "files (2)").path, second.undo?.to)
        assertEquals(listOf("files", "files (2)"), dest.list()!!.sorted())
    }

    @Test fun a_copy_that_fails_leaves_nothing_behind() {
        val root = game()
        val src = File(root, "Android/data/com.example.game/files").path
        val dest = File(root, "Download").apply { mkdir() }
        Closed.use(Fake(failOn = "one.map"))
        val out = Closed.copyOut(src, dest.path) { false }
        assertEquals("Shizuku could not read it.", out.error)
        assertEquals(emptyList<String>(), dest.list()!!.toList())
    }
}
