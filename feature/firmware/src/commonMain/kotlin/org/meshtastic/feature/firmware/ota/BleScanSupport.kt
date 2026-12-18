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
package org.meshtastic.feature.firmware.ota

import co.touchlab.kermit.Logger
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.meshtastic.core.ble.BleConnection
import org.meshtastic.core.ble.BleConnectionState
import org.meshtastic.core.ble.BleDevice
import org.meshtastic.core.ble.BleScanner
import org.meshtastic.core.ble.NordicDfu
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal const val DEFAULT_SCAN_RETRY_COUNT = 3
internal val DEFAULT_SCAN_RETRY_DELAY: Duration = 2.seconds
internal val DEFAULT_SCAN_TIMEOUT: Duration = 10.seconds

/**
 * Increment the last byte of a BLE MAC address by one.
 *
 * Both ESP32 (OTA) and nRF52 (DFU) devices advertise with the original MAC + 1 after rebooting into their respective
 * firmware-update modes.
 */
internal fun calculateMacPlusOne(macAddress: String): String = NordicDfu.bootloaderAddress(macAddress)

/**
 * Scan for a BLE device matching [predicate] with retry logic.
 *
 * Shared by both [BleOtaTransport] and
 * [SecureDfuTransport][org.meshtastic.feature.firmware.ota.dfu.SecureDfuTransport].
 */
@Suppress("ReturnCount") // a match, the sole-candidate fallback, or none after the retries
internal suspend fun scanForBleDevice(
    scanner: BleScanner,
    tag: String,
    serviceUuid: kotlin.uuid.Uuid,
    retryCount: Int = DEFAULT_SCAN_RETRY_COUNT,
    retryDelay: Duration = DEFAULT_SCAN_RETRY_DELAY,
    scanTimeout: Duration = DEFAULT_SCAN_TIMEOUT,
    predicate: (BleDevice) -> Boolean,
): BleDevice? {
    repeat(retryCount) { attempt ->
        Logger.d { "$tag: Scan attempt ${attempt + 1}/$retryCount" }
        val foundDevices = mutableMapOf<String, BleDevice>()
        val device =
            scanner
                .scan(timeout = scanTimeout, serviceUuid = serviceUuid)
                .onEach { d ->
                    if (d.address !in foundDevices) {
                        foundDevices[d.address] = d
                        Logger.d { "$tag: Scan found candidate device (name=${d.name})" }
                    }
                }
                .firstOrNull(predicate)
        if (device != null) {
            Logger.i { "$tag: Found target device" }
            return device
        }
        soleCandidateWithoutMac(foundDevices.values)?.let { sole ->
            Logger.i {
                "$tag: Using the only device in update mode (name=${sole.name}); its address is not the node MAC"
            }
            return sole
        }
        Logger.w { "$tag: Target not in ${foundDevices.size} devices found" }
        if (attempt < retryCount - 1) delay(retryDelay)
    }
    return null
}

/**
 * apk-plus137: the device to update when its address cannot be matched, or null.
 *
 * The predicates find a device in update mode by its MAC (the node's own, or MAC + 1 after the reboot). That fails in
 * two cases, and then the only device advertising the update service is the node the app just sent into update mode:
 * - iOS shows apps no MACs, only a CoreBluetooth identifier per peripheral, and the node in update mode is a new
 *   peripheral with a new identifier.
 * - An ESP32 OTA loader that advertises a new static random address on each OTA boot (meshtastic/esp32-unified-ota
 *   PR #14, wanted for FW+ so that iPhones can update over Bluetooth). On Android that address is a MAC-shaped string
 *   whose first octet has the top two bits set (C0-FF). With two or more candidates none is taken: the wrong one could
 *   be someone else's node.
 */
internal fun soleCandidateWithoutMac(found: Collection<BleDevice>): BleDevice? =
    found.singleOrNull()?.takeIf { !MAC_ADDRESS.matches(it.address) || isStaticRandomAddress(it.address) }

/** A MAC-shaped address whose first octet has the top two bits set, the form of a BLE static random address. */
private fun isStaticRandomAddress(address: String): Boolean {
    val firstOctet = address.substringBefore(':').toIntOrNull(HEX_RADIX) ?: return false
    return firstOctet and STATIC_RANDOM_MASK == STATIC_RANDOM_MASK
}

private const val HEX_RADIX = 16
private const val STATIC_RANDOM_MASK = 0xC0

private val MAC_ADDRESS = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")

/**
 * Receives a single element from this channel within [timeout], translating a [withTimeout] timeout into the
 * transport-specific exception supplied by [onTimeout] (e.g. `OtaProtocolException.Timeout` vs `DfuException.Timeout`).
 *
 * Shared by the response-wait paths of [BleOtaTransport] and
 * [SecureDfuTransport][org.meshtastic.feature.firmware.ota.dfu.SecureDfuTransport]. The Legacy DFU transport keeps its
 * own drain-and-filter loops (a single timeout bounds the whole drain), so it deliberately does not use this helper.
 */
internal suspend fun <T> Channel<T>.receiveWithin(timeout: Duration, onTimeout: () -> Throwable): T = try {
    withTimeout(timeout) { receive() }
} catch (@Suppress("SwallowedException") e: TimeoutCancellationException) {
    currentCoroutineContext().ensureActive()
    throw onTimeout()
}

/**
 * Runs [block] while a watcher waits for the BLE link to drop. If [connectionState][BleConnection.connectionState]
 * reaches [Disconnected][BleConnectionState.Disconnected] mid-[block], the watcher throws the result of [onDrop],
 * cancelling [block] and surfacing the drop immediately instead of blocking on a write that will never complete.
 *
 * Shared by the firmware-streaming paths of the Secure and Legacy DFU transports.
 */
internal suspend fun <T> BleConnection.withDisconnectTripwire(
    onDrop: (BleConnectionState) -> Throwable,
    block: suspend () -> T,
): T = coroutineScope {
    val watcher = launch {
        val state = connectionState.first { it is BleConnectionState.Disconnected }
        throw onDrop(state)
    }
    try {
        block()
    } finally {
        watcher.cancel()
    }
}
