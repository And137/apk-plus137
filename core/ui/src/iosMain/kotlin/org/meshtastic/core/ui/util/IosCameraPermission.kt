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
package org.meshtastic.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.flow.MutableStateFlow
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Camera access as AVFoundation reports it, re-read whenever a screen asking about it resumes. */
private object IosCameraAccess {
    val status = MutableStateFlow(read())

    fun read(): PermissionStatus = when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
        AVAuthorizationStatusAuthorized -> PermissionStatus.GRANTED

        AVAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED

        // Denied or restricted: iOS asks once, so only Settings can change it.
        else -> PermissionStatus.PERMANENTLY_DENIED
    }

    fun request() {
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { _ ->
            dispatch_async(dispatch_get_main_queue()) { status.value = read() }
        }
    }
}

@Composable
actual fun rememberCameraPermissionState(): PermissionUiState {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { IosCameraAccess.status.value = IosCameraAccess.read() }
    val status by IosCameraAccess.status.collectAsState()
    return PermissionUiState(
        status = status,
        request = IosCameraAccess::request,
        openAppSettings = rememberOpenAppSettings(),
        isRuntimeGated = true,
    )
}
