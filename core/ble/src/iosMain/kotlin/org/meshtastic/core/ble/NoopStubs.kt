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

import com.juul.kable.CoreBluetoothPeripheral
import com.juul.kable.Peripheral
import com.juul.kable.PeripheralBuilder
import com.juul.kable.ScannerBuilder
import com.juul.kable.WriteType
import com.juul.kable.toIdentifier

// Kable's `Filter.Address` throws UnsupportedOperationException on Apple.
internal actual val supportsNativeAddressScanFilter: Boolean = false

internal actual val supportsNativeServiceScanFilter: Boolean = true

internal actual fun ScannerBuilder.platformScanConfig() {
    // No-op: preConflate is Android-only.
}

/** No-op stubs for iOS target in core:ble. */
internal actual fun PeripheralBuilder.platformConfig(device: BleDevice, autoConnect: () -> Boolean) {
    // No-op for stubs
}

// The address is the CBPeripheral identifier UUID. Kable resolves it with retrievePeripheralsWithIdentifiers and throws
// NoSuchElementException when iOS no longer knows the device.
internal actual fun createPeripheral(address: String, builderAction: PeripheralBuilder.() -> Unit): Peripheral =
    com.juul.kable.Peripheral(address.toIdentifier(), builderAction)

// Kable reads CoreBluetooth's limit only as a suspending call: see fetchMaxWriteLength, read once after connecting.
internal actual fun Peripheral.negotiatedMaxWriteLength(): Int? = null

// CoreBluetooth negotiates the MTU on its own and reports the largest write it allows (CBPeripheral
// maximumWriteValueLength). Without it every write, Legacy DFU packets included, stayed at the 20-byte floor:
// bootloader updates ran at ~2.7 KB/s and showed the "slow bootloader" hint even with a fast bootloader.
internal actual suspend fun Peripheral.fetchMaxWriteLength(): Int? =
    (this as? CoreBluetoothPeripheral)?.maximumWriteValueLengthForType(WriteType.WithoutResponse)?.takeIf { it > 0 }

internal actual fun Peripheral.requestHighConnectionPriority(): Boolean = false

internal actual fun Peripheral.requestBalancedConnectionPriority(): Boolean = false

internal actual fun Peripheral.refreshGattCache(): Boolean = false

// A targeted CoreBluetooth lookup is the one way an app can make iOS read a service table again.
internal actual suspend fun refreshServiceCache(address: String, serviceUuid: kotlin.uuid.Uuid): Boolean =
    CoreBluetoothBleConnection.refreshService(address, serviceUuid)
