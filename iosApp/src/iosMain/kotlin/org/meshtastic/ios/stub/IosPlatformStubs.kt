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
@file:Suppress("TooManyFunctions")

package org.meshtastic.ios.stub

import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import okio.BufferedSink
import okio.BufferedSource
import org.meshtastic.core.ble.BleDevice
import org.meshtastic.core.ble.BluetoothRepository
import org.meshtastic.core.ble.BluetoothState
import org.meshtastic.core.common.util.CommonUri
import org.meshtastic.core.model.DeviceHardware
import org.meshtastic.core.network.repository.DiscoveredService
import org.meshtastic.core.network.repository.NetworkMonitor
import org.meshtastic.core.network.repository.ServiceDiscovery
import org.meshtastic.core.repository.FileService
import org.meshtastic.core.repository.GeocodedPlace
import org.meshtastic.core.repository.Location
import org.meshtastic.core.repository.LocationService
import org.meshtastic.core.repository.LockdownPassphraseStore
import org.meshtastic.core.repository.ReverseGeocoder
import org.meshtastic.core.repository.SecurityKeyBackupStore
import org.meshtastic.core.repository.StoredPassphrase
import org.meshtastic.core.repository.StoredSecurityKeys
import org.meshtastic.core.repository.TakCertificateMaterial
import org.meshtastic.core.repository.TakCertificateStore
import org.meshtastic.core.service.DeviceAddressChangeHook
import org.meshtastic.core.service.LocalNetworkAccess
import org.meshtastic.feature.discovery.export.DiscoveryExportData
import org.meshtastic.feature.discovery.export.DiscoveryExporter
import org.meshtastic.feature.discovery.export.ExportResult
import org.meshtastic.feature.firmware.FirmwareArtifact
import org.meshtastic.feature.firmware.FirmwareFileHandler
import org.meshtastic.feature.firmware.FirmwareUsbManager

/*
 * First-pass iOS implementations of interfaces whose desktop versions live in the library modules' jvmMain. They are
 * kept in the iOS shell so the upstream modules stay untouched while the port is experimental; each moves to the
 * owning module's iosMain once it has a real implementation.
 */

private const val TAG = "IosStub"

private fun notOnIosYet(what: String) = Logger.w(tag = TAG) { "$what is not implemented on iOS yet" }

// region Bluetooth / network

/** Kable owns the CoreBluetooth state on iOS; until it is surfaced here, assume Bluetooth is usable (as on desktop). */
class IosBluetoothRepository : BluetoothRepository {
    private val _state = MutableStateFlow(BluetoothState(hasPermissions = true, enabled = true))
    override val state: StateFlow<BluetoothState> = _state

    override fun refreshState() = Unit

    // CoreBluetooth identifies peripherals by a per-phone UUID, not a MAC address.
    override fun isValid(bleAddress: String): Boolean = bleAddress.isNotEmpty()

    override fun isBonded(address: String): Boolean = false

    // iOS pairs during the GATT connection and shows the PIN sheet itself.
    override suspend fun bond(device: BleDevice, pin: String?) = Unit
}

class IosNetworkMonitor : NetworkMonitor {
    override val networkAvailable: Flow<Boolean> = flowOf(true)
}

/** Bonjour (`_meshtastic._tcp`) discovery comes later; manual IP entry works without it. */
class IosServiceDiscovery : ServiceDiscovery {
    override val resolvedServices: Flow<List<DiscoveredService>> = flowOf(emptyList())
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

class IosFileService : FileService {
    override suspend fun write(uri: CommonUri, block: suspend (BufferedSink) -> Unit): Boolean {
        notOnIosYet("File export")
        return false
    }

    override suspend fun read(uri: CommonUri, block: suspend (BufferedSource) -> Unit): Boolean {
        notOnIosYet("File import")
        return false
    }
}

class IosLocationService : LocationService {
    override suspend fun getCurrentLocation(): Location? = null
}

class IosReverseGeocoder : ReverseGeocoder {
    override suspend fun place(latitude: Double, longitude: Double): GeocodedPlace? = null
}

class IosDiscoveryExporter : DiscoveryExporter {
    override suspend fun export(data: DiscoveryExportData): ExportResult =
        ExportResult.Error("Export is not available on iOS yet")
}

// endregion

// region Secret stores (memory only until they are backed by the Keychain)

class IosLockdownPassphraseStore : LockdownPassphraseStore {
    private val passphrases = mutableMapOf<String, StoredPassphrase>()

