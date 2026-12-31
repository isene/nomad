package com.isene.ferry

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTest {
    private val key = "ab".repeat(32)

    private fun tmp(): File = Files.createTempDirectory("ferry").toFile()

    /** A phone's shared storage with three Syncthing folders, one of them nested. */
    private fun phone(): File {
        val top = tmp()
        for (p in listOf("notes", "Sync/tasks", "kastrup-gw", "Android/data/x")) {
            File(top, p).mkdirs()
            File(top, "$p/.stfolder").mkdirs()
        }
        return top
    }

    private fun setup(vararg folders: String) =
        "ferry-setup 1\nrelay wss://example.org/ferry\ntoken t0k\ndevice phone\nkey $key\n" +
            folders.joinToString("") { "folder $it\n" }

    @Test
    fun syncthing_folders_are_found_but_not_under_android() {
        val names = Home.syncthingFolders(phone()).map { it.name }.sorted()
        assertEquals(listOf("kastrup-gw", "notes", "tasks"), names)
    }

    @Test
    fun import_matches_each_folder_by_hint_or_name() {
        val top = phone()
        val home = Home(File(tmp(), "ferry"))
        val err = home.import(setup("notes notes", "kastrup-gateway kastrup-gw", "tasks tasks", "library library"),
            Home.syncthingFolders(top), File(top, "Documents"))
        assertNull(err)
        assertEquals(key, home.key.readText().trim())
        val f = home.folders()
        assertEquals(File(top, "notes").path, f["notes"])
        assertEquals(File(top, "kastrup-gw").path, f["kastrup-gateway"])
        assertEquals(File(top, "Sync/tasks").path, f["tasks"])
        // A folder with no Syncthing match gets one of its own name in Documents.
        assertEquals(File(top, "Documents/library").path, f["library"])
        assertTrue(home.config.readText().contains("relay wss://example.org/ferry\ntoken t0k\ndevice phone\n"))
        assertTrue(home.config.readText().contains("new_folders ${File(top, "Documents").path}\n"))
    }

    @Test
    fun the_folder_list_for_other_apps_follows_the_settings() {
        val top = tmp()
        val list = File(top, ".ferry/folders")
        val home = Home(File(tmp(), "ferry"), list)
        assertNull(home.import(setup("notes notes", "tasks tasks"), emptyList(), File(top, "Documents")))
        assertEquals("${File(top, "Documents/notes").path}\n${File(top, "Documents/tasks").path}\n", list.readText())
        home.setPath("tasks", "")
        assertEquals("${File(top, "Documents/notes").path}\n", list.readText())
        // Nothing changed, so nothing is written.
        list.setLastModified(1_000_000L)
        home.publish()
        assertEquals(1_000_000L, list.lastModified())
    }

    @Test
    fun a_broken_setup_file_is_refused_and_writes_nothing() {
        val home = Home(File(tmp(), "ferry"))
        assertNotNull(home.import("hello", emptyList(), tmp()))
        assertNotNull(home.import("ferry-setup 1\nkey 1234\nrelay x\ntoken y\n", emptyList(), tmp()))
        assertTrue(!home.key.exists())
    }

    @Test
    fun set_path_changes_one_folder_and_leave_out_drops_it() {
        val top = phone()
        val home = Home(File(tmp(), "ferry"))
        home.import(setup("notes notes", "library library"), Home.syncthingFolders(top), File(top, "Documents"))
        home.setPath("library", "/storage/emulated/0/Books")
        assertEquals("/storage/emulated/0/Books", home.folders()["library"])
        home.setPath("notes", "")
        assertNull(home.folders()["notes"])
        assertTrue(home.config.readText().startsWith("# ferry settings"))
        assertTrue(home.config.readText().contains("token t0k\n"))
        // Changing a path keeps where new folders go.
        assertTrue(home.config.readText().contains("new_folders ${File(top, "Documents").path}\n"))
    }

    @Test
    fun a_deleted_file_comes_back_beside_a_newer_one() {
        val top = phone()
        val home = Home(File(tmp(), "ferry"))
        home.import(setup("notes notes"), Home.syncthingFolders(top), File(top, "Documents"))
        val day = File(home.dir, "trash/notes/2026-12-25")
        File(day, "sub").mkdirs()
        File(day, "sub/a.md").writeText("old")
        File(day, "b.md").writeText("gone")
        File(top, "notes/b.md").writeText("new")
        val t = home.trash()
        assertEquals(listOf("b.md", "sub/a.md"), t.map { it.rel })
        assertEquals(File(top, "notes/sub/a.md"), home.restore(t[1]))
        assertEquals("old", File(top, "notes/sub/a.md").readText())
        assertEquals(File(top, "notes/b (restored).md"), home.restore(t[0]))
        assertEquals("new", File(top, "notes/b.md").readText())
        assertTrue(home.trash().isEmpty())
        assertTrue(!File(home.dir, "trash/notes").exists())
    }

    @Test
    fun the_link_line_is_the_last_one_about_the_relay() {
        val home = Home(File(tmp(), "ferry"))
        home.dir.mkdirs()
        File(home.dir, "log").writeText(
            "[2026-12-25 10:00:00] cannot reach the relay: refused\n" +
                "[2026-12-25 10:00:05] connected to the relay\n" +
                "[2026-12-25 10:01:00] notes/a.md: from laptop\n")
        assertEquals("connected to the relay (10:00:05)", home.link())
        assertEquals("notes/a.md: from laptop", home.lastLog())
    }
}
