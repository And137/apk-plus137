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
package org.meshtastic.ios.model

import io.github.sceneview.compose.SceneViewerBridge
import io.github.sceneview.compose.SceneViewerSpec
import io.github.sceneview.compose.SceneViewerViewFactory
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIView

/**
 * The 3D device model's renderer, implemented in Swift by the app (`DeviceModelView.swift`) on RealityKit, which has no
 * Objective-C face Kotlin could call. The model arrives as GLB bytes; the camera orbits the scene's target at its
 * distance, with angles in degrees. Main thread only.
 */
interface DeviceModelRenderer {
    fun createView(scene: DeviceModelScene, events: DeviceModelEvents): UIView

    /** Applies a changed [scene] to a view from [createView]: the same model is not reloaded. */
    fun updateView(view: UIView, scene: DeviceModelScene)
}

/** What to draw. [glb] is the same object for as long as the model does not change. */
@Suppress("LongParameterList")
class DeviceModelScene(
    val glb: NSData?,
    val targetX: Float,
    val targetY: Float,
    val targetZ: Float,
    val distance: Float,
    val azimuthDegrees: Float,
    val elevationDegrees: Float,
    val gesturesEnabled: Boolean,
    /** The light probe, relative to the app bundle's compose-resources folder. */
    val hdrPath: String,
    /** The opaque backdrop color as 0xAARRGGBB, or null for a transparent one. */
    val background: Long?,
)

/** What the view reports back: where the user orbited to, and a model that could not be drawn. */
class DeviceModelEvents internal constructor(private val spec: SceneViewerSpec) {
    fun cameraMoved(distance: Float, azimuthDegrees: Float, elevationDegrees: Float) {
        spec.onCameraMoved(distance, azimuthDegrees, elevationDegrees)
    }

    fun failed(message: String) {
        spec.onError(message)
    }
}

/** Called by the app at launch with its Swift renderer; until then no node offers its 3D model. */
fun registerDeviceModelRenderer(renderer: DeviceModelRenderer) {
    SceneViewerBridge.factory = RendererFactory(renderer)
}

/** Adapts the multiplatform SceneViewer's spec to [DeviceModelRenderer]. */
private class RendererFactory(private val renderer: DeviceModelRenderer) : SceneViewerViewFactory {
    // The last model's bytes and their copy, so a camera update does not copy megabytes again.
    private var lastBytes: ByteArray? = null
    private var lastData: NSData? = null

    override fun create(spec: SceneViewerSpec): UIView = renderer.createView(spec.toScene(), DeviceModelEvents(spec))

    override fun update(view: UIView, spec: SceneViewerSpec) {
        renderer.updateView(view, spec.toScene())
    }

    private fun SceneViewerSpec.toScene() = DeviceModelScene(
        glb = modelBytes?.let(::dataFor),
        targetX = cameraTargetX,
        targetY = cameraTargetY,
        targetZ = cameraTargetZ,
        distance = cameraDistance,
        azimuthDegrees = cameraAzimuthDegrees,
        elevationDegrees = cameraElevationDegrees,
        gesturesEnabled = cameraGesturesEnabled,
        hdrPath = environmentHdrPath ?: STUDIO_LIGHT_PROBE,
        background =
        environmentRed?.let { red ->
            argb(environmentAlpha ?: 1f, red, environmentGreen ?: 0f, environmentBlue ?: 0f)
        },
    )

    private fun argb(alpha: Float, red: Float, green: Float, blue: Float): Long =
        listOf(alpha, red, green, blue).fold(0L) { acc, channel ->
            (acc shl BITS_PER_CHANNEL) or (channel.coerceIn(0f, 1f) * CHANNEL_MAX).toLong()
        }

    private fun dataFor(bytes: ByteArray): NSData {
        val cached = lastData?.takeIf { lastBytes?.contentEquals(bytes) == true }
        return cached
            ?: if (bytes.isEmpty()) {
                NSData()
            } else {
                bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
            }
                .also {
                    lastBytes = bytes
                    lastData = it
                }
    }
}

/** The studio probe the other platforms light the model with; a color backdrop does not name one. */
private const val STUDIO_LIGHT_PROBE =
    "composeResources/org.meshtastic.core.resources/files/environments/studio_small_09.hdr"
private const val BITS_PER_CHANNEL = 8
private const val CHANNEL_MAX = 255f
