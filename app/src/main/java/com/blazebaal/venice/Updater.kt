package com.blazebaal.venice

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * In-app updates from the GitHub releases of the (public) repo: "beta" gets every build of the development branch,
 * "latest" every build of main. On the menu the app checks both; if one is newer than the installed build it offers
 * a button that downloads the APK and hands it to the system installer (PackageInstaller session, platform API only).
 * All builds are signed with the same key, so they install over each other and keep the saves.
 */
object Updater {
    private const val REPO = "blazebaal104/venice-game"
    private const val ACTION = "com.blazebaal.venice.UPDATE_STATUS"

    enum class State { IDLE, CHECKING, AVAILABLE, DOWNLOADING, INSTALLING, NEED_PERMISSION, ERROR, UP_TO_DATE }
    @Volatile var state = State.IDLE; private set
    @Volatile var newBuild = 0; private set
    @Volatile var progress = 0f; private set
    @Volatile var message = ""; private set
    private var apkUrl = ""
    private var checkedAt = 0L
    private var receiver: BroadcastReceiver? = null

    fun installedBuild(ctx: Context): Int = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    } catch (_: Exception) { 0 }

    /** quiet background check; at most every 10 minutes */
    fun check(ctx: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (state == State.CHECKING || state == State.DOWNLOADING || state == State.INSTALLING) return
        if (!force && now - checkedAt < 10 * 60_000L) return
        checkedAt = now
        val app = ctx.applicationContext
        state = State.CHECKING
        thread(name = "update-check", isDaemon = true) {
            try {
                val mine = installedBuild(app)
                var best = 0; var url = ""
                for (tag in arrayOf("beta", "latest")) {
                    val js = get("https://api.github.com/repos/$REPO/releases/tags/$tag") ?: continue
                    val o = JSONObject(js)
                    val n = Regex("build (\\d+)").find(o.optString("name"))?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    val assets = o.optJSONArray("assets") ?: continue
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name") == "GTACTV.apk" && n > best) { best = n; url = a.optString("browser_download_url") }
                    }
                }
                if (best > mine && url.isNotEmpty()) { newBuild = best; apkUrl = url; state = State.AVAILABLE }
                else state = State.UP_TO_DATE
            } catch (e: Exception) { state = State.IDLE }
        }
    }

    /** download and install the new build (the system asks the player to confirm) */
    fun install(ctx: Context) {
        if (state != State.AVAILABLE && state != State.ERROR && state != State.NEED_PERMISSION) return
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            // Android wants the player to allow installs from this app once
            state = State.NEED_PERMISSION
            message = "Consenti l'installazione di app da GTACTV, poi torna e premi di nuovo"
            try {
                ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
            return
        }
        state = State.DOWNLOADING; progress = 0f; message = ""
        thread(name = "update-download", isDaemon = true) {
            try {
                val f = File(app.cacheDir, "update.apk")
                download(apkUrl, f)
                state = State.INSTALLING
                registerReceiver(app)
                val pkgInst = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                val id = pkgInst.createSession(params)
                pkgInst.openSession(id).use { s ->
                    s.openWrite("gtactv.apk", 0, f.length()).use { out ->
                        f.inputStream().use { it.copyTo(out, 1 shl 16) }
                        s.fsync(out)
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pi = PendingIntent.getBroadcast(app, id, Intent(ACTION).setPackage(app.packageName), flags)
                    s.commit(pi.intentSender)
                }
            } catch (e: Exception) {
                state = State.ERROR; message = "Aggiornamento non riuscito: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private fun registerReceiver(app: Context) {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    PackageInstaller.STATUS_SUCCESS -> { state = State.UP_TO_DATE }      // the app restarts as the new build
                    else -> {
                        state = State.ERROR
                        message = "Installazione annullata o non riuscita" +
                            (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { " ($it)" } ?: "")
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, IntentFilter(ACTION), Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(r, IntentFilter(ACTION))
        receiver = r
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "GTACTV-updater")
        c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        return c
    }

    private fun get(url: String): String? {
        val c = open(url)
        return try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
    }

    private fun download(url: String, f: File) {
        var c = open(url)
        // github sends the APK from another host: follow the redirect by hand if the platform didn't
        var hops = 0
        while (c.responseCode in 300..399 && hops++ < 5) {
            val next = c.getHeaderField("Location") ?: break
            c.disconnect(); c = open(next)
        }
        try {
            if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.coerceAtLeast(1L)
            var got = 0L
            c.inputStream.use { input -> f.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); got += n; progress = (got.toFloat() / total).coerceIn(0f, 1f)
                }
            } }
        } finally { c.disconnect() }
    }
}
