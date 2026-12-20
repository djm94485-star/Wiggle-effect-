package com.wiggle.wall

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.UnknownHostException
import java.net.URL

enum class UpState { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, ERROR }

/**
 * In-app updater. The newest GitHub release is the source of truth (a release only exists once its APK
 * is built, so a version is never announced before it can be downloaded). The APK is downloaded to the
 * app cache, checked (same package, higher version) and handed to the system PackageInstaller, which
 * installs it OVER the existing version as long as both are signed with the same key.
 *
 * State lives here (not in the Activity) so a running download survives screen rotation.
 */
object Updater {
    const val AUTHOR = "\u300E\uFF33\uFF28\uFF14\uFF24\u300F"        // 『ＳＨ４Ｄ』
    const val GITHUB_URL = "https://github.com/djm94485-star"
    const val REPO_URL = "https://github.com/djm94485-star/Wiggle-effect-"
    private const val API_LATEST = "https://api.github.com/repos/djm94485-star/Wiggle-effect-/releases/latest"
    const val ACTION_RESULT = "com.wiggle.wall.INSTALL_RESULT"

    class Info(val versionName: String, val notes: String, val apkUrl: String, val size: Long)

    @Volatile var state = UpState.IDLE; private set
    @Volatile var info: Info? = null; private set
    @Volatile var pct = 0; private set
    @Volatile var error = ""; private set
    /** Set by the visible screen; called on the main thread whenever state / progress changes. */
    @Volatile var listener: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private fun publish() { main.post { listener?.invoke() } }

