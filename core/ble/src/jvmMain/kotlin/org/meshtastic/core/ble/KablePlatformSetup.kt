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
import com.juul.kable.WriteType
import com.juul.kable.toIdentifier

internal actual fun ScannerBuilder.platformScanConfig() {
    // No-op: preConflate is Android-only.
}

// Kable's btleplug backend evaluates scan filters with a hardcoded `address = null`, so an address filter matches
// nothing and the scan yields no advertisements at all.
internal actual val supportsNativeAddressScanFilter: Boolean = false

// The scanner matches the service client-side instead, by UUID from any packet of the device or by its Meshtastic name.
internal actual val supportsNativeServiceScanFilter: Boolean = false

internal actual fun PeripheralBuilder.platformConfig(device: BleDevice, autoConnect: () -> Boolean) {
    // Desktop Kable uses direct connections without needing autoConnect.
}

internal actual fun createPeripheral(address: String, builderAction: PeripheralBuilder.() -> Unit): Peripheral =
    com.juul.kable.Peripheral(address.toIdentifier(), builderAction)

// Since Kable 0.46 btleplug reports the negotiated MTU, but only through the suspending call read once after connect.
internal actual fun Peripheral.negotiatedMaxWriteLength(): Int? = null

// Kable returns the 20-byte floor until the OS has negotiated the MTU; keep the earlier 512 then, which Windows and
// BlueZ have always accepted, rather than squeezing every write down to the floor.
internal actual suspend fun Peripheral.fetchMaxWriteLength(): Int? =
    maximumWriteValueLengthForType(WriteType.WithoutResponse)
        .takeIf { it > MIN_WRITE_LENGTH }
        ?.coerceAtMost(DEFAULT_JVM_MTU) ?: DEFAULT_JVM_MTU

internal actual fun Peripheral.requestHighConnectionPriority(): Boolean = false

internal actual fun Peripheral.requestBalancedConnectionPriority(): Boolean = false

internal actual fun Peripheral.refreshGattCache(): Boolean = false

private const val DEFAULT_JVM_MTU = 512

private const val MIN_WRITE_LENGTH = 20

// Android refreshes its cache through refreshGattCache; the desktop keeps none worth refreshing.
internal actual suspend fun refreshServiceCache(address: String, serviceUuid: kotlin.uuid.Uuid): Boolean = false