    override fun getPassphrase(deviceAddress: String): StoredPassphrase? = passphrases[deviceAddress]

    override fun savePassphrase(deviceAddress: String, passphrase: String, boots: Int, hours: Int, maxSessionSeconds: Int) {
        passphrases[deviceAddress] = StoredPassphrase(passphrase, boots, hours, maxSessionSeconds)
    }

    override fun clearPassphrase(deviceAddress: String) {
        passphrases.remove(deviceAddress)
    }
}

class IosSecurityKeyBackupStore : SecurityKeyBackupStore {
    private val keys = mutableMapOf<Int, StoredSecurityKeys>()

    override fun get(nodeNum: Int): StoredSecurityKeys? = keys[nodeNum]

    override fun all(): Map<Int, StoredSecurityKeys> = keys.toMap()

    override fun save(
        nodeNum: Int,
        publicKeyBase64: String,
        privateKeyBase64: String,
        timestamp: Long,
        longName: String?,
    ) {
        keys[nodeNum] = StoredSecurityKeys(publicKeyBase64, privateKeyBase64, timestamp, longName)
    }

    override fun delete(nodeNum: Int) {
        keys.remove(nodeNum)
    }
}

/** The local TAK server is not available on iOS, so it never has certificates to keep. */
class IosTakCertificateStore : TakCertificateStore {
    override fun load(): TakCertificateMaterial? = null

    override fun save(material: TakCertificateMaterial) = Unit

    override fun clear() = Unit
}

// endregion

// region Firmware

/** iOS apps cannot reach USB serial or mass-storage devices, so there is no USB update or UF2 maintenance. */
class IosFirmwareUsbManager : FirmwareUsbManager {
    override val supportsUf2Maintenance: Boolean = false

    override fun deviceDetachFlow(): Flow<Unit> = emptyFlow()

    override suspend fun serialPortKeys(): Set<String> = emptySet()

    override suspend fun unblockCdcPort(excluding: Set<String>, waitMillis: Long, holdMillis: Long): Boolean = false

    override suspend fun ensureSerialPermission(waitMillis: Long): Boolean = false
}

/** Firmware download and flashing over BLE/Wi-Fi come later; until then every operation reports nothing done. */
class IosFirmwareFileHandler : FirmwareFileHandler {
    override fun cleanupAllTemporaryFiles() = Unit

    override suspend fun deleteFile(file: FirmwareArtifact) = Unit

    override suspend fun checkUrlExists(url: String): Boolean = false

    override suspend fun fetchText(url: String): String? = null

    override suspend fun downloadFile(url: String, fileName: String, onProgress: (Float) -> Unit): FirmwareArtifact? {
        notOnIosYet("Firmware download")
        return null
    }

    override suspend fun getFileSize(file: FirmwareArtifact): Long = 0L

    override suspend fun readBytes(artifact: FirmwareArtifact): ByteArray = ByteArray(0)

    override suspend fun importFromUri(uri: CommonUri): FirmwareArtifact? = null

    override suspend fun getDisplayName(uri: CommonUri): String? = null

    override suspend fun copyToUri(source: FirmwareArtifact, destinationUri: CommonUri): Long = 0L

    override suspend fun isRemovableDestination(destinationUri: CommonUri): Boolean = false

    override suspend fun readSiblingText(treeUri: CommonUri, fileName: String): String? = null

    override suspend fun createDocumentInTree(treeUri: CommonUri, fileName: String, mimeType: String): CommonUri? =
        null

    override suspend fun isDestinationReadable(destinationUri: CommonUri): Boolean = false

    override suspend fun extractFirmware(
        uri: CommonUri,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ): FirmwareArtifact? = null

    override suspend fun extractFirmwareFromZip(
        zipFile: FirmwareArtifact,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ): FirmwareArtifact? = null

    override suspend fun extractZipEntries(artifact: FirmwareArtifact): Map<String, ByteArray> = emptyMap()
}

// endregion
