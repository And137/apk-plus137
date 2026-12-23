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
package org.meshtastic.feature.settings.radio.component

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Position
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.position_config_set_fixed_from_phone
import org.meshtastic.core.ui.util.PermissionStatus
import org.meshtastic.core.ui.util.rememberLocationPermissionState
import org.meshtastic.feature.settings.radio.RadioConfigViewModel

/**
 * Fills the fixed position from the phone's fix, as on Android. Without location access the first tap asks for it and
 * after a refusal opens Settings, since iOS shows its prompt only once.
 */
@Suppress("ModifierMissing") // The expect declaration has no modifier.
@Composable
actual fun DeviceLocationButton(
    viewModel: RadioConfigViewModel,
    enabled: Boolean,
    onLocationReceived: (Position) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val permission = rememberLocationPermissionState()

    TextButton(
        enabled = enabled,
        onClick = {
            when (permission.status) {
                PermissionStatus.GRANTED ->
                    coroutineScope.launch {
                        val phoneLoc = viewModel.getCurrentLocation() ?: return@launch
                        onLocationReceived(
                            Position(
                                latitude = phoneLoc.latitude,
                                longitude = phoneLoc.longitude,
                                altitude = (phoneLoc.mslAltitudeMeters ?: phoneLoc.altitudeMeters ?: 0.0).toInt(),
                            ),
                        )
                    }

                PermissionStatus.NOT_REQUESTED -> permission.request()

                else -> permission.openAppSettings()
            }
        },
    ) {
        Text(text = stringResource(Res.string.position_config_set_fixed_from_phone))
    }
}
