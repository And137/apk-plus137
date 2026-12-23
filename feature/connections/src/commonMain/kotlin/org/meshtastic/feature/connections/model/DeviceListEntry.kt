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
package org.meshtastic.feature.connections.model

import org.meshtastic.core.ble.BleDevice
import org.meshtastic.core.ble.MeshtasticBleConstants.BLE_NAME_PATTERN
import org.meshtastic.core.model.InterfaceId
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.util.anonymize

/** Interface for platform-specific USB data to avoid Android dependencies in common code. */
interface UsbDeviceData

/** A sealed class representing the different types of devices that can be displayed in the connections list. */
sealed class DeviceListEntry(
    open val name: String,
    open val fullAddress: String,
    open val bonded: Boolean,
    open val node: Node? = null,
) {
    val address: String
        get() = fullAddress.substring(1)

    /**
     * The address as the lists show it. iOS identifies a Bluetooth radio by a per-phone 36-character UUID instead of a
     * MAC; its first 8 characters tell radios apart without filling the line.
     */
    val displayAddress: String
        get() = displayDeviceAddress(address)

    abstract fun copy(node: Node?): DeviceListEntry

    override fun toString(): String =
        "DeviceListEntry(name=${name.anonymize}, addr=${address.anonymize}, bonded=$bonded, hasNode=${node != null})"

    data class Ble(
        val device: BleDevice,
        override val bonded: Boolean = device.isBonded,
        override val node: Node? = null,
        /**
         * The name this radio advertised before, for an advertisement that came without one or with only its start (iOS
         * can hand over "Me" of "Meshtastic_835c").
         */
        val rememberedName: String? = null,
    ) : DeviceListEntry(
        name =
        rememberedName?.takeIf { device.name == null || it.startsWith(device.name.orEmpty()) }
            ?: device.name
            ?: "unnamed-${device.address.take(SHORT_ID_LENGTH)}",
        fullAddress = "${InterfaceId.BLUETOOTH.id}${device.address}",
        bonded = bonded,
        node = node,
    ) {
        override fun copy(node: Node?): Ble =
            copy(device = device, bonded = bonded, node = node, rememberedName = rememberedName)
    }

    data class Usb(
        val usbData: UsbDeviceData,
        override val name: String,
        override val fullAddress: String,
        override val bonded: Boolean,
        override val node: Node? = null,
    ) : DeviceListEntry(name = name, fullAddress = fullAddress, bonded = bonded, node = node) {
        override fun copy(node: Node?): Usb =
            copy(usbData = usbData, name = name, fullAddress = fullAddress, bonded = bonded, node = node)
    }

    data class Tcp(override val name: String, override val fullAddress: String, override val node: Node? = null) :
        DeviceListEntry(name, fullAddress, true, node) {
        override fun copy(node: Node?): Tcp = copy(name = name, fullAddress = fullAddress, node = node)
    }

    data class Mock(override val name: String, override val node: Node? = null) :
        DeviceListEntry(name, InterfaceId.MOCK.id.toString(), true, node) {
        override fun copy(node: Node?): Mock = copy(name = name, node = node)
    }

    /** Debug-only virtual device that replays a bundled packet capture on-device (see `ReplayRadioTransport`). */
    data class Replay(override val name: String, override val node: Node? = null) :
        DeviceListEntry(name, InterfaceId.REPLAY.id.toString(), true, node) {
        override fun copy(node: Node?): Replay = copy(name = name, node = node)
    }
}

/** Matches names like Meshtastic_1234. */
private val bleNameRegex = Regex(BLE_NAME_PATTERN)

/** Returns the short name of the device if it's a Meshtastic device, otherwise null. */
fun BleDevice.getMeshtasticShortName(): String? = name?.let { bleNameRegex.find(it)?.groupValues?.get(1) }

/**
 * [address] as the connection screens show it: an iOS peripheral UUID cut to its first 8 characters, anything else
 * whole.
 */
internal fun displayDeviceAddress(address: String): String =
    if (IOS_PERIPHERAL_ID.matches(address)) "${address.take(SHORT_ID_LENGTH)}…" else address

private val IOS_PERIPHERAL_ID = Regex("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}")
private const val SHORT_ID_LENGTH = 8
