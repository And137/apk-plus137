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

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import platform.CoreMotion.CMAttitudeReferenceFrameXMagneticNorthZVertical
import platform.CoreMotion.CMDeviceMotion
import platform.CoreMotion.CMMagneticFieldCalibrationAccuracyHigh
import platform.CoreMotion.CMMagneticFieldCalibrationAccuracyLow
import platform.CoreMotion.CMMagneticFieldCalibrationAccuracyMedium
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoThermalState
import platform.Foundation.thermalState
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientation
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIWindowScene
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

private const val NORMAL_INTERVAL_S = 1.0 / 60
private const val REDUCED_INTERVAL_S = 1.0 / 15
private const val NANOS_PER_SECOND = 1e9
private const val QUATERNION_SIZE = 4
private const val MATRIX_SIZE = 9

/**
 * How much better the transposed reading of CoreMotion's matrix must match gravity, for how many samples, to switch.
 */
private const val GRAVITY_MISMATCH = 0.5
private const val MISMATCH_SAMPLES = 10

/**
 * The camera pose from CoreMotion's device motion, referenced to magnetic north like Android's rotation vector, so the
 * view applies the declination itself. [headingAccuracyDeg] is CoreLocation's heading error, which also keeps the
 * stored declination fresh while the view runs.
 */
@OptIn(ExperimentalForeignApi::class)
class IosCameraPoseProvider(private val headingAccuracyDeg: () -> Flow<Double>) : CameraPoseProvider {
    override fun poseUpdates(): Flow<CameraPoseState> {
        val available =
            CMMotionManager.availableAttitudeReferenceFrames() and CMAttitudeReferenceFrameXMagneticNorthZVertical !=
                0uL
        if (!available) return flowOf(CameraPoseState(hasSensor = false))
        return callbackFlow {
            val session = PoseSession { trySend(it) }
            launch { headingAccuracyDeg().collect { session.headingAccuracyDeg = it.takeIf { a -> a >= 0 } } }
            session.start()
            awaitClose { session.stop() }
        }
            // CMMotionManager delivers to the main queue, and the session's state is only touched there.
            .flowOn(Dispatchers.Main)
    }
}

@OptIn(ExperimentalForeignApi::class)
private class PoseSession(private val send: (CameraPoseState) -> Unit) {
    private val motion = CMMotionManager()
    private val filter = OneEuroQuaternionFilter()
    private val sample = FloatArray(QUATERNION_SIZE)
    private val smoothed = FloatArray(QUATERNION_SIZE)
    private val enu = DoubleArray(MATRIX_SIZE)
    private var thermal = HudThermal.NORMAL
    private var transposed = false
    private var mismatches = 0
    var headingAccuracyDeg: Double? = null

    fun start() {
        thermal = currentThermal()
        motion.deviceMotionUpdateInterval = interval()
        motion.startDeviceMotionUpdatesUsingReferenceFrame(
            CMAttitudeReferenceFrameXMagneticNorthZVertical,
            toQueue = NSOperationQueue.mainQueue,
        ) { data, error ->
            if (data != null) {
                onMotion(data)
            } else if (error != null) {
                send(CameraPoseState(hasSensor = false))
            }
        }
    }

    fun stop() = motion.stopDeviceMotionUpdates()

    private fun interval() = if (thermal == HudThermal.NORMAL) NORMAL_INTERVAL_S else REDUCED_INTERVAL_S

    private fun onMotion(data: CMDeviceMotion) {
        val next = currentThermal()
        if (next != thermal) {
            thermal = next
            motion.deviceMotionUpdateInterval = interval()
        }
        readEnuMatrix(data)
        matrixToQuaternion(enu, sample)
        filter.filter(sample, (data.timestamp * NANOS_PER_SECOND).toLong(), smoothed)
        send(
            CameraPoseState(
                pose = quaternionToCameraPose(smoothed, interfaceOrientation()),
                calibration = data.magneticField.useContents { accuracy }.toCalibration(),
                headingAccuracyDeg = headingAccuracyDeg,
                trueNorth = false,
                thermal = thermal,
            ),
        )
    }

    /**
     * Fills [enu] with the device axes in east-north-up as its columns. CoreMotion's frame has x to magnetic north, z
     * up and so y west. Its matrix takes reference vectors into the device frame, so each row is a device axis;
     * gravity, which CoreMotion reports in the device frame, checks that reading and switches to the transpose if it
     * disagrees.
     */
    @Suppress("MagicNumber")
    private fun readEnuMatrix(data: CMDeviceMotion) {
        val r =
            data.attitude.rotationMatrix.useContents {
                doubleArrayOf(m11, m12, m13, m21, m22, m23, m31, m32, m33)
            }
        checkOrientation(r, data)
        for (axis in 0 until 3) {
            // The device axis in CoreMotion's frame: row [axis], or column [axis] when transposed.
            val north = if (transposed) r[axis] else r[axis * 3]
            val west = if (transposed) r[3 + axis] else r[axis * 3 + 1]
            val up = if (transposed) r[6 + axis] else r[axis * 3 + 2]
            enu[axis] = -west
            enu[3 + axis] = north
            enu[6 + axis] = up
        }
    }

