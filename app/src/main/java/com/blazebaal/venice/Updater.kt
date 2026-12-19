package com.blazebaal.venice

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates from inside the game. At launch it asks GitHub for the "latest" release (the one CI publishes on every
 * build); if its build number is newer than this one, a dialog offers it. "Aggiorna" downloads the APK into the
 * app's cache (with progress) and hands it straight to Android's package installer: no APK file to find, open or
 * delete, nothing left in Downloads. The same key signs every build, so it installs over this one and keeps the
 * saves. The first time, Android asks once to allow installs from this app.
 */
object Updater {
    private const val API = "https://api.github.com/repos/blazebaal104/venice-game/releases/tags/latest"
    private const val ACTION = "com.blazebaal.venice.INSTALL_STATUS"

    private var pending: Remote? = null          // waiting for the "allow installs from this app" permission
    private var busy = false

    class Remote(val build: Int, val url: String, val size: Long, val notes: String)

    private fun installed(ctx: Context): Int {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    }

    /** at launch: look for a newer build in the background, offer it on the UI thread */
    fun check(act: Activity) {
        // a download from a previous session that never got installed: just space taken
        File(act.cacheDir, "update.apk").delete()
        Thread {
            val r = try { fetch() } catch (_: Exception) { null } ?: return@Thread
            val mine = try { installed(act) } catch (_: Exception) { return@Thread }
            if (r.build > mine) Handler(Looper.getMainLooper()).post { if (!act.isFinishing) offer(act, r, mine) }
        }.apply { isDaemon = true; name = "updater" }.start()
    }

    /** the release: its build number ("build N" in the title), the APK, and what changed */
    private fun fetch(): Remote? {
        val c = URL(API).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (c.responseCode != 200) return null
            val j = org.json.JSONObject(c.inputStream.bufferedReader().readText())
            val build = Regex("""build\s+(\d+)""").find(j.optString("name"))?.groupValues?.get(1)?.toIntOrNull() ?: return null
            val assets = j.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == "Venezia.apk") {
                    val body = j.optString("body")
                    val notes = body.substringAfter("Novità:", "").trim()
                    return Remote(build, a.getString("browser_download_url"), a.optLong("size"), notes)
                }
            }
            return null
        } finally { c.disconnect() }
    }

    private fun offer(act: Activity, r: Remote, mine: Int) {
        val mb = r.size / 1048576
        val msg = StringBuilder("È disponibile la build ${r.build} (hai la $mine).\n\nDownload: $mb MB")
        if (r.notes.isNotEmpty()) msg.append("\n\nNovità:\n").append(r.notes.take(600))
        AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Nuovo aggiornamento")
            .setMessage(msg)
            .setPositiveButton("Aggiorna") { _, _ -> start(act, r) }
            .setNegativeButton("Più tardi", null)
            .show()
    }

    private fun start(act: Activity, r: Remote) {
        if (busy) return
        // Android 8+: this app must be allowed to install apps (asked once, in the system settings)
        if (!act.packageManager.canRequestPackageInstalls()) {
            pending = r
            AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Un permesso, una volta sola")
                .setMessage("Per aggiornarsi da solo, il gioco deve poter installare app. Nella prossima schermata attiva \"Consenti da questa fonte\", poi torna indietro.")
                .setPositiveButton("Apri impostazioni") { _, _ ->
                    act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")))
                }
                .setNegativeButton("Annulla") { _, _ -> pending = null }
                .show()
            return
        }
        download(act, r)
    }

    /** back from the permission screen: carry on if it was granted */
    fun onResume(act: Activity) {
        val r = pending ?: return
        if (act.packageManager.canRequestPackageInstalls()) { pending = null; download(act, r) }
    }

    private fun download(act: Activity, r: Remote) {
        busy = true
        val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val label = TextView(act).apply { setPadding(0, 18, 0, 0) }
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(56, 32, 56, 8); addView(bar); addView(label) }
        var cancelled = false
        val dlg = AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Scarico la build ${r.build}")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Annulla") { _, _ -> cancelled = true }
            .show()
        val ui = Handler(Looper.getMainLooper())
        val file = File(act.cacheDir, "update.apk")
        Thread {
            var ok = false; var err = ""
            try {
                // GitHub answers with a redirect to its file storage (https -> https: followed)
                val c = URL(r.url).openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 30000; c.instanceFollowRedirects = true
                val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
                c.inputStream.use { inp ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16); var got = 0L; var lastUi = 0L
                        while (!cancelled) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); got += n
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 150) {
                                lastUi = now
                                val p = if (total > 0) (got * 1000 / total).toInt() else 0
                                ui.post { bar.progress = p; label.text = "${got / 1048576} / ${total / 1048576} MB" }
                            }
                        }
                        ok = !cancelled && (total <= 0 || got == total)
                        if (!ok && !cancelled) err = "download interrotto"
                    }
                }
                c.disconnect()
            } catch (e: Exception) { err = e.message ?: e.javaClass.simpleName }
            // the copy into the installer (~150 MB) here on this thread: on the main thread it froze a Galaxy A15 for
            // over 10 s and Android reported the game as not responding
            var installErr: String? = null
            if (ok) {
                ui.post { label.text = "Preparo l'installazione…" }
                installErr = install(act, file)
            }
            ui.post {
                try { dlg.dismiss() } catch (_: Exception) { }
                if (ok) {
                    if (installErr != null && !act.isFinishing) AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Aggiornamento non riuscito").setMessage(installErr).setPositiveButton("OK", null).show()
                } else {
                    file.delete(); busy = false
                    if (!cancelled) AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Aggiornamento non riuscito").setMessage("$err\n\nRiprova più tardi.")
                        .setPositiveButton("OK", null).show()
                }
            }
        }.apply { isDaemon = true; name = "update-download" }.start()
    }

    /** the APK into an installer session; Android shows its own "update this app?" screen and restarts the game.
     *  Off the main thread (a long file copy); returns the error to show, or null */
    private fun install(act: Activity, file: File): String? {
        return try {
            val pi = act.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(act.packageName)
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                s.openWrite("Venezia.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) }; s.fsync(out) }
                file.delete()                                   // the session holds its own copy now
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val intent = Intent(act, InstallReceiver::class.java).setAction(ACTION)
                s.commit(PendingIntent.getBroadcast(act, id, intent, flags).intentSender)
            }
            null
        } catch (e: Exception) {
            file.delete(); busy = false
            e.message ?: e.javaClass.simpleName
        }
    }

    /** the installer's answers: it needs the user's OK (show its screen), or it failed */
    class InstallReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(confirm)
                }
                PackageInstaller.STATUS_SUCCESS -> busy = false
                else -> {
                    busy = false
                    val m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "errore"
                    android.widget.Toast.makeText(ctx, "Aggiornamento non riuscito: $m", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
