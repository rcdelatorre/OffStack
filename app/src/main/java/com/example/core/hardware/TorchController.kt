package com.example.core.hardware

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager

/**
 * Controls the rear camera LED flash unit via [CameraManager.setTorchMode]
 * without requiring the runtime `CAMERA` permission on Android 6.0+.
 */
class TorchController(context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private val torchCameraId: String? = runCatching {
        cameraManager?.cameraIdList?.firstOrNull { id ->
            val characteristics = cameraManager.getCameraCharacteristics(id)
            val hasFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val lensFacing = characteristics.get(CameraCharacteristics.LENS_FACING)
            hasFlash && lensFacing == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    /** True if the current device exposes a controllable rear LED flash. */
    val isAvailable: Boolean get() = torchCameraId != null

    /** Switches the hardware LED torch on or off, ignoring transient camera locks. */
    fun setEnabled(enabled: Boolean) {
        val id = torchCameraId ?: return
        runCatching {
            cameraManager?.setTorchMode(id, enabled)
        }
    }
}
