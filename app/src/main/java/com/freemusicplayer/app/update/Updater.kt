package com.freemusicplayer.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.freemusicplayer.app.BuildConfig
import com.freemusicplayer.app.data.remote.Http
import com.freemusicplayer.app.data.remote.get
import com.freemusicplayer.app.data.remote.list
import com.freemusicplayer.app.data.remote.long
import com.freemusicplayer.app.data.remote.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val pageUrl: String,
)

/**
 * In-app updates, two free channels in the public GitHub repo (the newest wins):
 *  1. GitHub Releases: tag "v<major>.<minor>.<patch>" with the signed APK attached.
 *  2. The repo itself: updates/latest.json + the APK in the updates/ folder of the main branch.
 */
object Updater {
    val configured get() = BuildConfig.GITHUB_REPO.contains("/")

    /** Same rule as app/build.gradle.kts: 1.2.3 -> 10203. */
    fun codeFor(version: String): Long? {
        val parts = version.trim().removePrefix("v").removePrefix("V").substringBefore("-").split(".")
        if (parts.isEmpty() || parts.size > 3) return null
        val nums = parts.map { it.toIntOrNull() ?: return null } + List(3 - parts.size) { 0 }
        return nums[0] * 10000L + nums[1] * 100L + nums[2]
    }

    /** Returns info about a newer version, or null if the app is up to date. */
    suspend fun check(): UpdateInfo? {
        if (!configured) throw IOException("Update repo not configured (GITHUB_REPO in local.properties)")
        val fromRelease = runCatching { checkRelease() }
        val fromRepo = runCatching { checkRepo() }
        val best = listOfNotNull(fromRelease.getOrNull(), fromRepo.getOrNull()).maxByOrNull { it.versionCode }
        if (best != null) return best.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        // Neither channel answered: report the error (but "no release yet" just means up to date).
        val err = fromRepo.exceptionOrNull() ?: fromRelease.exceptionOrNull()
        if (err != null && fromRepo.isFailure && fromRelease.isFailure && err.message?.contains("404") != true) throw err
        return null
    }

    private suspend fun checkRepo(): UpdateInfo? {
        val base = "https://raw.githubusercontent.com/${BuildConfig.GITHUB_REPO}/main/updates/"
        val m = Http.getJson(base + "latest.json")
        val name = m["versionName"].str() ?: return null
        val code = codeFor(name) ?: return null
        val apk = m["apk"].str() ?: return null
        return UpdateInfo(name.removePrefix("v"), code, m["notes"].str() ?: "Bug fixes and improvements.",
            base + Uri.encode(apk), m["size"].long() ?: 0, "https://github.com/${BuildConfig.GITHUB_REPO}")
    }

    private suspend fun checkRelease(): UpdateInfo? {
        val r = Http.getJson("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest",
            mapOf("Accept" to "application/vnd.github+json"))
        val tag = r["tag_name"].str() ?: throw IOException("No release found")
        val code = codeFor(tag) ?: throw IOException("Release tag \"$tag\" isn't like v1.2.3")
        val apk = r["assets"].list().firstOrNull { it["name"].str()?.endsWith(".apk", true) == true }
            ?: throw IOException("Release $tag has no APK attached")
        return UpdateInfo(tag.removePrefix("v"), code, r["body"].str() ?: "Bug fixes and improvements.",
            apk["browser_download_url"].str()!!, apk["size"].long() ?: 0, r["html_url"].str().orEmpty())
    }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "FreeMusicPlayer-${info.versionName}.apk")
        Http.client.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code})")
            val total = resp.body.contentLength().takeIf { it > 0 } ?: info.sizeBytes
            var done = 0L
            resp.body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        }
        // Sanity check: is it really a newer build of this app?
        val pi = context.packageManager.getPackageArchiveInfo(file.path, 0)
        if (pi == null || pi.packageName != context.packageName)
            throw IOException("Downloaded file isn't a FreeMusicPlayer APK for this build")
        file
    }

    fun canInstall(context: Context) =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Opens the "Install unknown apps" switch for this app (needed once). */
    fun openInstallPermissionSettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Hands the APK to Android's package installer; the user taps "Update". */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
