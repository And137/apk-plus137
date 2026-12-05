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
@file:Suppress("ReturnCount")

package org.meshtastic.ios.platform

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.meshtastic.core.common.util.IosLocationClient
import org.meshtastic.core.repository.GeocodedPlace
import org.meshtastic.core.repository.Location
import org.meshtastic.core.repository.LocationRepository
import org.meshtastic.core.repository.LocationService
import org.meshtastic.core.repository.PhoneLocation
import org.meshtastic.core.repository.PhoneLocationProvider
import org.meshtastic.core.repository.PhoneLocationState
import org.meshtastic.core.repository.ReverseGeocoder
import platform.CoreLocation.CLGeocoder
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLPlacemark
import platform.Foundation.timeIntervalSince1970
import kotlin.coroutines.resume

/** Streams the phone's fixes while collected. Never asks for permission itself: the UI does, when the user acts. */
class IosLocationRepository : LocationRepository {
    private val receiving = MutableStateFlow(false)
    override val receivingLocationUpdates: StateFlow<Boolean> = receiving

    override fun getLocations(): Flow<Location> = IosLocationClient.locations
        .map { it.toLocation() }
        .onStart { receiving.value = true }
        .onCompletion { receiving.value = false }
}

class IosLocationService : LocationService {
    override suspend fun getCurrentLocation(): Location? {
        IosLocationClient.ensureStarted()
        if (IosLocationClient.authorization.value?.granted != true) return null
        IosLocationClient.lastKnownLocation()?.let {
            return it.toLocation()
        }
        return withTimeoutOrNull(FIX_TIMEOUT_MS) { IosLocationClient.locations.first().toLocation() }
    }

    private companion object {
        const val FIX_TIMEOUT_MS = 15_000L
    }
}

/** Phone position for the map's own-location layer, with the permission and Location Services switch. */
class IosPhoneLocationProvider : PhoneLocationProvider {
    override fun locationUpdates(): Flow<PhoneLocationState> = IosLocationClient.authorization
        .onStart { IosLocationClient.ensureStarted() }
        .combine(IosLocationClient.locations.map<CLLocation, CLLocation?> { it }.onStart { emit(null) }) {
                auth,
                fix,
            ->
            val granted = auth?.granted == true
            PhoneLocationState(
                permissionGranted = granted,
                providerEnabled = CLLocationManager.locationServicesEnabled(),
                location = fix?.takeIf { granted }?.toPhoneLocation(),
            )
        }
        // locationServicesEnabled() can stall the main thread, which CoreLocation warns about.
        .flowOn(Dispatchers.Default)
}

/** Country, region and town for a coordinate, from Apple's geocoder (needs network). */
class IosReverseGeocoder : ReverseGeocoder {
    override suspend fun place(latitude: Double, longitude: Double): GeocodedPlace? =
        suspendCancellableCoroutine { continuation ->
            val geocoder = CLGeocoder()
            continuation.invokeOnCancellation { geocoder.cancelGeocode() }
            geocoder.reverseGeocodeLocation(CLLocation(latitude = latitude, longitude = longitude)) {
                    placemarks,
                    error,
                ->
                if (error != null) Logger.d { "Reverse geocoding failed: ${error.localizedDescription}" }
                val placemark = placemarks?.firstOrNull() as? CLPlacemark
                continuation.resume(
                    placemark?.let {
                        GeocodedPlace(
                            countryCode = it.ISOcountryCode,
                            subdivision = it.administrativeArea,
                            locality = it.locality,
                        )
                    },
                )
            }
        }
}

// CoreLocation's altitude is above mean sea level; ellipsoidalAltitude is the WGS84 height Android reports.
// Negative accuracy, speed or course means the reading is missing.
@OptIn(ExperimentalForeignApi::class)
private fun CLLocation.toLocation(): Location {
    val (latitude, longitude) = coordinate.useContents { latitude to longitude }
    val hasAltitude = verticalAccuracy >= 0
    return Location(
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = ellipsoidalAltitude.takeIf { hasAltitude },
        mslAltitudeMeters = altitude.takeIf { hasAltitude },
        accuracyMeters = horizontalAccuracy.takeIf { it >= 0 }?.toFloat(),
        speedMetersPerSecond = speed.takeIf { it >= 0 }?.toFloat(),
        bearingDegrees = course.takeIf { it >= 0 }?.toFloat(),
        timeMillis = (timestamp.timeIntervalSince1970 * MILLIS_PER_SECOND).toLong(),
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun CLLocation.toPhoneLocation(): PhoneLocation {
    val location = toLocation()
    return PhoneLocation(
        latitude = location.latitude,
        longitude = location.longitude,
        altitude = location.altitudeMeters,
        timeMillis = location.timeMillis,
        mslAltitude = location.mslAltitudeMeters,
        accuracyM = location.accuracyMeters,
        verticalAccuracyM = verticalAccuracy.takeIf { it >= 0 }?.toFloat(),
        speedMps = location.speedMetersPerSecond,
    )
}

private const val MILLIS_PER_SECOND = 1000.0
