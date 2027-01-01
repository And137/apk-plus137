/*
 * Copyright (c) 2026-2027 Meshtastic LLC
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
@file:Suppress("TooManyFunctions")

package org.meshtastic.ios.stub

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.meshtastic.core.ble.BleDevice
import org.meshtastic.core.ble.BluetoothRepository
import org.meshtastic.core.ble.BluetoothState
import org.meshtastic.core.service.DeviceAddressChangeHook
import org.meshtastic.core.service.LocalNetworkAccess
import org.meshtastic.feature.discovery.export.DiscoveryExportData
import org.meshtastic.feature.discovery.export.DiscoveryExporter
import org.meshtastic.feature.discovery.export.ExportResult
import org.meshtastic.feature.firmware.FirmwareUsbManager
import platform.Foundation.NSUserDefaults

/*
 * First-pass iOS implementations of interfaces whose desktop versions live in the library modules' jvmMain. They are
 * kept in the iOS shell so the upstream modules stay untouched while the port is experimental; each moves to the
 * owning module's iosMain once it has a real implementation.
 */

// region Bluetooth / network

/** Kable owns the CoreBluetooth state on iOS; until it is surfaced here, assume Bluetooth is usable (as on desktop). */
class IosBluetoothRepository : BluetoothRepository {
    private val _state = MutableStateFlow(BluetoothState(hasPermissions = true, enabled = true))
    override val state: StateFlow<BluetoothState> = _state

    override fun refreshState() = Unit

    // CoreBluetooth identifies peripherals by a per-phone UUID, not a MAC address.
    override fun isValid(bleAddress: String): Boolean = bleAddress.isNotEmpty()

    override fun isBonded(address: String): Boolean = false

    /**
     * iOS never says whether it holds a bond, so the radios whose notifications were confirmed are remembered here, as
     * the stock Meshtastic iOS app does: those get the short subscription wait instead of the 90 s pairing window.
     */
    override fun hasPairedBefore(address: String): Boolean = address in pairedRadios()

    override fun recordPairing(address: String, paired: Boolean) {
        val radios = pairedRadios()
        val updated = if (paired) radios + address else radios - address
        if (updated != radios) NSUserDefaults.standardUserDefaults.setObject(updated.toList(), PAIRED_RADIOS_KEY)
    }

    private fun pairedRadios(): Set<String> = NSUserDefaults.standardUserDefaults
        .stringArrayForKey(PAIRED_RADIOS_KEY)
        .orEmpty()
        .filterIsInstance<String>()
        .toSet()

    // iOS pairs during the GATT connection and shows the PIN sheet itself.
    override suspend fun bond(device: BleDevice, pin: String?) = Unit

    private companion object {
        const val PAIRED_RADIOS_KEY = "pairedBleRadios"
    }
}

/** iOS asks for local-network access itself on the first LAN connection; there is nothing to check beforehand. */
class IosLocalNetworkAccess : LocalNetworkAccess {
    override fun isGranted(): Boolean = true
}

/** The mesh service runs in-process, so a new address needs nothing started. */
class IosDeviceAddressChangeHook : DeviceAddressChangeHook {
    override fun onDeviceAddressChanged() = Unit
}

// endregion

// region Files / location

class IosDiscoveryExporter : DiscoveryExporter {
    override suspend fun export(data: DiscoveryExportData): ExportResult =
        ExportResult.Error("Export is not available on iOS yet")
}

// endregion

// region Firmware

/** iOS apps cannot reach USB serial or mass-storage devices, so there is no USB update or UF2 maintenance. */
class IosFirmwareUsbManager : FirmwareUsbManager {
    override val supportsUf2Maintenance: Boolean = false

    // Tested 2026-12-06 on a Seeed XIAO nRF52840 Sense (OTAFIX 0.9.2 -> 2.6.2, then FW+ 13715): both Legacy DFU
    // sessions ran over CoreBluetooth, the bootloader found again by name (iOS hides MACs).
    override val supportsBleBootloaderUpgrade: Boolean = true

    // After the new bootloader the node advertises under a new MAC, and iOS's old pairing keeps it from reconnecting;
    // the app cannot remove that pairing, so the BLE bootloader card tells the user to pair again.
    override val bleBootloaderUpgradeNeedsRepairing: Boolean = true

    override fun deviceDetachFlow(): Flow<Unit> = emptyFlow()

    override suspend fun serialPortKeys(): Set<String> = emptySet()

    override suspend fun unblockCdcPort(excluding: Set<String>, waitMillis: Long, holdMillis: Long): Boolean = false

    override suspend fun ensureSerialPermission(waitMillis: Long): Boolean = false
}

// endregion
