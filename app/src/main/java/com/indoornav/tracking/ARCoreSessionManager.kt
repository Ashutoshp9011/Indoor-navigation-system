package com.indoornav.tracking

import android.app.Activity
import android.util.Log
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import com.indoornav.data.Pose as AppPose
import kotlin.math.atan2

/**
 * Manages the raw ARCore Session lifecycle and extracts 6DoF Camera Poses.
 * Decoupled from mapping logic and UI.
 */
class ARCoreSessionManager(private val activity: Activity) {

    var session: Session? = null
        private set

    private var installRequested = false

    sealed class TrackingResult {
        data class Tracking(val pose: AppPose) : TrackingResult()
        data class Paused(val reason: String, val userMessage: String) : TrackingResult()
        data class Stopped(val reason: String) : TrackingResult()
        data class SessionError(val message: String) : TrackingResult()
    }

    /** Returns true if a usable ARCore session exists. */
    fun tryCreateSession(): Boolean {
        if (session != null) return true
        return try {
            when (ArCoreApk.getInstance().requestInstall(activity, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    false
                }
                ArCoreApk.InstallStatus.INSTALLED -> {
                    session = Session(activity).apply {
                        val config = Config(this).apply {
                            focusMode = Config.FocusMode.AUTO
                            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                            // 6DoF camera tracking only; disable plane finding for performance & battery efficiency
                            planeFindingMode = Config.PlaneFindingMode.DISABLED
                            lightEstimationMode = Config.LightEstimationMode.AMBIENT_INTENSITY
                        }
                        configure(config)
                    }
                    true
                }
            }
        } catch (e: UnavailableUserDeclinedInstallationException) {
            Log.e(TAG, "User declined ARCore install", e)
            false
        } catch (e: UnavailableDeviceNotCompatibleException) {
            Log.e(TAG, "Device not ARCore compatible", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create AR session", e)
            false
        }
    }

    fun resume() {
        val s = session ?: return
        try {
            s.resume()
        } catch (e: CameraNotAvailableException) {
            Log.e(TAG, "Camera not available on resume", e)
            session = null
        }
    }

    fun pause() {
        session?.pause()
    }

    fun close() {
        session?.close()
        session = null
    }

    fun setCameraTextureName(textureId: Int) {
        session?.setCameraTextureName(textureId)
    }

    /** Advances ARCore by one frame. Returns null if no frame is available. */
    fun updateFrame(): Frame? {
        val s = session ?: return null
        return try {
            s.update()
        } catch (e: CameraNotAvailableException) {
            Log.e(TAG, "Camera not available during update", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "ARCore update failed", e)
            null
        }
    }

    fun extractPose(frame: Frame): TrackingResult {
        val camera = frame.camera
        return when (camera.trackingState) {
            TrackingState.TRACKING -> {
                val pose = camera.pose
                val t = FloatArray(3)
                pose.getTranslation(t, 0)
                val yaw = quaternionToYaw(pose.qx(), pose.qy(), pose.qz(), pose.qw())
                TrackingResult.Tracking(
                    AppPose(
                        x = t[0],
                        y = t[1],
                        z = t[2],
                        yaw = yaw,
                        qx = pose.qx(),
                        qy = pose.qy(),
                        qz = pose.qz(),
                        qw = pose.qw()
                    )
                )
            }
            TrackingState.PAUSED -> {
                val failureReason = camera.trackingFailureReason
                val userMessage = when (failureReason) {
                    TrackingFailureReason.INSUFFICIENT_LIGHT ->
                        "Low light detected. Move to a better lit area."
                    TrackingFailureReason.EXCESSIVE_MOTION ->
                        "Moving too fast. Move phone slowly."
                    TrackingFailureReason.INSUFFICIENT_FEATURES ->
                        "Insufficient visual features. Avoid blank walls."
                    else ->
                        "Tracking paused. Move the phone slowly so ARCore can understand the environment."
                }
                TrackingResult.Paused(reason = failureReason.name, userMessage = userMessage)
            }
            TrackingState.STOPPED -> TrackingResult.Stopped("STOPPED")
            else -> TrackingResult.Paused("UNKNOWN", "Tracking paused. Move the phone slowly so ARCore can understand the environment.")
        }
    }

    private fun quaternionToYaw(qx: Float, qy: Float, qz: Float, qw: Float): Float {
        val sinYawCosPitch = 2f * (qw * qy + qz * qx)
        val cosYawCosPitch = 1f - 2f * (qy * qy + qx * qx)
        return atan2(sinYawCosPitch, cosYawCosPitch)
    }

    companion object {
        private const val TAG = "ARCoreSessionManager"
    }
}
