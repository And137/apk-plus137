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
package org.meshtastic.feature.firmware.ota

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies BLE-vs-WiFi target routing in [Esp32OtaUpdateHandler] — specifically that IPv6 literals route to WiFi. */
class Esp32OtaRoutingTest {

    @Test
    fun `MAC address is a BLE target`() {
        assertTrue(isBleTarget("AA:BB:CC:DD:EE:FF"))
        assertTrue(isBleTarget("00:11:22:33:44:55"))
    }

    @Test
    fun `iOS CoreBluetooth identifier is a BLE target`() {
        // iOS shows apps no MACs: a node connected over Bluetooth there is addressed by a UUID.
        assertTrue(isBleTarget("6A1F0C2E-3B4D-4E5F-8A9B-0C1D2E3F4A5B"))
        assertTrue(isBleTarget("6a1f0c2e-3b4d-4e5f-8a9b-0c1d2e3f4a5b"))
    }

    @Test
    fun `IPv4 address is not a BLE target`() {
        assertFalse(isBleTarget("192.168.1.100"))
    }

    @Test
    fun `IPv6 literal is not a BLE target`() {
        // The bug this guards: an IPv6 literal carries colons but must route to WiFi, not be mistaken for a MAC.
        assertFalse(isBleTarget("fe80::1"))
        assertFalse(isBleTarget("2001:db8::ff00:42:8329"))
    }

    @Test
    fun `hostname is not a BLE target`() {
        assertFalse(isBleTarget("meshtastic.local"))
    }
}