    // ---------------- versions ----------------
    private fun pkg(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    fun currentVersionName(ctx: Context): String = try { pkg(ctx).versionName ?: "?" } catch (e: Exception) { "?" }
    private fun codeOf(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
    private fun currentCode(ctx: Context): Long = try { codeOf(pkg(ctx)) } catch (e: Exception) { 0L }

    /** "2.10" > "2.9": compared number by number, a leading v is ignored. */
    fun isNewer(latest: String, current: String): Boolean {
        fun parts(s: String) = s.trim().removePrefix("v").removePrefix("V").split('.', '-', '_')
            .map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(latest); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    // ---------------- check ----------------
    private class NoRelease : IOException("No release yet")

    private fun fetchLatest(): Info {
        val c = URL(API_LATEST).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 12000; c.readTimeout = 15000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "WiggleWallpaper-Updater")
            when (val code = c.responseCode) {
                404 -> throw NoRelease()
                403, 429 -> throw IOException("GitHub is busy, try again in a few minutes")
                !in 200..299 -> throw IOException("Server error ($code)")
            }
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = o.optString("tag_name").removePrefix("v").removePrefix("V")
            if (tag.isEmpty()) throw IOException("Bad release data")
            val assets = o.optJSONArray("assets")
            var url = ""; var size = 0L
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", true)) {
                    url = a.optString("browser_download_url"); size = a.optLong("size", 0L); break
                }
            }
            if (url.isEmpty()) throw NoRelease()          // release exists but its APK isn't uploaded yet
            return Info(tag, o.optString("body").trim(), url, size)
        } finally { c.disconnect() }
    }

    /** Looks for a newer release. onResult(true) when one was found (main thread). Ignored while busy. */
    fun check(app: Context, onResult: ((Boolean) -> Unit)? = null) {
        if (state == UpState.CHECKING || state == UpState.DOWNLOADING) return
        val ctx = app.applicationContext
        state = UpState.CHECKING; error = ""; publish()
        Thread {
            var found = false
            try {
                val latest = fetchLatest()
                if (isNewer(latest.versionName, currentVersionName(ctx))) {
                    info = latest; found = true
                    state = if (verify(ctx, apkFile(ctx, latest), latest.size)) UpState.READY else UpState.AVAILABLE
                } else {
                    info = null; state = UpState.UP_TO_DATE; cleanup(ctx)
                }
            } catch (e: NoRelease) {
                info = null; state = UpState.UP_TO_DATE
            } catch (e: UnknownHostException) {
                state = UpState.ERROR; error = "No internet connection"
            } catch (e: Throwable) {
                state = UpState.ERROR; error = e.message?.takeIf { it.length < 60 } ?: "Couldn't check for updates"
            }
            publish()
            main.post { onResult?.invoke(found) }
        }.start()
    }

    // ---------------- download ----------------
    private fun dir(ctx: Context) = File(ctx.cacheDir, "update").apply { mkdirs() }
    private fun apkFile(ctx: Context, i: Info) = File(dir(ctx), "WiggleWallpaper-v${i.versionName}.apk")
    private fun cleanup(ctx: Context) { dir(ctx).listFiles()?.forEach { it.delete() } }

    /** The file is a complete APK of this app, newer than the installed one. */
    private fun verify(ctx: Context, f: File, expectedSize: Long): Boolean {
        if (!f.exists() || f.length() <= 0L) return false
        if (expectedSize > 0 && f.length() != expectedSize) return false
        val p = try { ctx.packageManager.getPackageArchiveInfo(f.path, 0) } catch (e: Exception) { null } ?: return false
        return p.packageName == ctx.packageName && codeOf(p) > currentCode(ctx)
    }

    /** Downloads the APK. onReady runs on the main thread once the file is complete and verified. */
    fun download(app: Context, onReady: () -> Unit) {
        val i = info ?: return
        if (state == UpState.DOWNLOADING || state == UpState.CHECKING) return
        val ctx = app.applicationContext
        val f = apkFile(ctx, i)
        if (verify(ctx, f, i.size)) { state = UpState.READY; publish(); main.post(onReady); return }
        state = UpState.DOWNLOADING; pct = 0; error = ""; publish()
        Thread {
            val part = File(f.path + ".part")
            try {
                cleanup(ctx)
                val c = URL(i.apkUrl).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15000; c.readTimeout = 30000
                    c.setRequestProperty("User-Agent", "WiggleWallpaper-Updater")
                    if (c.responseCode !in 200..299) throw IOException("Download failed (${c.responseCode})")
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: i.size
                    var done = 0L; var last = -1
                    c.inputStream.use { inp ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n); done += n
                                if (total > 0) {
                                    val p = (done * 100 / total).toInt().coerceIn(0, 100)
                                    if (p != last) { last = p; pct = p; publish() }
                                }
                            }
                        }
                    }
                } finally { c.disconnect() }
                if (!part.renameTo(f)) throw IOException("Couldn't save the file")
                if (!verify(ctx, f, 0L)) { f.delete(); throw IOException("Downloaded file doesn't match this app") }
                state = UpState.READY; publish()
                main.post(onReady)
            } catch (e: UnknownHostException) {
                part.delete(); state = UpState.ERROR; error = "No internet connection"; publish()
            } catch (e: Throwable) {
                part.delete(); state = UpState.ERROR
                error = e.message?.takeIf { it.length < 60 } ?: "Download failed"; publish()
            }
        }.start()
    }

    // ---------------- install ----------------
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    /** Hands the downloaded APK to the system installer (it asks the user to confirm the update). */
    fun install(app: Context): Boolean {
        val ctx = app.applicationContext
        val i = info ?: return false
        val f = apkFile(ctx, i)
        if (!verify(ctx, f, 0L)) { state = UpState.ERROR; error = "Update file missing, tap to retry"; info = i; publish(); return false }
        return try {
            val pi = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val id = pi.createSession(params)
            try {
                pi.openSession(id).use { s ->
                    FileInputStream(f).use { inp ->
                        s.openWrite("wiggle", 0, f.length()).use { out -> inp.copyTo(out); s.fsync(out) }
                    }
                    val intent = Intent(ctx, UpdateInstallReceiver::class.java).setAction(ACTION_RESULT)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(PendingIntent.getBroadcast(ctx, id, intent, flags).intentSender)
                }
            } catch (t: Throwable) { try { pi.abandonSession(id) } catch (e: Exception) { }; throw t }
            true
        } catch (t: Throwable) {
            state = UpState.ERROR; error = "Couldn't start the install"; publish(); false
        }
    }
}

/** Receives the installer's result: shows its confirm screen, or a clear message when it fails. */
class UpdateInstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(ctx: Context, i: Intent) {
        fun say(m: String) = Toast.makeText(ctx.applicationContext, m, Toast.LENGTH_LONG).show()
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { ctx.startActivity(confirm) } catch (e: Exception) { say("Couldn't open the installer") }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> say("Updated. Open Wiggle Wallpaper again")
            PackageInstaller.STATUS_FAILURE_ABORTED -> say("Update cancelled")
            PackageInstaller.STATUS_FAILURE_STORAGE -> say("Not enough free storage to update")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                say("Couldn't install over the old version (different signing key). Uninstall the old app once, then install the new APK.")
            else -> say("Update failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown error"))
        }
    }
}
