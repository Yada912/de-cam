package io.github.yada912.decam.engine.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface

/** One GL context, with as many window surfaces as there are consumers. Use from one thread only. */
internal class EglCore {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val idle: EGLSurface

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL did not start" }
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL_RECORDABLE_ANDROID, 1, // Without this some encoders reject the surface.
            EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, found, 0, 1, count, 0) && count[0] > 0) { "No recordable EGL config" }
        config = found[0]!!
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "OpenGL ES 3 is not available" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeIdleCurrent()
    }

    fun createWindow(surface: Surface): EGLSurface {
        val window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != null && window != EGL14.EGL_NO_SURFACE) { "Surface refused: 0x${EGL14.eglGetError().toString(16)}" }
        return window
    }

    fun makeCurrent(surface: EGLSurface): Boolean = EGL14.eglMakeCurrent(display, surface, surface, context)

    fun makeIdleCurrent() {
        EGL14.eglMakeCurrent(display, idle, idle, context)
    }

    /** With an interval of 0 a slow display cannot hold back the encoder on the same thread. */
    fun dontWaitForVsync() {
        EGL14.eglSwapInterval(display, 0)
    }

    fun setPresentationTime(surface: EGLSurface, ns: Long) {
        EGLExt.eglPresentationTimeANDROID(display, surface, ns)
    }

    fun swap(surface: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, surface)

    fun width(surface: EGLSurface) = query(surface, EGL14.EGL_WIDTH)

    fun height(surface: EGLSurface) = query(surface, EGL14.EGL_HEIGHT)

    private fun query(surface: EGLSurface, what: Int): Int = IntArray(1).also { EGL14.eglQuerySurface(display, surface, what, it, 0) }[0]

    fun destroy(surface: EGLSurface) {
        makeIdleCurrent()
        EGL14.eglDestroySurface(display, surface)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        // The display is shared with Compose's own renderer, so eglTerminate would break the UI.
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
