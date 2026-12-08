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

import org.meshtastic.core.model.InterfaceId
import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceListEntryTest {
    @Test
    fun mock_uses_interface_id_prefix() {
        val entry = DeviceListEntry.Mock(name = "Test")

        assertEquals(InterfaceId.MOCK.id.toString(), entry.fullAddress)
    }

    @Test
    fun replay_uses_interface_id_prefix() {
        val entry = DeviceListEntry.Replay(name = "Test")

        assertEquals(InterfaceId.REPLAY.id.toString(), entry.fullAddress)
    }

    @Test
    fun an_ios_peripheral_id_is_shortened_for_display() {
        val entry = DeviceListEntry.Tcp(name = "Radio", fullAddress = "x3F2A9C1E-5B7D-4E08-9A6F-0C1D2E3F4A5B")

        assertEquals("3F2A9C1E…", entry.displayAddress)
    }

    @Test
    fun a_mac_and_an_ip_address_stay_whole() {
        assertEquals(
            "E8:FB:12:3C:9F:FE",
            DeviceListEntry.Tcp(name = "a", fullAddress = "xE8:FB:12:3C:9F:FE").displayAddress,
        )
        assertEquals("192.168.4.2", DeviceListEntry.Tcp(name = "b", fullAddress = "t192.168.4.2").displayAddress)
    }
}
