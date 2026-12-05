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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.meshtastic.core.common.util.IosLocationClient
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined

@Composable
actual fun rememberLocationPermissionState(): PermissionUiState = rememberIosLocationPermission(precise = false)

/** Precise means "Precise Location" is on; with it off iOS gives a fix blurred to a few kilometres. */
@Composable
actual fun rememberPreciseLocationPermissionState(): PermissionUiState = rememberIosLocationPermission(precise = true)

// Location Services switched off for the whole phone, under Settings > Privacy & Security. CoreLocation warns that this
// check can stall the UI on the main thread, so it runs off it; authorization changes re-run it.
@Composable
actual fun isGpsDisabled(): Boolean {
    val authorization by IosLocationClient.authorization.collectAsState()
    val disabled by
        produceState(initialValue = false, authorization) {
            value = withContext(Dispatchers.Default) { !CLLocationManager.locationServicesEnabled() }
        }
    return disabled
}

@Composable
private fun rememberIosLocationPermission(precise: Boolean): PermissionUiState {
    LaunchedEffect(Unit) { IosLocationClient.ensureStarted() }
    val authorization by IosLocationClient.authorization.collectAsState()
    val openSettings = rememberOpenAppSettings()
    val current = authorization
    val status =
        when {
            current == null || current.status == kCLAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED

            current.granted && (!precise || current.precise) -> PermissionStatus.GRANTED

            // iOS shows its prompt once; after a refusal only Settings can change it.
            else -> PermissionStatus.PERMANENTLY_DENIED
        }
    return PermissionUiState(
        status = status,
        request = { IosLocationClient.requestWhenInUseAuthorization() },
        openAppSettings = openSettings,
        isRuntimeGated = true,
    )
}
