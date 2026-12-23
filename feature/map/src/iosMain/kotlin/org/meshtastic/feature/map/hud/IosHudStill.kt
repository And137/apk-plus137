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

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import co.touchlab.kermit.Logger
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.AVFoundation.AVCapturePhoto
import platform.AVFoundation.AVCapturePhotoCaptureDelegateProtocol
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCapturePhotoSettings
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.fileDataRepresentation
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.create
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * The mesh view's still on iOS: a photo from [output], cropped to what [preview] showed (it fills the view, cropping
 * the overflow), with the overlay drawn over it at the size it had on screen, saved to the photo library.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosHudStill(private val output: AVCapturePhotoOutput, private val preview: AVCaptureVideoPreviewLayer) :
    HudStill {

    // The photo output does not keep its delegate, so the one in flight is held here.
    private var delegate: NSObject? = null

    override suspend fun take(overlay: ImageBitmap): Boolean {
        val overlayImage = overlay.toUIImage() ?: return false
        val (viewWidth, viewHeight) = preview.bounds.useContents { size.width to size.height }
        val photo = capture()
        val picture =
            if (photo == null || viewWidth <= 0.0 || viewHeight <= 0.0) {
                null
            } else {
                withContext(Dispatchers.Default) { compose(photo, overlayImage, viewWidth, viewHeight) }
            }
        return picture != null && save(picture)
    }

    private suspend fun capture(): UIImage? = suspendCancellableCoroutine { continuation ->
        // The photo comes out the way the preview shows the scene.
        preview.connection?.videoOrientation?.let { orientation ->
            output.connectionWithMediaType(AVMediaTypeVideo)?.videoOrientation = orientation
        }
        val callback =
            object : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
                override fun captureOutput(
                    output: AVCapturePhotoOutput,
                    didFinishProcessingPhoto: AVCapturePhoto,
                    error: NSError?,
                ) {
                    if (error != null) Logger.w { "Mesh view still failed: ${error.localizedDescription}" }
                    val image = didFinishProcessingPhoto.fileDataRepresentation()?.let { UIImage(data = it) }
                    delegate = null
                    if (continuation.isActive) continuation.resume(image)
                }
            }
        delegate = callback
        output.capturePhotoWithSettings(AVCapturePhotoSettings.photoSettings(), delegate = callback)
    }

    private suspend fun save(picture: UIImage): Boolean {
        val allowed = suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) { status ->
                continuation.resume(status == PHAuthorizationStatusAuthorized || status == PHAuthorizationStatusLimited)
            }
        }
        if (!allowed) {
            Logger.w { "Mesh view still not saved: no access to the photo library" }
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges({
                PHAssetChangeRequest.creationRequestForAssetFromImage(picture)
            }) { success, error ->
                if (!success) Logger.w { "Mesh view still not saved: ${error?.localizedDescription}" }
                continuation.resume(success)
            }
        }
    }
}

/**
 * [photo] center-cropped to the view's shape, as the aspect-fill preview showed it, in the photo's own pixels, with
 * [overlay] stretched over the whole of it.
 */
@OptIn(ExperimentalForeignApi::class)
private fun compose(photo: UIImage, overlay: UIImage, viewWidth: Double, viewHeight: Double): UIImage {
    // UIImage(data:) has scale 1, so its (oriented) size is in pixels.
    val (photoWidth, photoHeight) = photo.size.useContents { width to height }
    val viewPerPhotoPixel = max(viewWidth / photoWidth, viewHeight / photoHeight)
    val cropWidth = viewWidth / viewPerPhotoPixel
    val cropHeight = viewHeight / viewPerPhotoPixel
    val format = UIGraphicsImageRendererFormat.preferredFormat().apply { scale = 1.0 }
    return UIGraphicsImageRenderer(size = CGSizeMake(cropWidth, cropHeight), format = format).imageWithActions {
        photo.drawInRect(
            CGRectMake((cropWidth - photoWidth) / 2, (cropHeight - photoHeight) / 2, photoWidth, photoHeight),
        )
        overlay.drawInRect(CGRectMake(0.0, 0.0, cropWidth, cropHeight))
    }
}

/** The overlay as a PNG-backed UIImage, keeping its transparency. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ImageBitmap.toUIImage(): UIImage? {
    // Skia's Image and Data own native memory, so each is closed as soon as its bytes are copied out.
    val bytes =
        runCatching {
            val image = Image.makeFromBitmap(asSkiaBitmap())
            try {
                val data = checkNotNull(image.encodeToData(EncodedImageFormat.PNG)) { "PNG encode failed" }
                try {
                    data.bytes
                } finally {
                    data.close()
                }
            } finally {
                image.close()
            }
        }
            .onFailure { Logger.w(it) { "Mesh view overlay could not be encoded" } }
            .getOrNull() ?: return null
    val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
    return UIImage(data = data)
}
