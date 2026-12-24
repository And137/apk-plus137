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
package org.meshtastic.core.ble

import com.juul.kable.Peripheral
import com.juul.kable.PeripheralBuilder
import com.juul.kable.ScannerBuilder
import kotlin.uuid.Uuid

/** Platform-specific configuration for the Scanner builder (e.g. Android's `preConflate`). */
internal expect fun ScannerBuilder.platformScanConfig()

/**
 * Whether Kable honours a scan filter on device address here. Android only: `Filter.Address` throws on Apple/JS, and
 * the JVM/btleplug backend evaluates predicates with a hardcoded null address so it matches nothing.
 */
internal expect val supportsNativeAddressScanFilter: Boolean

/**
 * Whether a service UUID scan filter reliably finds Meshtastic nodes here. Not on JVM: btleplug reports no filter to
 * the OS and Kable matches the UUID per advertisement event, so a node whose UUID and name arrive in different packets
 * (nRF52: UUID in the advertisement, name in the scan response) can be dropped and the scan stays empty on Windows.
 */
internal expect val supportsNativeServiceScanFilter: Boolean

/** Platform-specific configuration for the Peripheral builder based on device type. */
internal expect fun PeripheralBuilder.platformConfig(device: BleDevice, autoConnect: () -> Boolean)

/** Platform-specific instantiation of a Peripheral by address. */
internal expect fun createPeripheral(address: String, builderAction: PeripheralBuilder.() -> Unit): Peripheral

/**
 * Returns the negotiated maximum write payload length in bytes (i.e. ATT MTU minus the 3-byte ATT header), or `null` if
 * MTU has not yet been negotiated on this platform.
 */
internal expect fun Peripheral.negotiatedMaxWriteLength(): Int?

/**
 * The largest write the connected link allows, read once after connecting where the platform only offers it as a
 * suspending call (CoreBluetooth through Kable). Elsewhere the same as [negotiatedMaxWriteLength].
 */
internal expect suspend fun Peripheral.fetchMaxWriteLength(): Int?

/**
 * Requests the highest-throughput BLE connection priority (smallest connection interval) supported by the platform.
 *
 * Returns `true` if the request was issued successfully. On platforms without an equivalent API (JVM/iOS) this is a
 * no-op returning `false`. Used by latency-sensitive flows such as DFU firmware streaming.
 */
internal expect fun Peripheral.requestHighConnectionPriority(): Boolean

/**
 * Requests balanced BLE connection priority (default ~30–50 ms interval) to reduce battery draw after latency-sensitive
 * operations complete. On platforms without an equivalent API (JVM/iOS) this is a no-op.
 */
internal expect fun Peripheral.requestBalancedConnectionPriority(): Boolean

/**
 * Clears the platform's cached GATT service table for the connected [Peripheral].
 *
 * Kable keeps Android's `BluetoothGatt` on an internal connection object owned by the peripheral. This extension
 * searches the peripheral and its active connection for that field, then invokes the hidden `refresh()` API to clear
 * the per-device service cache.
 *
 * Necessary when a device reboots into a different GATT profile (e.g., ESP32 OTA loader) using the same BLE MAC.
 *
 * Returns `true` if the cache was invalidated. On platforms without a cache (JVM/iOS) this is a no-op returning
 * `false`.
 */
internal expect fun Peripheral.refreshGattCache(): Boolean

/**
 * apk-plus137: makes the platform look up [serviceUuid] on the device at [address] again, for a platform that keeps
 * serving a cached service table nothing else can clear (iOS: a node and its ESP32 OTA loader share one identity, so
 * after an update iOS hands the normal firmware the loader's services, or the other way round). The current connection
 * keeps its stale table; the next connection sees the refreshed one. Returns `true` if the service was found; `false`
 * where this is not needed (Android, JVM) or it did not help.
 */
internal expect suspend fun refreshServiceCache(address: String, serviceUuid: Uuid): Boolean
