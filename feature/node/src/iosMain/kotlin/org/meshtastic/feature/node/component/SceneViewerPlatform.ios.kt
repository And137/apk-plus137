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
package org.meshtastic.feature.node.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.compose.EnvironmentSource
import io.github.sceneview.compose.Lighting
import io.github.sceneview.compose.ModelSource
import io.github.sceneview.compose.SceneViewer
import io.github.sceneview.compose.SceneViewerBridge
import io.github.sceneview.compose.rememberCameraState
import org.meshtastic.core.repository.MirrorFrame
import org.meshtastic.feature.node.model.GlbBounds

private const val CAMERA_DISTANCE_PER_EXTENT = 2.2f
private const val CAMERA_AZIMUTH_DEGREES = 30f
private const val CAMERA_ELEVATION_DEGREES = 20f
private const val SUN_LUX = 40_000f

/**
 * The multiplatform SceneViewer, drawn by the RealityKit renderer the app registers (iOS 18 and later). The backdrop is
 * the screen's own color, not transparent: a UIKit view inside a Compose dialog shows the screen under the dialog
 * through any clear pixel. The renderer still lights the model with the studio probe. A new [bounds] (the banana added)
 * starts a new scene, so the camera frames both.
 */
@Composable
internal actual fun DeviceModelScene(
    glb: ByteArray,
    bounds: GlbBounds,
    onError: () -> Unit,
    modifier: Modifier,
    visible: Boolean,
    screen: GlbBounds?,
    screenFrame: MirrorFrame?,
) {
    if (!visible) return
    val backdrop = MaterialTheme.colorScheme.background
    key(bounds) {
        val center = bounds.center
        val camera =
            rememberCameraState(
                target = Float3(center[0], center[1], center[2]),
                distance = bounds.extent * CAMERA_DISTANCE_PER_EXTENT,
                azimuth = CAMERA_AZIMUTH_DEGREES,
                elevation = CAMERA_ELEVATION_DEGREES,
            )
        SceneViewer(
            model = ModelSource.Bytes(glb),
            modifier = modifier,
            camera = camera,
            lighting = Lighting(intensity = SUN_LUX),
            environment = EnvironmentSource.Color(backdrop.red, backdrop.green, backdrop.blue),
            onError = { onError() },
        )
    }
}

/** apk-plus137: only once the app registered its renderer, which needs iOS 18; no node icon opens it before. */
internal actual val deviceModelViewerAvailable: Boolean
    get() = SceneViewerBridge.isRegistered

internal actual val deviceModelDrawsScreen: Boolean = false
