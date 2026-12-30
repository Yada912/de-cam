package io.github.yada912.decam.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.CameraModel
import io.github.yada912.decam.core.config.StorageConfig
import io.github.yada912.decam.core.library.Album
import io.github.yada912.decam.engine.library.Copies
import io.github.yada912.decam.engine.library.DriveAccess
import io.github.yada912.decam.engine.library.DriveAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where new files go, and where copies of them go. */
@Composable
internal fun SavingSettings(model: CameraModel) {
    val hud = LocalHud.current
    val c = hud.config.storage
    fun set(change: (StorageConfig) -> StorageConfig) = model.config.update { it.copy(storage = change(it.storage)) }
    val copies = remember { Copies.get(model.getApplication()) }
    val state by copies.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { copies.refresh() } }
    Section("Where photos are saved") {
        AlbumName(c.album) { v -> set { it.copy(album = v) } }
        Text("Copies of new photos", style = hud.label, color = hud.dim)
        CopyFolder(c.copyFolder) { v ->
            if (v.isEmpty()) copies.drop(Copies.FOLDER)
            set { it.copy(copyFolder = v) }
        }
        Drive(c.drive, copies) { v -> set { it.copy(drive = v) } }
        if (c.drive) Toggle("Only use Wi-Fi for Drive", c.driveWifiOnly) { v -> set { it.copy(driveWifiOnly = v) } }
        if (c.drive || c.copyFolder.isNotEmpty()) Toggle("Copy videos and sound too", c.copyVideos) { v -> set { it.copy(copyVideos = v) } }
        val lines = listOfNotNull(
            "${state.waiting} waiting to be copied".takeIf { state.waiting > 0 },
            "${state.inDrive} in Google Drive".takeIf { state.inDrive > 0 },
            "Sign in to Google Drive again to go on".takeIf { state.signIn && c.drive },
            "${state.failed} could not be copied. ${state.error.orEmpty()}".takeIf { state.failed > 0 },
        )
        lines.forEach { Text(it, style = hud.label, color = if (state.failed > 0 || state.signIn) hud.warning else hud.dim) }
        if (state.failed > 0 || state.signIn) Pill("Try again", copies::retry)
        Text("The photo is always saved on the phone first. Copies follow by themselves, also when de-cam is closed. Removing a photo here leaves its copies alone.", style = hud.label, color = hud.dim)
    }
}

@Composable
private fun AlbumName(album: String, change: (String) -> Unit) {
    val hud = LocalHud.current
    var text by remember(album) { mutableStateOf(album) }
    val problem = Album.problem(text.trim())
    Text("Album on this phone", style = hud.label, color = hud.dim)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(text, "Album name", Modifier.weight(1f), done = { if (problem == null) change(text.trim()) }) { text = it }
        if (text.trim() != album) Pill("Use", { if (problem == null) change(text.trim()) }, active = true, available = problem == null)
    }
    Text(if (problem != null) "The name $problem" else "Photos go to DCIM/${text.trim()} and videos to Movies/${text.trim()}. Older files stay where they are.", style = hud.label, color = if (problem != null) hud.warning else hud.dim)
}

@Composable
private fun CopyFolder(folder: String, change: (String) -> Unit) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val keep = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching { context.contentResolver.takePersistableUriPermission(uri, keep) }.onSuccess { change(uri.toString()) }
    }
    val name = remember(folder) { if (folder.isEmpty()) null else runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(folder)).substringAfterLast(':').ifEmpty { "Memory card" } }.getOrDefault("Chosen folder") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(name ?: "Choose a folder or memory card", { runCatching { pick.launch(null) } }, Modifier.weight(1f, fill = false), icon = "folder", active = name != null)
        if (name != null) Pill("Stop", {
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(folder), keep) }
            change("")
        })
    }
}

/** Google shows its own page to choose an account. de-cam never sees a password. */
@Composable
private fun Drive(on: Boolean, copies: Copies, change: (Boolean) -> Unit) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun ready() {
        change(true)
        copies.retry()
    }
    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        busy = false
        // Google explains a refusal in the answer, also when the page was closed.
        when (val a = if (r.data == null && r.resultCode != Activity.RESULT_OK) DriveAnswer.Problem("Google Drive was not connected") else DriveAccess.finish(context, r.data)) {
            is DriveAnswer.Ready -> ready()
            is DriveAnswer.Problem -> problem = a.message
            is DriveAnswer.Ask -> problem = "Google Drive was not connected"
        }
    }
    fun connect() {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            when (val a = DriveAccess.ask(context)) {
                is DriveAnswer.Ask -> page.launch(IntentSenderRequest.Builder(a.page).build())
                is DriveAnswer.Ready -> { busy = false; ready() }
                is DriveAnswer.Problem -> { busy = false; problem = a.message }
            }
        }
    }
    val state by copies.state.collectAsStateWithLifecycle()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(if (busy) "Asking Google" else if (on && !state.signIn) "Google Drive is on" else "Sign in to Google Drive", { if (!on || state.signIn) connect() }, Modifier.weight(1f, fill = false), icon = "cloud", active = on)
        if (on) Pill("Stop", {
            change(false)
            copies.drop(Copies.DRIVE)
            scope.launch { DriveAccess.disconnect(context) }
        })
    }
    problem?.let { Text(it, style = hud.label, color = hud.warning) }
    if (!on) Text("Puts a copy of each new photo in a \"de-cam\" folder in your Drive. de-cam can only see files it put there.", style = hud.label, color = hud.dim)
}
