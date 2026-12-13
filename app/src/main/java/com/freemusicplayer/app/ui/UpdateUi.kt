package com.freemusicplayer.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.freemusicplayer.app.BuildConfig
import com.freemusicplayer.app.update.UpdateInfo
import com.freemusicplayer.app.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** State machine for "check → what's new → download → install". */
class UpdateState(private val scope: CoroutineScope) {
    var info by mutableStateOf<UpdateInfo?>(null)
    var progress by mutableStateOf<Float?>(null)
    var error by mutableStateOf<String?>(null)
    var checking by mutableStateOf(false)
    var needsPermission by mutableStateOf(false)
    private var apk: File? = null

    fun check(manual: Boolean, onResult: (String) -> Unit = {}) {
        if (checking) return
        if (!Updater.configured) { if (manual) onResult("Updates aren't configured in this build (GITHUB_REPO).") ; return }
        checking = true
        scope.launch {
            try {
                val i = withContext(Dispatchers.IO) { Updater.check() }
                if (i == null) { if (manual) onResult("You're on the latest version (${BuildConfig.VERSION_NAME}).") }
                else info = i
            } catch (e: Exception) {
                if (manual) onResult("Couldn't check for updates: ${e.message}")
            } finally { checking = false }
        }
    }

    fun downloadAndInstall(context: Context) {
        val i = info ?: return
        error = null
        apk?.takeIf { it.exists() }?.let { install(context, it); return }
        progress = 0f
        scope.launch {
            try {
                val f = Updater.download(context, i) { p -> scope.launch(Dispatchers.Main) { progress = p } }
                apk = f
                progress = null
                install(context, f)
            } catch (e: Exception) {
                progress = null; error = e.message ?: "Download failed"
            }
        }
    }

    private fun install(context: Context, f: File) {
        if (!Updater.canInstall(context)) { needsPermission = true; return }
        needsPermission = false
        Updater.install(context, f)
    }

    fun dismiss() { info = null; progress = null; error = null; needsPermission = false }
}

@Composable
fun UpdateDialog(state: UpdateState) {
    val info = state.info ?: return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { if (state.progress == null) state.dismiss() },
        title = { Text("Update available: ${info.versionName}") },
        text = {
            Column {
                Text("You have ${BuildConfig.VERSION_NAME}. What's new:", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(info.notes, style = MaterialTheme.typography.bodyMedium)
                }
                state.progress?.let {
                    Spacer(Modifier.height(12.dp))
                    Text("Downloading… ${(it * 100).toInt()}%")
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                }
                if (state.needsPermission) {
                    Spacer(Modifier.height(12.dp))
                    Text("One-time step: Android needs your OK to install updates from this app. Tap \"Allow\", switch on " +
                        "\"Allow from this source\", press Back, then tap \"Install\" again.",
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                state.error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (state.needsPermission) TextButton(onClick = { Updater.openInstallPermissionSettings(context) }) { Text("Allow") }
            TextButton(onClick = { state.downloadAndInstall(context) }, enabled = state.progress == null) { Text("Install") }
        },
        dismissButton = { TextButton(onClick = { state.dismiss() }, enabled = state.progress == null) { Text("Later") } },
    )
}
