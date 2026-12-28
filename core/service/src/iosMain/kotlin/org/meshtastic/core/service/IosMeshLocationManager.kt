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
package org.meshtastic.core.service

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.meshtastic.core.common.util.IosLocationClient
import org.meshtastic.core.repository.LocationRepository
import org.meshtastic.core.repository.MeshLocationManager
import org.meshtastic.proto.Position as ProtoPosition

/**
 * Shares the phone's position with the node, as the Android manager does, also while the app is in the background. Not
 * a Koin `@Single`: the iOS app binds it, so the component scan of this module does not register it twice.
 */
class IosMeshLocationManager(private val locationRepository: LocationRepository) : MeshLocationManager {
    private lateinit var scope: CoroutineScope
    private var sendPositionFn: (suspend (ProtoPosition) -> Unit)? = null
    private var locationFlow: Job? = null

    override fun start(scope: CoroutineScope, sendPositionFn: suspend (ProtoPosition) -> Unit) {
        this.scope = scope
        this.sendPositionFn = sendPositionFn
        if (locationFlow?.isActive == true) return

        // Firmware stamps the channel's precision over whatever arrives, so a blurred (non-precise) fix would go out
        // claiming an accuracy it does not have. Only a precise grant shares the position.
        val authorization = IosLocationClient.authorization.value
        if (authorization?.granted != true || !authorization.precise) {
            Logger.i { "Not sharing the phone position: precise location is not allowed" }
            return
        }
        IosLocationClient.keepUpdatingInBackground(true)
        locationFlow =
            locationRepository
                .getLocations()
                .onEach { location ->
                    sendPositionFn(
                        phonePosition(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            timeMillis = location.timeMillis,
                            mslAltitudeMeters = location.mslAltitudeMeters,
                            haeAltitudeMeters = location.altitudeMeters,
                            speedMetersPerSecond = location.speedMetersPerSecond,
                            bearingDegrees = location.bearingDegrees,
                        ),
                    )
                }
                .launchIn(scope)
                .also { job -> job.invokeOnCompletion { IosLocationClient.keepUpdatingInBackground(false) } }
    }

    override fun restart() {
        val fn = sendPositionFn ?: return
        if (!::scope.isInitialized) return
        stop()
        start(scope, fn)
    }

    override fun stop() {
        if (locationFlow?.isActive == true) {
            Logger.i { "Stopping location updates" }
            locationFlow?.cancel()
        }
        locationFlow = null
    }
}
