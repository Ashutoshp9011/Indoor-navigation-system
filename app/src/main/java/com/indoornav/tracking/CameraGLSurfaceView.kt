package com.indoornav.tracking

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import com.google.ar.core.Frame
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Displays the live ARCore camera feed. Also drives PoseTracker.onFrame()
 * once per draw tick — ARCore requires exactly one session.update() per
 * frame, so tracking and rendering ride the same clock.
 *
 * poseTracker.onFrame() returns null on ordinary, brief hiccups (most
 * commonly a CameraNotAvailableException in the ~100-500ms right after
 * session.resume(), before the camera hardware has actually finished
 * opening — this fires on every activity resume, screen rotation, or
 * permission-dialog round trip). The background renderer still has a
 * perfectly good camera image sitting in its texture from the last
 * successful frame, so on a null frame we just redraw that instead of
 * clearing to black — clearing every null tick is what caused the
 * blinking. We only actually clear if we've never drawn anything yet,
 * or if failures persist long enough to call it a genuine loss rather
 * than a hiccup.
 */
class CameraGLSurfaceView(
    context: Context,
    private val poseTracker: PoseTracker
) : GLSurfaceView(context) {

    private val backgroundRenderer = BackgroundRenderer()
    private var lastGoodFrame: Frame? = null
    private var consecutiveFailures = 0

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true

        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                backgroundRenderer.createOnGlThread()
                poseTracker.setCameraTextureName(backgroundRenderer.textureId)
                lastGoodFrame = null
                consecutiveFailures = 0
            }

            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                GLES20.glViewport(0, 0, width, height)
            }

            override fun onDrawFrame(gl: GL10?) {
                val frame = poseTracker.onFrame()

                if (frame != null) {
                    consecutiveFailures = 0
                    lastGoodFrame = frame
                    // The quad covers the full viewport every draw, so there's
                    // nothing to gain from clearing first on the normal path.
                    backgroundRenderer.draw(frame)
                    return
                }

                consecutiveFailures++
                val fallback = lastGoodFrame
                if (fallback != null && consecutiveFailures < MAX_CONSECUTIVE_FAILURES) {
                    // Transient hiccup: the camera texture still holds the last
                    // real image, so just redraw it rather than flashing black.
                    backgroundRenderer.draw(fallback)
                } else {
                    // Never had a frame yet, or failures have gone on long enough
                    // that this is a genuine loss, not a hiccup.
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
                }
            }
        })

        renderMode = RENDERMODE_CONTINUOUSLY
    }

    companion object {
        // ~1 second of continuous failures at 60fps before we treat it as a
        // real loss instead of the normal post-resume camera-opening hiccup.
        private const val MAX_CONSECUTIVE_FAILURES = 60
    }
}
