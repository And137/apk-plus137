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
package org.meshtastic.ios.di

import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.map
import org.koin.core.annotation.Module
import org.koin.core.annotation.Single
import org.meshtastic.core.ble.BluetoothRepository
import org.meshtastic.core.common.util.IosLocationClient
import org.meshtastic.core.network.repository.NetworkMonitor
import org.meshtastic.core.network.repository.ServiceDiscovery
import org.meshtastic.core.repository.AppWidgetUpdater
import org.meshtastic.core.repository.FileService
import org.meshtastic.core.repository.LocationRepository
import org.meshtastic.core.repository.LocationService
import org.meshtastic.core.repository.LockdownPassphraseStore
import org.meshtastic.core.repository.MagneticFieldProvider
import org.meshtastic.core.repository.MeshLocationManager
import org.meshtastic.core.repository.MeshWorkerManager
import org.meshtastic.core.repository.PhoneLocationProvider
import org.meshtastic.core.repository.PlatformAnalytics
import org.meshtastic.core.repository.ReverseGeocoder
import org.meshtastic.core.repository.SecurityKeyBackupStore
import org.meshtastic.core.repository.TakCertificateStore
import org.meshtastic.core.service.DeviceAddressChangeHook
import org.meshtastic.core.service.IosMeshLocationManager
import org.meshtastic.core.service.LocalNetworkAccess
import org.meshtastic.core.takserver.KeychainTakCertificateStore
import org.meshtastic.feature.discovery.export.DiscoveryExporter
import org.meshtastic.feature.firmware.FirmwareFileHandler
import org.meshtastic.feature.firmware.FirmwareUsbManager
import org.meshtastic.feature.firmware.IosFirmwareFileHandler
import org.meshtastic.feature.map.hud.CameraPoseProvider
import org.meshtastic.feature.map.hud.IosCameraPoseProvider
import org.meshtastic.feature.map.hud.PhonePressureProvider
import org.meshtastic.feature.node.compass.CompassHeadingProvider
import org.meshtastic.ios.platform.IosFileService
import org.meshtastic.ios.platform.IosLocationRepository
import org.meshtastic.ios.platform.IosLocationService
import org.meshtastic.ios.platform.IosLockdownPassphraseStore
import org.meshtastic.ios.platform.IosNetworkMonitor
import org.meshtastic.ios.platform.IosPhoneLocationProvider
import org.meshtastic.ios.platform.IosReverseGeocoder
import org.meshtastic.ios.platform.IosSecurityKeyBackupStore
import org.meshtastic.ios.platform.IosServiceDiscovery
import org.meshtastic.ios.sensors.IosCompassHeadingProvider
import org.meshtastic.ios.sensors.IosMagneticFieldProvider
import org.meshtastic.ios.sensors.IosPhonePressureProvider
import org.meshtastic.ios.stub.IosBluetoothRepository
import org.meshtastic.ios.stub.IosDeviceAddressChangeHook
import org.meshtastic.ios.stub.IosDiscoveryExporter
import org.meshtastic.ios.stub.IosFirmwareUsbManager
import org.meshtastic.ios.stub.IosLocalNetworkAccess
import org.meshtastic.ios.stub.NoopAppWidgetUpdater
import org.meshtastic.ios.stub.NoopMeshWorkerManager
import org.meshtastic.ios.stub.NoopPlatformAnalytics

/**
 * Stubs for interfaces whose real implementation needs Android APIs (WorkManager, widgets), and the iOS bindings for
 * the rest (location, sensors, files, Keychain, Bonjour, firmware).
 */
@Suppress("TooManyFunctions")
@Module
class IosStubsModule {

    @Single fun platformAnalytics(): PlatformAnalytics = NoopPlatformAnalytics()

    @Single fun appWidgetUpdater(): AppWidgetUpdater = NoopAppWidgetUpdater()

    @Single fun meshWorkerManager(): MeshWorkerManager = NoopMeshWorkerManager()

    @Single
    fun meshLocationManager(locationRepository: LocationRepository): MeshLocationManager =
        IosMeshLocationManager(locationRepository)

    @Single fun locationRepository(): LocationRepository = IosLocationRepository()

    @Single fun compassHeadingProvider(): CompassHeadingProvider = IosCompassHeadingProvider()

    @Single fun phoneLocationProvider(): PhoneLocationProvider = IosPhoneLocationProvider()

    @Single fun magneticFieldProvider(): MagneticFieldProvider = IosMagneticFieldProvider()

    @Single
    fun cameraPoseProvider(): CameraPoseProvider = IosCameraPoseProvider {
        IosLocationClient.headings.map { it.accuracyDeg }
    }

    @Single fun phonePressureProvider(): PhonePressureProvider = IosPhonePressureProvider()

    @Single fun bluetoothRepository(): BluetoothRepository = IosBluetoothRepository()

    @Single fun networkMonitor(): NetworkMonitor = IosNetworkMonitor()

    @Single fun serviceDiscovery(): ServiceDiscovery = IosServiceDiscovery()

    @Single fun localNetworkAccess(): LocalNetworkAccess = IosLocalNetworkAccess()

    @Single fun deviceAddressChangeHook(): DeviceAddressChangeHook = IosDeviceAddressChangeHook()

    @Single fun fileService(): FileService = IosFileService()

    @Single fun locationService(): LocationService = IosLocationService()

    @Single fun reverseGeocoder(): ReverseGeocoder = IosReverseGeocoder()

    @Single fun discoveryExporter(): DiscoveryExporter = IosDiscoveryExporter()

    @Single fun lockdownPassphraseStore(): LockdownPassphraseStore = IosLockdownPassphraseStore()

    @Single fun securityKeyBackupStore(): SecurityKeyBackupStore = IosSecurityKeyBackupStore()

    @Single fun takCertificateStore(): TakCertificateStore = KeychainTakCertificateStore()

    @Single fun firmwareUsbManager(): FirmwareUsbManager = IosFirmwareUsbManager()

    @Single fun firmwareFileHandler(client: HttpClient): FirmwareFileHandler = IosFirmwareFileHandler(client)
}