    @Suppress("MagicNumber")
    private fun checkOrientation(r: DoubleArray, data: CMDeviceMotion) {
        val (gx, gy, gz) = data.gravity.useContents { Triple(x, y, z) }
        // Up in device coordinates is minus gravity: the third column of the matrix as read, the third row transposed.
        val asRead = abs(r[2] + gx) + abs(r[5] + gy) + abs(r[8] + gz)
        val asTransposed = abs(r[6] + gx) + abs(r[7] + gy) + abs(r[8] + gz)
        val other = if (transposed) asRead else asTransposed
        val current = if (transposed) asTransposed else asRead
        mismatches = if (current - other > GRAVITY_MISMATCH) mismatches + 1 else 0
        if (mismatches >= MISMATCH_SAMPLES) {
            transposed = !transposed
            mismatches = 0
            Logger.w { "Mesh view: CoreMotion matrix read transposed=$transposed" }
        }
    }
}

@Suppress("MagicNumber")
private fun Int.toCalibration(): Int = when (this) {
    CMMagneticFieldCalibrationAccuracyHigh -> 3
    CMMagneticFieldCalibrationAccuracyMedium -> 2
    CMMagneticFieldCalibrationAccuracyLow -> 1
    else -> 0
}

private fun currentThermal(): HudThermal = when (NSProcessInfo.processInfo.thermalState) {
    NSProcessInfoThermalState.NSProcessInfoThermalStateCritical -> HudThermal.CRITICAL
    NSProcessInfoThermalState.NSProcessInfoThermalStateSerious -> HudThermal.HOT
    else -> HudThermal.NORMAL
}

private fun interfaceOrientation(): UIInterfaceOrientation =
    (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.interfaceOrientation
        ?: platform.UIKit.UIInterfaceOrientationPortrait

/** A rotation matrix (row-major, device axes as columns) as a unit quaternion (x, y, z, w). */
@Suppress("MagicNumber")
private fun matrixToQuaternion(m: DoubleArray, out: FloatArray) {
    val trace = m[0] + m[4] + m[8]
    val x: Double
    val y: Double
    val z: Double
    val w: Double
    if (trace > 0) {
        val s = sqrt(trace + 1.0) * 2
        w = 0.25 * s
        x = (m[7] - m[5]) / s
        y = (m[2] - m[6]) / s
        z = (m[3] - m[1]) / s
    } else if (m[0] > m[4] && m[0] > m[8]) {
        val s = sqrt(max(0.0, 1.0 + m[0] - m[4] - m[8])) * 2
        w = (m[7] - m[5]) / s
        x = 0.25 * s
        y = (m[1] + m[3]) / s
        z = (m[2] + m[6]) / s
    } else if (m[4] > m[8]) {
        val s = sqrt(max(0.0, 1.0 + m[4] - m[0] - m[8])) * 2
        w = (m[2] - m[6]) / s
        x = (m[1] + m[3]) / s
        y = 0.25 * s
        z = (m[5] + m[7]) / s
    } else {
        val s = sqrt(max(0.0, 1.0 + m[8] - m[0] - m[4])) * 2
        w = (m[3] - m[1]) / s
        x = (m[2] + m[6]) / s
        y = (m[5] + m[7]) / s
        z = 0.25 * s
    }
    out[0] = x.toFloat()
    out[1] = y.toFloat()
    out[2] = z.toFloat()
    out[3] = w.toFloat()
}

/**
 * The camera pose for a device-to-east-north-up quaternion, as Android's attitudeToCameraPose: the back camera looks
 * down device -Z, and the screen's right and up follow the interface orientation.
 */
@Suppress("MagicNumber")
private fun quaternionToCameraPose(q: FloatArray, orientation: UIInterfaceOrientation): CameraPose {
    val x = q[0].toDouble()
    val y = q[1].toDouble()
    val z = q[2].toDouble()
    val w = q[3].toDouble()
    val deviceX = Vec3(1 - 2 * (y * y + z * z), 2 * (x * y + z * w), 2 * (x * z - y * w))
    val deviceY = Vec3(2 * (x * y - z * w), 1 - 2 * (x * x + z * z), 2 * (y * z + x * w))
    val deviceZ = Vec3(2 * (x * z + y * w), 2 * (y * z - x * w), 1 - 2 * (x * x + y * y))
    val forward = -deviceZ
    val (right, up) =
        when (orientation) {
            // Home side on the right: the device is turned counterclockwise, its top to the left.
            UIInterfaceOrientationLandscapeRight -> -deviceY to deviceX

            UIInterfaceOrientationPortraitUpsideDown -> -deviceX to -deviceY

            UIInterfaceOrientationLandscapeLeft -> deviceY to -deviceX

            else -> deviceX to deviceY
        }
    return CameraPose(right = right, up = up, forward = forward)
}

private operator fun Vec3.unaryMinus() = Vec3(-x, -y, -z)
