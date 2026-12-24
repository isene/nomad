package com.isene.ferry

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One screen: the folders and when each last changed, and the files other
 * devices deleted, to bring back. The sync runs in the Sync service.
 */
class MainActivity : ComponentActivity() {
    // Bumped on resume and after each action, so the screen reads the files again.
    private var tick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.isene.update.Update.check(this)
        setContent {
            val ctx = LocalContext.current
            val dark = isSystemInDarkTheme()
            val scheme = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize()) { Screen(tick, dark) { tick++ } }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tick++
        Sync.up(this)
    }
}

private val TOP = File("/storage/emulated/0")

/** A colour per folder, the same one each time; lighter tones in dark mode. */
private fun folderColour(i: Int, dark: Boolean): Color {
    val light = listOf(0xFF1565C0, 0xFF2E7D32, 0xFFAD1457, 0xFF6A1B9A, 0xFFE65100, 0xFF00838F,
        0xFF5D4037, 0xFF283593, 0xFF9E9D24, 0xFFC62828, 0xFF00695C, 0xFF4527A0)
    val night = listOf(0xFF90CAF9, 0xFFA5D6A7, 0xFFF48FB1, 0xFFCE93D8, 0xFFFFCC80, 0xFF80DEEA,
        0xFFBCAAA4, 0xFF9FA8DA, 0xFFE6EE9C, 0xFFEF9A9A, 0xFF80CBC4, 0xFFB39DDB)
    return Color((if (dark) night else light)[i % 12])
}

/** Green when connected, red when the relay is out of reach, amber otherwise. */
private fun statusColour(line: String, dark: Boolean): Color = when {
    line.startsWith("connected") -> if (dark) Color(0xFF81C784) else Color(0xFF2E7D32)
    line.startsWith("cannot") || line.startsWith("lost") ->
        if (dark) Color(0xFFE57373) else Color(0xFFC62828)
    else -> if (dark) Color(0xFFFFB74D) else Color(0xFFEF6C00)
}

private fun whenText(t: Long): String =
    if (t == 0L) "never" else SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(t))

/** A folder picked in Android's picker, as a path: "primary:Documents/x" is /storage/emulated/0/Documents/x. */
private fun treePath(uri: Uri): String? {
    val id = DocumentsContract.getTreeDocumentId(uri) ?: return null
    val vol = id.substringBefore(':')
    val rel = id.substringAfter(':', "")
    val base = if (vol == "primary") TOP.path else "/storage/$vol"
    return if (rel.isEmpty()) base else "$base/$rel"
}

@Composable
private fun Screen(tick: Int, dark: Boolean, changed: () -> Unit) {
    val ctx = LocalContext.current
    val home = remember { Sync.home(ctx) }
    // Read on every tick: cheap files, and nothing runs while the screen is away.
    val shown = remember(tick) { home.shown() }
    val trash = remember(tick) { home.trash().take(200) }
    val status = remember(tick) { home.link() }
    val last = remember(tick) { home.lastLog() }
    val allFiles = remember(tick) { Environment.isExternalStorageManager() }
    val unlimited = remember(tick) {
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }
    var picking by remember { mutableStateOf<String?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: ""
        val err = home.import(text, Home.syncthingFolders(TOP), File(TOP, "Documents"))
        if (err != null) {
            Toast.makeText(ctx, err, Toast.LENGTH_LONG).show()
        } else {
            // The file holds the key; it should not lie about in shared storage.
            try { DocumentsContract.deleteDocument(ctx.contentResolver, uri) } catch (_: Exception) {}
            Toast.makeText(ctx, "Setup taken. Check the folders below.", Toast.LENGTH_LONG).show()
            Sync.restart(ctx)
        }
        changed()
    }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val name = picking
        picking = null
        val path = uri?.let { treePath(it) }
        if (name != null && path != null) {
            home.setPath(name, path)
            Sync.restart(ctx)
        }
        changed()
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("ferry", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        if (status.isNotEmpty()) {
            Text(status, color = statusColour(status, dark), modifier = Modifier.clickable { changed() })
        }
        if (last.isNotEmpty() && "the relay" !in last) {
            Text(last, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        if (!allFiles) {
            Text("ferry needs access to all files to sync the folders other apps made.")
            Button(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${ctx.packageName}")))
            }) { Text("Allow access to all files") }
            Spacer(Modifier.height(12.dp))
        }
        if (!home.key.exists()) {
            Text("Pick the setup file made on the laptop. ferry deletes it once it has read it.")
            Button(onClick = { importer.launch(arrayOf("*/*")) }) { Text("Import setup") }
            Spacer(Modifier.height(12.dp))
        }
        if (home.key.exists() && !unlimited) {
            Button(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${ctx.packageName}")))
            }) { Text("Let ferry sync with the screen off") }
            Spacer(Modifier.height(12.dp))
        }

        if (shown.isNotEmpty()) {
            Text("Folders", style = MaterialTheme.typography.titleMedium)
            shown.forEachIndexed { i, f ->
                Column(Modifier.fillMaxWidth().clickable { picking = f.name }.padding(vertical = 6.dp)) {
                    Text(f.name, color = folderColour(i, dark), fontWeight = FontWeight.Bold)
                    if (f.path.isEmpty()) {
                        Text("Not set: tap to pick its folder", color = statusColour("lost", dark))
                    } else {
                        Text(f.path.removePrefix(TOP.path + "/"), style = MaterialTheme.typography.bodySmall)
                        Text("${f.files} files · last change ${whenText(f.last)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (trash.isNotEmpty()) {
            Text("Deleted on another device", style = MaterialTheme.typography.titleMedium)
            Text("Tap one to bring it back.", style = MaterialTheme.typography.bodySmall)
            val index = shown.withIndex().associate { it.value.name to it.index }
            trash.forEach { t ->
                Column(Modifier.fillMaxWidth().clickable {
                    val back = home.restore(t)
                    Toast.makeText(ctx, if (back != null) "Back: ${back.name}" else "Its folder is not set",
                        Toast.LENGTH_SHORT).show()
                    changed()
                }.padding(vertical = 4.dp)) {
                    Text(t.rel)
                    Text("${t.folder} · ${t.day}", color = folderColour(index[t.folder] ?: 0, dark),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    picking?.let { name ->
        val choices = remember(name) { Home.syncthingFolders(TOP) }
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text("Folder for $name") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    choices.forEach { c ->
                        Text(c.path.removePrefix(TOP.path + "/"), Modifier.fillMaxWidth().clickable {
                            home.setPath(name, c.path)
                            picking = null
                            Sync.restart(ctx)
                            changed()
                        }.padding(vertical = 8.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { treePicker.launch(null) }) { Text("Another folder") } },
            dismissButton = {
                TextButton(onClick = {
                    home.setPath(name, "")
                    picking = null
                    Sync.restart(ctx)
                    changed()
                }) { Text("Leave out") }
            },
        )
    }
}
