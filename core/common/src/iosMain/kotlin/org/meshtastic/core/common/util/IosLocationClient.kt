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
package org.meshtastic.core.common.util

import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLAuthorizationStatus
import platform.CoreLocation.CLHeading
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSUserDefaults
import platform.darwin.NSObject

/**
 * The app's one CoreLocation client. It lives on the main thread, as CLLocationManager requires, and only runs GPS
 * updates while something collects [locations]. Shared by the permission UI and the location services, so they all see
 * the same authorization.
 */
object IosLocationClient {
    data class Authorization(val status: CLAuthorizationStatus, val precise: Boolean) {
        val granted: Boolean
            get() =
                status == kCLAuthorizationStatusAuthorizedWhenInUse || status == kCLAuthorizationStatusAuthorizedAlways
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val delegate = Delegate()
    private val manager: CLLocationManager by lazy {
        CLLocationManager().apply {
            desiredAccuracy = kCLLocationAccuracyBest
            delegate = this@IosLocationClient.delegate
        }
    }

    private val _authorization = MutableStateFlow<Authorization?>(null)

    /** Null until CoreLocation has been asked; read it after [ensureStarted]. */
    val authorization: StateFlow<Authorization?> = _authorization.asStateFlow()

    private val _locations = MutableSharedFlow<CLLocation>(replay = 1, extraBufferCapacity = 1)

    /** Fixes while collected. The last fix is replayed to new collectors. */
    val locations: SharedFlow<CLLocation> = _locations.asSharedFlow()

    /**
     * One compass reading: [magneticDeg] 0..360, [accuracyDeg] the heading error CoreLocation estimates (negative when
     * it has none, as when the compass needs calibrating).
     */
    data class Heading(val magneticDeg: Double, val accuracyDeg: Double)

    private val _headings = MutableSharedFlow<Heading>(replay = 1, extraBufferCapacity = 1)

    /** Compass readings while collected; the compass runs only then. */
    val headings: SharedFlow<Heading> = _headings.asSharedFlow()

    /**
     * Magnetic declination in degrees, east positive, from the last heading that had a true north (that needs a fix).
     * Kept across launches, so it is there offline and before the first fix; 0 until a heading has ever had one.
     */
    var declinationDeg: Float = NSUserDefaults.standardUserDefaults.floatForKey(DECLINATION_KEY)
        private set

    init {
        scope.launch {
            _headings.subscriptionCount
                .map { it > 0 }
                .distinctUntilChanged()
                .collect { active ->
                    if (!CLLocationManager.headingAvailable()) return@collect
                    if (active) manager.startUpdatingHeading() else manager.stopUpdatingHeading()
                }
        }
        scope.launch {
            _locations.subscriptionCount
                .map { it > 0 }
                .distinctUntilChanged()
                .collect { active ->
                    if (active) manager.startUpdatingLocation() else manager.stopUpdatingLocation()
                }
        }
    }

    /** Creates the manager, which reports the current authorization through the delegate. */
    fun ensureStarted() {
        scope.launch { publishAuthorization(manager) }
    }

    /** Shows the "while using the app" prompt the first time; later calls do nothing, as on iOS itself. */
    fun requestWhenInUseAuthorization() {
        scope.launch { manager.requestWhenInUseAuthorization() }
    }

    /** How many mesh shares (one per node card) want fixes to keep coming while the app is in the background. */
    private var backgroundHolders = 0

    /**
     * Keeps location updates running while the app is in the background, for sharing the phone's position with a node
     * (call with false to give it back; calls are counted). With the "location" background mode and a "while using"
     * grant, iOS keeps delivering fixes it started in the foreground and shows the blue location indicator meanwhile.
     */
    fun keepUpdatingInBackground(keep: Boolean) {
        scope.launch {
            backgroundHolders = (backgroundHolders + if (keep) 1 else -1).coerceAtLeast(0)
            val background = backgroundHolders > 0
            if (manager.allowsBackgroundLocationUpdates == background) return@launch
            manager.allowsBackgroundLocationUpdates = background
            manager.showsBackgroundLocationIndicator = background
            // A paused session does not resume by itself in the background, so a still node would stop getting fixes.
            manager.pausesLocationUpdatesAutomatically = !background
        }
    }

    /** The newest fix CoreLocation already has, without starting updates. */
    fun lastKnownLocation(): CLLocation? = manager.location

    private fun publishAuthorization(manager: CLLocationManager) {
        _authorization.value =
            Authorization(
                status = manager.authorizationStatus,
                precise = manager.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy,
            )
    }

    private fun publishHeading(heading: CLHeading) {
        _headings.tryEmit(Heading(heading.magneticHeading, heading.headingAccuracy))
        if (heading.trueHeading >= 0 && heading.headingAccuracy >= 0) {
            val declination =
                ((heading.trueHeading - heading.magneticHeading + FULL_TURN + HALF_TURN) % FULL_TURN) - HALF_TURN
            declinationDeg = declination.toFloat()
            NSUserDefaults.standardUserDefaults.setFloat(declinationDeg, DECLINATION_KEY)
        }
    }

    private const val DECLINATION_KEY = "ios_magnetic_declination_deg"
    private const val HALF_TURN = 180.0
    private const val FULL_TURN = 360.0

    private class Delegate :
        NSObject(),
        CLLocationManagerDelegateProtocol {
        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            publishAuthorization(manager)
        }

        @ObjCSignatureOverride
        override fun locationManager(manager: CLLocationManager, didUpdateHeading: CLHeading) {
            publishHeading(didUpdateHeading)
        }

        @ObjCSignatureOverride
        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            (didUpdateLocations.lastOrNull() as? CLLocation)?.let { _locations.tryEmit(it) }
        }
    }
}
