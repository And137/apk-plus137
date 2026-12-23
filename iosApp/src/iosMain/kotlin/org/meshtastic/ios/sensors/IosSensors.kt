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
package org.meshtastic.ios.sensors

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.meshtastic.core.common.util.IosLocationClient
import org.meshtastic.core.repository.MagneticFieldProvider
import org.meshtastic.feature.map.hud.PhonePressureProvider
import org.meshtastic.feature.node.compass.CompassHeadingProvider
import org.meshtastic.feature.node.compass.HeadingState
import platform.CoreLocation.CLLocationManager
import platform.CoreMotion.CMAltimeter
import platform.Foundation.NSOperationQueue

private const val KPA_TO_HPA = 10f
private const val GOOD_HEADING_DEG = 10.0
private const val FAIR_HEADING_DEG = 25.0
private const val POOR_HEADING_DEG = 45.0

/** Android's SensorManager status scale, which the compass screen reads: 3 high down to 0 unreliable. */
private const val STATUS_HIGH = 3
private const val STATUS_MEDIUM = 2
private const val STATUS_LOW = 1
private const val STATUS_UNRELIABLE = 0

/** The compass through CoreLocation, which fuses the magnetometer with motion. Magnetic, as on Android. */
class IosCompassHeadingProvider : CompassHeadingProvider {
    override fun headingUpdates(): Flow<HeadingState> {
        if (!CLLocationManager.headingAvailable()) return flowOf(HeadingState(hasSensor = false))
        IosLocationClient.ensureStarted()
        return IosLocationClient.headings.map {
            HeadingState(heading = it.magneticDeg.toFloat(), hasSensor = true, accuracy = it.accuracyDeg.toStatus())
        }
    }
}

/** The CoreLocation heading error estimate, in degrees, on Android's sensor status scale. */
internal fun Double.toStatus(): Int = when {
    this < 0 -> STATUS_UNRELIABLE
    this <= GOOD_HEADING_DEG -> STATUS_HIGH
    this <= FAIR_HEADING_DEG -> STATUS_MEDIUM
    this <= POOR_HEADING_DEG -> STATUS_LOW
    else -> STATUS_UNRELIABLE
}

/**
 * Declination as CoreLocation last measured it near the phone (true minus magnetic heading). iOS has no public
 * geomagnetic model, so it does not vary with the coordinates asked about; the app only asks about the phone's own.
 */
class IosMagneticFieldProvider : MagneticFieldProvider {
    override fun getDeclination(latitude: Double, longitude: Double, altitude: Double, timeMillis: Long): Float =
        IosLocationClient.declinationDeg
}

/** The barometer, through CMAltimeter, in hectopascals; completes without a value on a phone that has none. */
class IosPhonePressureProvider : PhonePressureProvider {
    override fun pressureUpdates(): Flow<Float> {
        if (!CMAltimeter.isRelativeAltitudeAvailable()) return emptyFlow()
        return callbackFlow {
            val altimeter = CMAltimeter()
            altimeter.startRelativeAltitudeUpdatesToQueue(NSOperationQueue.mainQueue) { data, _ ->
                data?.pressure?.floatValue?.let { trySend(it * KPA_TO_HPA) }
            }
            awaitClose { altimeter.stopRelativeAltitudeUpdates() }
        }
    }
}
