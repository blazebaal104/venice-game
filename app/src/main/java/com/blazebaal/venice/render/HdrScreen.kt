// The HDR screen (Realistica, switch in Grafica, off by default): the game's window with half-float pixels in extended
// sRGB. Up to 1 everything is the picture as it always was; above 1 is brighter than white, for the sun, its path on the
// water, lamps and fireworks (hdrBoost in Shaders). Only on Android 15+ with a screen that says how much brighter than
// white it can go right now; anywhere else, or if the window can't be made, the ordinary window.
package com.blazebaal.venice.render

import android.app.Activity
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.util.Log
import com.blazebaal.venice.ui.Settings
import javax.microedition.khronos.egl.*

object HdrScreen {
    /** this phone has a screen for it */ @Volatile var can = false; private set
    /** the switch as it was when this page was made (a window can't change its pixels while it lives) */ @Volatile var asked = false; private set
    /** the window on the screen is the HDR one */ @Volatile var live = false; private set
    /** it was switched on and the game closed before showing a picture: switched off again */ @Volatile var failed = false; private set
    /** how many times brighter than white the brightest things may be right now: 1 = no HDR */ @Volatile var peak = 1f; private set
    private const val MOST = 4f; private const val KEY = "hdrTry"
    /** tools/selftest: an emulator has no HDR screen, but the window and the brighter picture can still be tried there (--ez hdr_force true) */ @Volatile var forced = false; private set
    private var told = 0f; private var trusted = false

    /** before the GL view gets its window. True: use [Chooser] and [Windows] */
    fun prepare(a: Activity): Boolean {
        live = false; peak = 1f; told = 0f; trusted = false
        can = Build.VERSION.SDK_INT >= 35 && try { a.resources.configuration.isScreenHdr && a.display?.isHdrSdrRatioAvailable == true } catch (_: Throwable) { false }
        forced = a.intent?.getBooleanExtra("hdr_force", false) == true; if (forced) can = true
        val p = a.getSharedPreferences("reports", Context.MODE_PRIVATE)
        if (p.getBoolean(KEY, false)) { failed = true; Settings.hdrScreen = false; Settings.save(a); p.edit().remove(KEY).commit() }
        asked = (Settings.hdrScreen || forced) && can
        // written at once: if the graphics driver takes the whole game down, the next start knows why
        if (asked) p.edit().putBoolean(KEY, true).commit()
        return asked
    }
    /** pictures have been shown (or the player left): it works here */
    fun trust(c: Context) { if (!asked || trusted) return; trusted = true; c.getSharedPreferences("reports", Context.MODE_PRIVATE).edit().remove(KEY).apply() }

    /** from the page's own clock, 20 times a second. [want]: the city is on the screen, in Realistica */
    fun tick(a: Activity, v: GLSurfaceView, want: Boolean) {
        if (forced) { peak = if (live && want) 3f else 1f; return }
        if (!live || Build.VERSION.SDK_INT < 35) { peak = 1f; return }
        try {
            val h = if (want) MOST else 1f
            if (h != told) { v.setDesiredHdrHeadroom(h); told = h }
            // the phone decides, by its brightness, the light in the room, the battery and the heat
            val now = if (want) (a.display?.hdrSdrRatio ?: 1f).let { if (it.isFinite()) it.coerceIn(1f, MOST) else 1f } else 1f
            peak += (now - peak) * 0.3f; if (peak < 1.01f && now <= 1f) peak = 1f
        } catch (e: Throwable) { Log.w("Venice", "hdr headroom", e); peak = 1f; live = false }
    }

    object Chooser : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val ext = egl.eglQueryString(display, EGL10.EGL_EXTENSIONS) ?: ""
            if ("EGL_EXT_pixel_format_float" in ext && ext.split(' ').any { it == "EGL_EXT_gl_colorspace_scrgb" })
                // (the city has its own depth: the window only gets the finished picture)
                for (depth in intArrayOf(24, 16, 0)) pick(egl, display, 16, intArrayOf(0x3339 /* EGL_COLOR_COMPONENT_TYPE_EXT */, 0x333B /* FLOAT */), depth)?.let { live = true; Log.i("Venice", "HDR window: chosen"); return it }
            Log.w("Venice", "no HDR window here"); live = false
            return pick(egl, display, 8, intArrayOf()) ?: throw IllegalArgumentException("no EGL config")
        }
        private fun pick(egl: EGL10, d: EGLDisplay, bits: Int, more: IntArray, depth: Int = 24): EGLConfig? {
            val want = intArrayOf(EGL10.EGL_RED_SIZE, bits, EGL10.EGL_GREEN_SIZE, bits, EGL10.EGL_BLUE_SIZE, bits, EGL10.EGL_ALPHA_SIZE, bits, EGL10.EGL_DEPTH_SIZE, depth,
                EGL10.EGL_STENCIL_SIZE, 0, EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT, 0x3040 /* EGL_RENDERABLE_TYPE */, 0x40 /* ES3 */) + more + intArrayOf(EGL10.EGL_NONE)
            val n = IntArray(1); if (!egl.eglChooseConfig(d, want, null, 0, n) || n[0] <= 0) return null
            val all = arrayOfNulls<EGLConfig>(n[0]); if (!egl.eglChooseConfig(d, want, all, all.size, n)) return null
            val v = IntArray(1); fun of(c: EGLConfig, k: Int) = if (egl.eglGetConfigAttrib(d, c, k, v)) v[0] else 0
            // exactly these sizes ("at least" is what the call promises), and no smoothing nobody asked for
            return all.filterNotNull().filter { of(it, EGL10.EGL_RED_SIZE) == bits && of(it, EGL10.EGL_ALPHA_SIZE) == bits && of(it, EGL10.EGL_SAMPLES) == 0 }.minByOrNull { of(it, EGL10.EGL_STENCIL_SIZE) }
        }
    }
    object Windows : GLSurfaceView.EGLWindowSurfaceFactory {
        override fun createWindowSurface(egl: EGL10, display: EGLDisplay, config: EGLConfig, window: Any): EGLSurface? {
            try {
                if (live) {
                    val s = egl.eglCreateWindowSurface(display, config, window, intArrayOf(0x309D /* EGL_GL_COLORSPACE */, 0x3351 /* SCRGB (extended, gamma) */, EGL10.EGL_NONE))
                    if (s != null && s !== EGL10.EGL_NO_SURFACE) { Log.i("Venice", "HDR window: made"); return s }
                    Log.w("Venice", "HDR window refused: ${egl.eglGetError()}"); live = false
                }
                return egl.eglCreateWindowSurface(display, config, window, null)
            } catch (e: IllegalArgumentException) { Log.e("Venice", "eglCreateWindowSurface", e); return null }     // (the surface went while the app was leaving, as GLSurfaceView itself does)
        }
        override fun destroySurface(egl: EGL10, display: EGLDisplay, surface: EGLSurface) { egl.eglDestroySurface(display, surface) }
    }
}
