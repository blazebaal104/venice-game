package com.blazebaal.venice.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface

/** The page's OpenGL context, emptied before it is destroyed. Left to the system, a closed page kept its meshes and textures: 100 MB more at every return
 *  to the game (measured by [jobs:pagine]). By then its window is gone, so it is made current without one, or on a dot of its own. */
class CleanContext : GLSurfaceView.EGLContextFactory {
    private var config: EGLConfig? = null
    override fun createContext(egl: EGL10, display: EGLDisplay, config: EGLConfig): EGLContext {
        this.config = config
        return egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, intArrayOf(0x3098 /* EGL_CONTEXT_CLIENT_VERSION */, 3, EGL10.EGL_NONE))
    }
    override fun destroyContext(egl: EGL10, display: EGLDisplay, context: EGLContext) {
        try { empty(egl, display, context) } catch (e: Throwable) { android.util.Log.w("Venice", "context not emptied", e) }
        if (!egl.eglDestroyContext(display, context)) android.util.Log.w("Venice", "eglDestroyContext: ${egl.eglGetError()}")
    }
    private fun empty(egl: EGL10, display: EGLDisplay, context: EGLContext) {
        var dot: EGLSurface = EGL10.EGL_NO_SURFACE
        if (!egl.eglMakeCurrent(display, dot, dot, context)) {
            dot = egl.eglCreatePbufferSurface(display, config, intArrayOf(EGL10.EGL_WIDTH, 1, EGL10.EGL_HEIGHT, 1, EGL10.EGL_NONE)) ?: EGL10.EGL_NO_SURFACE
            if (dot === EGL10.EGL_NO_SURFACE || !egl.eglMakeCurrent(display, dot, dot, context)) { android.util.Log.w("Venice", "context not emptied: ${egl.eglGetError()}"); return }
        }
        try {
            // names are given out from 1 up; one that isn't there is passed over
            val n = IntArray(NAMES) { it + 1 }
            GLES30.glDeleteFramebuffers(n.size, n, 0); GLES30.glDeleteRenderbuffers(n.size, n, 0); GLES30.glDeleteTextures(n.size, n, 0); GLES30.glDeleteBuffers(n.size, n, 0); GLES30.glFinish()
        } finally {
            egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
            if (dot !== EGL10.EGL_NO_SURFACE) egl.eglDestroySurface(display, dot)
        }
    }
    private companion object { const val NAMES = 60_000 }
}
