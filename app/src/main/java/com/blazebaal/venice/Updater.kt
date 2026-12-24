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
    /** the game's screen, for a dialog when the installer answers (a toast cuts the reason off after two lines) */
    private var screen = java.lang.ref.WeakReference<Activity>(null)

    class Remote(val build: Int, val url: String, val size: Long, val notes: String)

    private fun installed(ctx: Context): Int {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    }

    /** at launch: look for a newer build in the background, offer it on the UI thread */
    fun check(act: Activity) {
        screen = java.lang.ref.WeakReference(act)
        // a download from a previous session that never got installed: just space taken
        File(act.cacheDir, "update.apk").delete()
        // an installer session left open by a killed download holds hundreds of MB: let it go
        if (!busy) try { val pi = act.packageManager.packageInstaller; pi.mySessions.forEach { pi.abandonSession(it.sessionId) } } catch (_: Exception) { }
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
        if (r.notes.isNotEmpty()) msg.append("\n\nNovità:\n").append(r.notes.replace("**", "").substringBefore("\n---").trim().take(900))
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

    private const val PAGE = "https://github.com/blazebaal104/venice-game/releases/latest/download/Venezia.apk"

    /** free space where the installer stages the APK (the data partition) */
    private fun freeBytes(act: Context) = try { android.os.StatFs(act.filesDir.path).availableBytes } catch (_: Exception) { Long.MAX_VALUE }

    /** the download goes straight into the installer session (one copy on the phone, not two: a 300 MB APK used to
     *  need 600 MB free before Android even started installing, and the copy froze a Galaxy A15). A dropped
     *  connection resumes where it stopped (HTTP Range, up to 8 tries); if CI replaced the release meanwhile (the old
     *  file is gone), it asks GitHub again and starts over on the new build. Any failure ends in a dialog that says
     *  why in plain words, with a button to download the APK from the browser instead */
    private fun download(act: Activity, r0: Remote) {
        // the APK, then Android unpacks it next to the installed game: about 2.3x its size, with some margin
        val need = r0.size * 23 / 10 + (80L shl 20)
        val free = freeBytes(act)
        if (free < need) {
            fail(act, "Spazio insufficiente sul telefono: servono circa ${need shr 20} MB liberi, ora ce ne sono ${free shr 20}.\n\nLibera un po' di spazio (foto, video, app che non usi) e riprova.", "space", r0)
            return
        }
        busy = true
        val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val label = TextView(act).apply { setPadding(0, 18, 0, 0) }
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(56, 32, 56, 8); addView(bar); addView(label) }
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val dlg = AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Scarico la build ${r0.build}")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Annulla") { _, _ -> cancelled.set(true) }
            .show()
        val ui = Handler(Looper.getMainLooper())
        Thread {
            val pi = act.packageManager.packageInstaller
            var r = r0
            var sid = -1
            var err: String? = null; var code = "net"
            fun newSession(): Int {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(act.packageName)
                params.setSize(r.size)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                return pi.createSession(params)
            }
            try {
                sid = newSession()
                var got = 0L; var tries = 0; var lastUi = 0L
                while (!cancelled.get() && got < r.size) {
                    try {
                        val c = URL(r.url).openConnection() as HttpURLConnection
                        c.connectTimeout = 15000; c.readTimeout = 45000; c.instanceFollowRedirects = true
                        if (got > 0) c.setRequestProperty("Range", "bytes=$got-")
                        val rc = c.responseCode
                        if (rc == 404 || rc == 410) {
                            // a new build replaced this one while we were downloading: take the new one
                            c.disconnect()
                            if (++tries > 8) throw java.io.IOException("il file non c'è più su GitHub")
                            Thread.sleep(3000)                       // CI deletes, then uploads: give it a moment
                            val nr = fetch() ?: continue
                            pi.abandonSession(sid); r = nr; got = 0; sid = newSession()
                            val b = r.build
                            ui.post { dlg.setTitle("Scarico la build $b") }
                            continue
                        }
                        if (rc !in 200..299) throw java.io.IOException("risposta del server $rc")
                        if (got > 0 && rc != 206) got = 0          // the server ignored the range: from the start
                        pi.openSession(sid).use { s ->
                            s.openWrite("Venezia.apk", got, r.size - got).use { out ->
                                c.inputStream.use { inp ->
                                    val buf = ByteArray(1 shl 16)
                                    while (!cancelled.get()) {
                                        val n = inp.read(buf); if (n < 0) break
                                        out.write(buf, 0, n); got += n
                                        val now = System.currentTimeMillis()
                                        if (now - lastUi > 150) {
                                            lastUi = now
                                            val p = (got * 1000 / r.size).toInt(); val g = got; val t = r.size
                                            ui.post { bar.progress = p; label.text = "${g shr 20} / ${t shr 20} MB" }
                                        }
                                    }
                                }
                                s.fsync(out)
                            }
                        }
                        c.disconnect()
                        if (got < r.size && !cancelled.get()) throw java.io.IOException("connessione interrotta")
                    } catch (e: java.io.IOException) {
                        if (cancelled.get()) break
                        val m = e.message ?: ""
                        if (m.contains("ENOSPC") || m.contains("space", true) || m.contains("allocate", true)) { code = "space"; throw e }
                        if (++tries > 8) throw e
                        val g = got; val t = r.size
                        ui.post { label.text = "Connessione persa, riprendo… (${g shr 20} / ${t shr 20} MB)" }
                        Thread.sleep(1500L * tries)
                    }
                }
                if (cancelled.get()) { pi.abandonSession(sid); sid = -1 }
                else {
                    ui.post { label.text = "Installo…" }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val intent = Intent(act, InstallReceiver::class.java).setAction(ACTION)
                    val id = sid
                    pi.openSession(id).use { it.commit(PendingIntent.getBroadcast(act, id, intent, flags).intentSender) }
                    sid = -1
                }
            } catch (e: Exception) {
                err = e.message ?: e.javaClass.simpleName
                if (code != "space" && e !is java.io.IOException) code = "session"
                try { if (sid >= 0) pi.abandonSession(sid) } catch (_: Exception) { }
            }
            val failed = err; val kind = code; val rr = r
            ui.post {
                try { dlg.dismiss() } catch (_: Exception) { }
                if (cancelled.get() || failed == null) { if (cancelled.get()) busy = false; return@post }
                busy = false
                val msg = when (kind) {
                    "space" -> "Spazio insufficiente sul telefono. Libera qualche centinaio di MB e riprova."
                    "net" -> "Il download si è interrotto più volte ($failed). Prova con il Wi-Fi."
                    else -> "Android non ha accettato l'aggiornamento ($failed)."
                }
                fail(act, msg, kind, rr)
            }
        }.apply { isDaemon = true; name = "update-download" }.start()
    }

    /** the failure, said plainly, plus the way out that always works: the APK from the browser */
    private fun fail(act: Activity, msg: String, code: String, r: Remote) {
        report(act, "update failed: $code", "build ${r.build}, ${r.size shr 20} MB, free ${freeBytes(act) shr 20} MB\n$msg")
        if (act.isFinishing) return
        AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Aggiornamento non riuscito")
            .setMessage("$msg\n\nIn alternativa puoi scaricarlo dal browser e aprire il file: i salvataggi restano.")
            .setPositiveButton("Scarica dal browser") { _, _ -> try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAGE))) } catch (_: Exception) { } }
            .setNegativeButton("OK", null)
            .show()
    }

    /** the phone itself refused (Samsung's Auto Blocker): what it is, where to turn it off, and to turn it back on */
    private fun blocked(ctx: Context) {
        val act = screen.get()
        if (act == null || act.isFinishing || act.isDestroyed) {
            android.widget.Toast.makeText(ctx, "Aggiornamento bloccato dal Blocco automatico di Samsung", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Bloccato dal telefono")
            .setMessage("Il Blocco automatico di Samsung non lascia installare gli aggiornamenti del gioco.\n\n1. Impostazioni > Sicurezza e privacy > Blocco automatico: disattivalo.\n2. Riapri il gioco e tocca Aggiorna.\n3. Finito l'aggiornamento puoi riattivarlo.\n\nI salvataggi restano.")
            .setPositiveButton("Apri impostazioni") { _, _ -> try { act.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } catch (_: Exception) { } }
            .setNegativeButton("OK", null)
            .show()
    }

    /** an update that failed goes to the reports like a crash (same consent as crashes) */
    private fun report(ctx: Context, title: String, body: String) {
        try { Reports.log(ctx, Reports.base(ctx, "update").put("title", title).put("body", body)) } catch (_: Exception) { }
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
                    val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    val m = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "errore"
                    // Samsung's Auto Blocker refuses after the player's OK: "INSTALL_FAILED_ABORTED: Self update is
                    // blocked by unknown source package", with a status that is not always STATUS_FAILURE_BLOCKED
                    val blocker = m.contains("self update", true) || (st == PackageInstaller.STATUS_FAILURE_BLOCKED && Build.MANUFACTURER.equals("samsung", true))
                    if (st == PackageInstaller.STATUS_FAILURE_ABORTED && !blocker) return   // the player said no on Android's screen
                    if (blocker) {
                        try { Reports.log(ctx, Reports.base(ctx, "update").put("title", "update failed: auto blocker $st").put("body", m)) } catch (_: Exception) { }
                        blocked(ctx)
                        return
                    }
                    val why = when (st) {
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "spazio insufficiente sul telefono"
                        PackageInstaller.STATUS_FAILURE_BLOCKED -> "bloccato dal telefono (su Samsung: Impostazioni > Sicurezza > Blocco automatico, disattivalo)"
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> "il gioco installato è firmato diversamente: disinstallalo e scarica l'APK dal browser"
                        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "non compatibile con questo telefono"
                        else -> m
                    }
                    try { Reports.log(ctx, Reports.base(ctx, "update").put("title", "update failed: install $st").put("body", m)) } catch (_: Exception) { }
                    android.widget.Toast.makeText(ctx, "Aggiornamento non riuscito: $why", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
