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
package org.meshtastic.feature.connections.domain.usecase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.koin.core.annotation.Single
import org.meshtastic.core.ble.MeshtasticBleDevice
import org.meshtastic.core.common.database.DatabaseManager
import org.meshtastic.core.datastore.RecentAddressesDataSource
import org.meshtastic.core.network.repository.DiscoveredService
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.feature.connections.model.DeviceListEntry
import org.meshtastic.feature.connections.model.DiscoveredDevices
import org.meshtastic.feature.connections.model.GetDiscoveredDevicesUseCase

/**
 * iOS binding for [GetDiscoveredDevicesUseCase]: the common use case without a USB data source, since iOS has no USB
 * host. The explicit `binds` is needed for the same reason as on JVM (the interface sits on the parent class).
 *
 * apk-plus137: iOS gives apps no list of bonded devices, so the Bluetooth radios this phone connected to
 * ([UiPrefs.connectedBleAddresses]) stand in for Android's bonded list: "show remembered devices" lists them when they
 * are off or out of range, and the selected one stays in the list while it is connected and no longer advertising.
 * Connecting to one needs no scan: Kable resolves a known CoreBluetooth identifier directly.
 */
@Single(binds = [GetDiscoveredDevicesUseCase::class])
class IosGetDiscoveredDevicesUseCase(
    recentAddressesDataSource: RecentAddressesDataSource,
    nodeRepository: NodeRepository,
    databaseManager: DatabaseManager,
    private val uiPrefs: UiPrefs,
) : CommonGetDiscoveredDevicesUseCase(recentAddressesDataSource, nodeRepository, databaseManager, usbScanner = null) {

    override fun invoke(
        showMock: Boolean,
        showReplay: Boolean,
        resolvedList: Flow<List<DiscoveredService>>,
    ): Flow<DiscoveredDevices> = combine(
        super.invoke(showMock, showReplay, resolvedList),
        uiPrefs.connectedBleAddresses,
        uiPrefs.rememberedBleNames,
    ) { devices, addresses, names ->
        devices.copy(bleDevices = addresses.map { DeviceListEntry.Ble(MeshtasticBleDevice(it, names[it])) })
    }
}
