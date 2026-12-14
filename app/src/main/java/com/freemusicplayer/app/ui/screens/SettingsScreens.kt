package com.freemusicplayer.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.freemusicplayer.app.BuildConfig
import com.freemusicplayer.app.MainActivity
import com.freemusicplayer.app.data.AppSettings
import com.freemusicplayer.app.notify.Notifications
import com.freemusicplayer.app.playback.PlaybackService
import com.freemusicplayer.app.ui.Artwork
import com.freemusicplayer.app.ui.LocalAppUi
import com.freemusicplayer.app.ui.UpdateState
import com.freemusicplayer.app.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
}

@Composable
private fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Switch(checked, onChange) },
    )
}

@Composable
fun SettingsScreen(update: UpdateState) {
    val ui = LocalAppUi.current
    val context = LocalContext.current
    val s by ui.container.settings.flow.collectAsState(AppSettings())
    val user by ui.container.account.user.collectAsState()
    val store = ui.container.settings
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun ensureNotif() {
        if (Build.VERSION.SDK_INT >= 33 && !Notifications.canPost(context)) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    var cacheMb by remember { mutableStateOf<Long?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackBar()
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 16.dp))

        Header("Account")
        ListItem(
            modifier = Modifier.clickable { ui.nav.navigate("account") },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            leadingContent = { if (user?.photo != null) Artwork(user?.photo, size = 40.dp, shape = androidx.compose.foundation.shape.CircleShape) else Icon(Icons.Default.AccountCircle, null) },
            headlineContent = { Text(user?.email ?: user?.name ?: "Not signed in") },
            supportingContent = { Text(if (user != null) "Library syncs across your phones" else "Sign in to sync playlists, likes and podcasts (optional)") },
        )

        Header("Notifications")
        if (!Notifications.canPost(context)) TextButton(onClick = { ensureNotif() }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("Notifications are blocked — tap to allow")
        }
        SwitchRow("New app versions", checked = s.notifyUpdates) { ensureNotif(); ui.scope.launch { store.setNotifyUpdates(it) } }
        SwitchRow("New podcast episodes", "Checked every few hours", s.notifyEpisodes) { ensureNotif(); ui.scope.launch { store.setNotifyEpisodes(it) } }
        SwitchRow("Finished downloads", checked = s.notifyDownloads) { ensureNotif(); ui.scope.launch { store.setNotifyDownloads(it) } }
        SwitchRow("Announcements", "News from the FreeMusicPlayer team", s.notifyAnnouncements) { ensureNotif(); ui.scope.launch { store.setNotifyAnnouncements(it) } }
        SwitchRow("New songs from artists you follow", "Checked every few hours", s.notifyReleases) { ensureNotif(); ui.scope.launch { store.setNotifyReleases(it) } }

        Header("Playback")
        ListItem(
            modifier = Modifier.clickable { ui.nav.navigate("equalizer") },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            headlineContent = { Text("Equalizer") },
            supportingContent = { Text(if (s.eqEnabled) "On" else "Off") },
        )
        ListItem(
            modifier = Modifier.clickable { ui.nav.navigate("import") },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            headlineContent = { Text("Import playlists") },
            supportingContent = { Text("From your Spotify data file or a pasted list") },
        )

        Header("AI")
        var device by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<com.freemusicplayer.app.data.OnDeviceAi.Status?>(null) }
        var aiRefresh by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
        androidx.compose.runtime.LaunchedEffect(aiRefresh) { device = ui.container.ai.onDevice.status() }
        com.freemusicplayer.app.ui.screens.AiSetupCard(device) { aiRefresh++ }

        Header("Downloads & storage")
        SwitchRow("Download only on Wi-Fi", checked = s.wifiOnlyDownloads) { ui.scope.launch { store.setWifiOnly(it) } }
        SwitchRow("Auto-download new podcast episodes", "Newest 3 per show you're subscribed to", s.autoDownloadEpisodes) { ui.scope.launch { store.setAutoDownloadEpisodes(it) } }
        ListItem(
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            headlineContent = { Text("Streaming cache") },
            supportingContent = { Text(cacheMb?.let { "$it MB used (max 512 MB)" } ?: "Songs you stream are cached so replays use less data") },
            trailingContent = {
                TextButton(onClick = {
                    ui.scope.launch {
                        cacheMb = withContext(Dispatchers.IO) {
                            val c = PlaybackService.cache(context)
                            c.keys.toList().forEach { k -> runCatching { c.removeResource(k) } }
                            c.cacheSpace / 1048576
                        }
                        ui.toast("Cache cleared")
                    }
                }) { Text("Clear") }
            },
        )

        Header("Appearance")
        Row(Modifier.padding(horizontal = 16.dp)) {
            listOf("dark" to "Dark", "light" to "Light", "system" to "System").forEach { (k, label) ->
                FilterChip(selected = s.theme == k, onClick = { ui.scope.launch { store.setTheme(k) } }, label = { Text(label) },
                    modifier = Modifier.padding(end = 8.dp))
            }
        }

        Header("Podcast charts country")
        OutlinedTextField(s.podcastCountry, { v -> if (v.length <= 2) ui.scope.launch { store.setCountry(v.lowercase()) } },
            modifier = Modifier.padding(horizontal = 16.dp).width(120.dp), singleLine = true, label = { Text("e.g. us, gb, il") })

        Header("Updates")
        SwitchRow("Check for updates when the app starts", checked = s.autoCheckUpdates) { ui.scope.launch { store.setAutoCheckUpdates(it) } }
        ListItem(
            modifier = Modifier.clickable { update.check(manual = true) { ui.toast(it) } },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            leadingContent = { Icon(Icons.Default.SystemUpdate, null) },
            headlineContent = { Text("Check for updates") },
            supportingContent = { Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
                if (!Updater.configured) " · update repo not set in this build" else "") },
            trailingContent = { if (update.checking) CircularProgressIndicator(Modifier.width(20.dp), strokeWidth = 2.dp) },
        )

        Header("Content sources")
        ui.container.catalog.sourceStatus().forEach { (name, ok) ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                leadingContent = { Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                    tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                headlineContent = { Text(name) },
                supportingContent = { Text(if (ok) "Active" else "Needs a free API key in local.properties (see guide)") },
            )
        }
        Text("All music comes from sources that allow free streaming (Creative Commons, public domain, artist uploads, " +
            "public radio streams and public podcast RSS feeds). Respect each track's license when sharing.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp))
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun AccountScreen(activity: MainActivity) {
    val ui = LocalAppUi.current
    val account = ui.container.account
    val user by account.user.collectAsState()
    val syncing by account.syncing.collectAsState()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend () -> Unit, success: String? = null) {
        busy = true; error = null
        ui.scope.launch {
            try { block(); success?.let { ui.toast(it) } }
            catch (e: Exception) { error = friendlyAuthError(e) }
            finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        BackBar()
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("Account", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            if (!account.available) {
                Text("Sign-in isn't set up in this build. The app works fully without an account (everything is stored on this phone). " +
                    "To enable sign-in and sync, add your free Firebase config (google-services.json) and rebuild — see the setup guide.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val u = user
            if (u != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(u.photo, size = 56.dp, shape = androidx.compose.foundation.shape.CircleShape, fallback = Icons.Default.AccountCircle)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(u.name ?: u.email ?: "Signed in", style = MaterialTheme.typography.titleMedium)
                        u.email?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(if (syncing) "Syncing your library…" else "Your playlists, liked songs, podcast subscriptions and podcast positions sync to every phone you sign in on.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Row {
                    OutlinedButton(onClick = { run({ account.fullSync() }, "Synced") }, enabled = !busy && !syncing) { Text("Sync now") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { run({ account.signOut() }, "Signed out") }, enabled = !busy) { Text("Sign out") }
                }
                Text("Signing out keeps your library on this phone.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                return@Column
            }
            Text("Optional: sign in to sync your library between phones. Without signing in everything stays on this phone.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Button(onClick = { run({ account.signInWithGoogle(activity) }, "Signed in") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Continue with Google")
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(password, { password = it }, label = { Text("Password (6+ characters)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Spacer(Modifier.height(12.dp))
            Row {
                Button(onClick = { run({ account.signIn(email, password) }, "Signed in") }, enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.weight(1f)) { Text("Sign in") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { run({ account.signUp(email, password) }, "Account created") },
                    enabled = !busy && email.isNotBlank() && password.length >= 6, modifier = Modifier.weight(1f)) { Text("Create account") }
            }
            TextButton(onClick = {
                if (email.isBlank()) error = "Type your email above first."
                else run({ account.resetPassword(email) }, "Password reset email sent to $email")
            }, enabled = !busy) { Text("Forgot password?") }
            if (busy) CircularProgressIndicator(Modifier.padding(8.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

private fun friendlyAuthError(e: Exception): String {
    val name = e.javaClass.simpleName
    return when {
        name.contains("NoCredential") -> "No Google account available on this phone, or Google sign-in isn't configured (check SHA-1 in Firebase)."
        name.contains("GetCredentialCancellation") -> "Sign-in cancelled."
        name.contains("InvalidCredentials") -> "Wrong email or password."
        name.contains("InvalidUser") -> "No account with that email."
        name.contains("UserCollision") -> "An account with this email already exists — sign in instead."
        name.contains("WeakPassword") -> "Password is too weak (use at least 6 characters)."
        name.contains("Network") -> "No internet connection."
        else -> e.message ?: "Something went wrong."
    }
}
