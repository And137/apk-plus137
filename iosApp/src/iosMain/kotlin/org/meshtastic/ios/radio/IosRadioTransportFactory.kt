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
package org.meshtastic.ios.radio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.meshtastic.core.ble.BleConnectionFactory
import org.meshtastic.core.ble.BleScanner
import org.meshtastic.core.ble.BluetoothRepository
import org.meshtastic.core.di.CoroutineDispatchers
import org.meshtastic.core.model.DeviceType
import org.meshtastic.core.model.InterfaceId
import org.meshtastic.core.model.util.anonymize
import org.meshtastic.core.network.radio.BaseRadioTransportFactory
import org.meshtastic.core.network.radio.MockRadioTransport
import org.meshtastic.core.network.radio.TcpRadioTransport
import org.meshtastic.core.repository.RadioInterfaceService
import org.meshtastic.core.repository.RadioTransport
import org.meshtastic.core.repository.RadioTransportFactory
import org.meshtastic.ios.IosBuildConfig

/**
 * iOS [RadioTransportFactory]: the multiplatform BLE and TCP transports. iOS has no USB serial access for apps, so
 * there is no serial transport.
 *
 * Registered manually in [org.meshtastic.ios.di.IosRuntimeModule].
 */
class IosRadioTransportFactory(
    scanner: BleScanner,
    bluetoothRepository: BluetoothRepository,
    connectionFactory: BleConnectionFactory,
    dispatchers: CoroutineDispatchers,
) : BaseRadioTransportFactory(scanner, bluetoothRepository, connectionFactory, dispatchers) {

    override val supportedDeviceTypes: List<DeviceType> = listOf(DeviceType.TCP, DeviceType.BLE)

    // Same as desktop: Demo Mode is a debug-build feature, handy on the simulator, which has no Bluetooth.
    override val mockTransportEnabled: StateFlow<Boolean> = MutableStateFlow(IosBuildConfig.IS_DEBUG)

    /** No capture asset is bundled, and [createPlatformTransport] does not wire a replay address. */
    override val isReplayTransportAvailable: Boolean = false

    override fun createPlatformTransport(address: String, service: RadioInterfaceService): RadioTransport = when {
        address.startsWith(InterfaceId.MOCK.id) -> {
            MockRadioTransport(
                callback = service,
                scope = service.serviceScope,
                address = address.removePrefix(InterfaceId.MOCK.id.toString()),
            )
        }

        address.startsWith(InterfaceId.TCP.id) -> {
            TcpRadioTransport(
                callback = service,
                scope = service.serviceScope,
                dispatchers = dispatchers,
                address = address.removePrefix(InterfaceId.TCP.id.toString()),
            )
        }

        else -> error("Unsupported transport for address: ${address.anonymize()}")
    }
}
