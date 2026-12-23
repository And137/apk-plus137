/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.meshtastic.feature.map.hud

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetHigh
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.CoreGraphics.CGRectZero
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import platform.QuartzCore.CATransaction
import platform.QuartzCore.kCATransactionDisableActions
import platform.UIKit.UIView
import platform.UIKit.UIWindowScene
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** Any sensor width works: the intrinsics only need the focal length in the same unit as the sensor. */
private const val NOMINAL_SENSOR_MM = 36f

/** Half the field of view in radians is fov * PI / 360. */
private const val FULL_TURN_DEG = 360.0

/**
 * The back camera through AVFoundation, filling the view and cropping the overflow as CameraIntrinsics.focalPx expects.
 * The intrinsics come from the active format's horizontal field of view. Stills come from a photo output on the same
 * session ([IosHudStill]).
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun HudCameraPreview(
    onIntrinsics: (CameraIntrinsics?) -> Unit,
    onAvailable: (Boolean) -> Unit,
    onStill: (HudStill?) -> Unit,
    modifier: Modifier,
) {
    val currentOnIntrinsics by rememberUpdatedState(onIntrinsics)
    val currentOnAvailable by rememberUpdatedState(onAvailable)
    val currentOnStill by rememberUpdatedState(onStill)
    val session = remember { AVCaptureSession().apply { sessionPreset = AVCaptureSessionPresetHigh } }
    val previewLayer = remember {
        AVCaptureVideoPreviewLayer(session = session).apply { videoGravity = AVLayerVideoGravityResizeAspectFill }
    }

    val photoOutput = remember { AVCapturePhotoOutput() }

    DisposableEffect(session) {
        currentOnStill(null)
        val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
        val input = device?.let { AVCaptureDeviceInput.deviceInputWithDevice(it, error = null) }
        if (device == null || input == null || !session.canAddInput(input)) {
            Logger.w { "Mesh view: no back camera input" }
            currentOnAvailable(false)
        } else {
            session.beginConfiguration()
            session.addInput(input)
            val canPhoto = session.canAddOutput(photoOutput)
            if (canPhoto) session.addOutput(photoOutput)
            session.commitConfiguration()
            currentOnIntrinsics(device.intrinsics())
            if (canPhoto) currentOnStill(IosHudStill(photoOutput, previewLayer))
            // startRunning blocks until the camera is up, so it stays off the main thread.
            dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
                session.startRunning()
                val running = session.running
                dispatch_async(dispatch_get_main_queue()) { currentOnAvailable(running) }
            }
        }
        onDispose {
            currentOnIntrinsics(null)
            currentOnStill(null)
            dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
                session.stopRunning()
            }
        }
    }

    UIKitView(
        factory = {
            object : UIView(frame = CGRectZero.readValue()) {
                override fun layoutSubviews() {
                    super.layoutSubviews()
                    CATransaction.begin()
                    CATransaction.setValue(true, kCATransactionDisableActions)
                    previewLayer.setFrame(bounds)
                    CATransaction.commit()
                    // The interface orientations and the capture ones share their names and values.
                    window?.windowScene?.let { scene: UIWindowScene ->
                        previewLayer.connection?.videoOrientation = scene.interfaceOrientation
                    }
                }
            }
                .apply { layer.addSublayer(previewLayer) }
        },
        modifier = modifier,
    )
}

/** Intrinsics from the active format's horizontal field of view, or null when the format does not report it. */
@OptIn(ExperimentalForeignApi::class)
private fun AVCaptureDevice.intrinsics(): CameraIntrinsics? {
    val fovDeg = activeFormat.videoFieldOfView
    val (width, height) =
        CMVideoFormatDescriptionGetDimensions(activeFormat.formatDescription).useContents { width to height }
    if (fovDeg <= 0f || width <= 0 || height <= 0) return null
    val long = max(width, height).toFloat()
    val short = min(width, height).toFloat()
    val focal = (NOMINAL_SENSOR_MM / 2 / tan(fovDeg * PI / FULL_TURN_DEG)).toFloat()
    return CameraIntrinsics(
        focalLengthMm = focal,
        sensorLongMm = NOMINAL_SENSOR_MM,
        sensorShortMm = NOMINAL_SENSOR_MM * short / long,
    )
}
