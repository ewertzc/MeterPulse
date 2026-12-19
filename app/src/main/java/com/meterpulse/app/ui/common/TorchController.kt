package com.meterpulse.app.ui.common

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Lifecycle-safe wrapper around Android's native [CameraManager.setTorchMode] (zero extra permissions).
 *
 * Guardrails:
 * - Automatically hides itself (`isAvailable = false`) on devices without a camera flash.
 * - Turns off the torch on `ON_STOP` and `onDispose` whenever enabled by the app so the LED never
 *   stays stuck on or blocks CameraX OCR.
 * - Silently catches `CameraAccessException` / `SecurityException` / `IllegalArgumentException`.
 */
@Stable
class TorchControllerState internal constructor(
    val isAvailable: Boolean,
    private val getIsTorchOn: () -> Boolean,
    val toggle: () -> Unit,
    val turnOff: () -> Unit,
) {
    val isTorchOn: Boolean
        get() = getIsTorchOn()
}

@Composable
fun rememberTorchController(): TorchControllerState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val cameraManager = remember(context) {
        runCatching {
            context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        }.getOrNull()
    }
    val torchCameraId = remember(cameraManager) {
        findTorchCameraId(cameraManager)
    }

    var isTorchOn by remember(torchCameraId) { mutableStateOf(false) }
    var enabledByApp by remember(torchCameraId) { mutableStateOf(false) }

    fun setTorchSafely(enabled: Boolean) {
        val manager = cameraManager ?: return
        val id = torchCameraId ?: return
        runCatching {
            manager.setTorchMode(id, enabled)
            isTorchOn = enabled
            enabledByApp = enabled
        }.onFailure {
            if (!enabled) {
                isTorchOn = false
                enabledByApp = false
            }
        }
    }

    fun turnOffIfActive() {
        if (enabledByApp || isTorchOn) {
            setTorchSafely(false)
        }
    }

    // Sync torch state with external changes & ensure clean teardown on dispose
    DisposableEffect(cameraManager, torchCameraId) {
        val manager = cameraManager
        val id = torchCameraId
        if (manager == null || id == null) {
            onDispose {}
        } else {
            val callback = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == id) {
                        isTorchOn = enabled
                        if (!enabled) {
                            enabledByApp = false
                        }
                    }
                }

                override fun onTorchModeUnavailable(cameraId: String) {
                    if (cameraId == id) {
                        isTorchOn = false
                        enabledByApp = false
                    }
                }
            }
            val mainHandler = Handler(Looper.getMainLooper())
            runCatching { manager.registerTorchCallback(callback, mainHandler) }
            onDispose {
                turnOffIfActive()
                runCatching { manager.unregisterTorchCallback(callback) }
            }
        }
    }

    // Always release the flash on ON_STOP so backgrounding the app never leaves the LED stuck on
    DisposableEffect(lifecycleOwner, cameraManager, torchCameraId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                turnOffIfActive()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return remember(torchCameraId) {
        TorchControllerState(
            isAvailable = torchCameraId != null,
            getIsTorchOn = { isTorchOn },
            toggle = { setTorchSafely(!isTorchOn) },
            turnOff = { turnOffIfActive() },
        )
    }
}

private fun findTorchCameraId(manager: CameraManager?): String? {
    if (manager == null) return null
    return runCatching {
        val ids = manager.cameraIdList
        var fallbackId: String? = null
        for (id in ids) {
            val chars = manager.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (!hasFlash) continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                return@runCatching id
            }
            if (fallbackId == null) {
                fallbackId = id
            }
        }
        fallbackId
    }.getOrNull()
}
