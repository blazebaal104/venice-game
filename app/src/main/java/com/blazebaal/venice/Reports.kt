// What went wrong on somebody's phone, sent home - only if they say yes. A crash is written to a file as it happens;
// the next launch asks (once: always / this time / never, changeable in the settings) and posts it to the reports
// server (tools/reports/worker.js). Android 11+ also tells us about the deaths no handler sees: graphics driver
// crashes, freezes, the system killing the game for memory. Sent: the error, the phone model, Android version, GPU,
// game build and graphics mode. Nothing about the player.
package com.blazebaal.venice

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.blazebaal.venice.ui.GameState
import com.blazebaal.venice.ui.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Reports {
    private const val SERVER = "https://venice-reports.perlospam696.workers.dev/report"
    /** GL_RENDERER, once the surface exists (kept between launches: a crash at start-up has it too) */
    @Volatile var gpu = ""

    private fun dir(ctx: Context) = File(ctx.filesDir, "reports").apply { mkdirs() }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reports", Context.MODE_PRIVATE)
    /** has the player answered the one-time question about the performance test? */
    fun invited(ctx: Context) = prefs(ctx).getBoolean("invited", false)
    fun setInvited(ctx: Context) { prefs(ctx).edit().putBoolean("invited", true).apply() }
    fun setGpu(ctx: Context, name: String) { gpu = name; prefs(ctx).edit().putString("gpu", name).apply() }

    /** when it happened, on the phone's own clock (the server only knows when the report reached it): "2026-12-25 18:40" */
    fun stamp(ms: Long): String = if (ms < 1_600_000_000_000L) "date unknown" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(ms))

    fun base(ctx: Context, kind: String): JSONObject {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val mi = ActivityManager.MemoryInfo(); (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(mi)
        return JSONObject().put("kind", kind).put("at", System.currentTimeMillis())
            .put("build", if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode)
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}").put("android", Build.VERSION.SDK_INT)
            .put("gpu", gpu.ifEmpty { prefs(ctx).getString("gpu", "") }).put("ramMb", mi.totalMem / 1048576)
            .put("mode", if (Settings.simple) "simple" else "real")
            .put("soc",if(Build.VERSION.SDK_INT>=31) Build.SOC_MODEL else "")
    }

    /** first thing in onCreate: from here on a crash leaves a file behind */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val lastCrash = File(app.filesDir, "last_crash.txt")
        if (lastCrash.exists()) { GameState.lastCrash = try { lastCrash.readText().take(400) } catch (_: Exception) { "" }; lastCrash.delete() }
        if (installed) return
        installed = true
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val rt = Runtime.getRuntime()
                val mem = "heap ${(rt.totalMemory() - rt.freeMemory()) / 1048576}/${rt.maxMemory() / 1048576} MB"
                val frames = e.stackTrace.take(4).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
                lastCrash.writeText("${e.javaClass.simpleName}: ${e.message ?: ""} · thread ${t.name} · $mem · $frames")
                // Android wraps what goes wrong at start-up in its own exception: name the report after the real one
                val root = generateSequence(e) { it.cause }.take(10).last()
                val where = root.stackTrace.firstOrNull { it.className.startsWith("com.blazebaal") } ?: root.stackTrace.firstOrNull()
                val j = base(app, "crash").put("title", "${root.javaClass.simpleName} at ${where?.fileName}:${where?.lineNumber}")
                    .put("body", "${stamp(System.currentTimeMillis())} · thread ${t.name} · $mem · boot ${GameState.bootStage}\n" + e.stackTraceToString().take(6000))
                save(app, j)
            } catch (_: Throwable) { }
            prev?.uncaughtException(t, e)
        }
    }
    private var installed = false
    /** a problem worth reporting that isn't a crash (a failed update): kept and sent like a crash */
    fun log(ctx: Context, j: JSONObject) { save(ctx.applicationContext, j); if (Settings.reports == 1) sendFiles(ctx) }
    private fun save(ctx: Context, j: JSONObject) {
        val d = dir(ctx); if ((d.listFiles()?.size ?: 0) >= 5) return
        File(d, "${System.currentTimeMillis()}-${j.optString("kind")}.json").writeText(j.toString())
    }

    /** deaths Android recorded since the last launch that the handler above can't see */
    private fun collectExits(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val seen = prefs(ctx).getLong("exitSeen", -1L); var newest = seen
        // what was using the memory shortly before (MemTrack's last snapshot of the previous run)
        val mem = MemTrack.saved() + "\n" + com.blazebaal.venice.render.BootLog.before(ctx)
        for (x in am.getHistoricalProcessExitReasons(null, 0, 5)) {
            newest = maxOf(newest, x.timestamp)
            // the first launch with this code: what happened before it is an older build's business
            if (seen < 0 || x.timestamp <= seen) continue
            val foreground = x.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            val title = when (x.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                ApplicationExitInfo.REASON_ANR -> "frozen (ANR)"
                ApplicationExitInfo.REASON_LOW_MEMORY -> if (foreground) "killed: out of memory" else continue
                else -> continue
            }
            if (x.reason == ApplicationExitInfo.REASON_LOW_MEMORY) lighter(ctx)
            // a freeze comes with every thread's stack: the main thread's, and the drawing thread's it was waiting for
            val trace = if (x.reason != ApplicationExitInfo.REASON_ANR) "" else try {
                x.traceInputStream?.bufferedReader()?.useLines { l -> val all = l.toList(); fun of(n: String, k: Int) = all.dropWhile { !it.startsWith("\"" + n) }.take(k).filter { !it.startsWith("  | ") }.joinToString("\n")
                    of("main\"", 30) + "\n\n" + of("GLThread", 40) } ?: ""
            } catch (_: Exception) { "" }
            save(ctx, base(ctx, "exit").put("title", title).put("body", "${stamp(x.timestamp)} · ${x.description ?: ""} · pss ${x.pss / 1024} MB · status ${x.status}\n$mem\n$trace".take(6000)))
        }
        prefs(ctx).edit().putLong("exitSeen", maxOf(newest, 0L)).apply()
    }

    /** Android closed the game while it was being played, for want of memory: on a phone with little of it the look goes back to the one it can hold,
     *  and the player is told (a Galaxy A15 played on in Realistica at 10 fps, and was closed again and again) */
    private fun lighter(ctx: Context) {
        val mi = ActivityManager.MemoryInfo(); (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(mi)
        if (!Settings.lighter(mi.totalMem / 1048576)) return
        Settings.save(ctx); android.widget.Toast.makeText(ctx, "Al telefono mancava la memoria: grafica su Semplice. Si cambia in Impostazioni.", android.widget.Toast.LENGTH_LONG).show()
    }

    /** at launch: anything to report? ask the first time, then do what the player chose */
    fun check(act: Activity) {
        try { collectExits(act) } catch (_: Exception) { }
        val files = dir(act).listFiles()?.sorted().orEmpty()
        if (files.isEmpty()) return
        when (Settings.reports) {
            1 -> sendFiles(act)
            2 -> files.forEach { it.delete() }
            else -> AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("L'ultima volta il gioco si è chiuso male")
                .setMessage("Vuoi inviare l'errore a chi fa il gioco, così può correggerlo?\n\nSi inviano solo l'errore, il modello del telefono, la versione di Android e quella del gioco. Niente dati personali.")
                .setPositiveButton("Invia sempre") { _, _ -> Settings.reports = 1; Settings.save(act); sendFiles(act) }
                .setNeutralButton("Solo stavolta") { _, _ -> sendFiles(act) }
                .setNegativeButton("Mai") { _, _ -> Settings.reports = 2; Settings.save(act); files.forEach { it.delete() } }
                .show()
        }
    }
    private fun sendFiles(ctx: Context) {
        val app = ctx.applicationContext
        Thread {
            // not delivered (no network, server down): the file stays for the next launch
            for (f in dir(app).listFiles()?.sorted().orEmpty()) try { if (post(f.readText())) f.delete() } catch (_: Exception) { }
        }.apply { isDaemon = true; name = "reports" }.start()
    }

    /** true when the server has dealt with it (stored, or refused for good) */
    private fun post(json: String, discardInvalid:Boolean = true): Boolean {
        val c = URL(SERVER).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000; c.readTimeout = 10000; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("content-type", "application/json")
            c.outputStream.use { it.write(json.toByteArray()) }
            val status=c.responseCode
            return status in 200..299 || discardInvalid && (status==400 || status==413)
        } finally { c.disconnect() }
    }
    /** one report now, in the background; `done` on that thread */
    fun send(j: JSONObject, done: (Boolean) -> Unit) {
        Thread { done(try { post(j.toString(),discardInvalid=false) } catch (_: Exception) { false }) }.apply { isDaemon = true; name = "report" }.start()
    }
}
