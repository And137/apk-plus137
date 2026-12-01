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
package org.meshtastic.feature.settings.radio.component

import org.meshtastic.proto.Config
import org.meshtastic.proto.DeviceMetadata
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FwPlusPlatformOptionsTest {

    @Test
    fun `radio power follows the hardware catalog and falls back to Wi-Fi for unknown boards`() {
        val wifi = DeviceMetadata.Builder().also { it.hasWifi = true }.build()
        val noWifi = DeviceMetadata.Builder().also { it.hasWifi = false }.build()
        assertTrue(hasFwPlusRadioPower(isEsp32Hardware = true, metadata = noWifi))
        assertFalse(hasFwPlusRadioPower(isEsp32Hardware = false, metadata = wifi))
        assertTrue(hasFwPlusRadioPower(isEsp32Hardware = null, metadata = wifi))
        assertFalse(hasFwPlusRadioPower(isEsp32Hardware = null, metadata = noWifi))
        assertFalse(hasFwPlusRadioPower(isEsp32Hardware = null, metadata = null))
    }

    @Test
    fun `the UDP switch sets and clears only its own protocol flag`() {
        val other = 2
        val network = Config.NetworkConfig.Builder().also { it.enabled_protocols = other }.build()
        assertFalse(network.udpEnabled)
        val on = network.withUdp(true)
        assertTrue(on.udpEnabled)
        assertEquals(other or Config.NetworkConfig.ProtocolFlags.UDP_BROADCAST.value, on.enabled_protocols)
        assertEquals(other, on.withUdp(false).enabled_protocols)
    }
}
