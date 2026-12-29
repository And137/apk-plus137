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
package org.meshtastic.core.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NodeIdInputTest {
    @Test
    fun `the shown form with an exclamation mark is hex`() {
        assertEquals(0xa1b2c3d4.toInt(), parseNodeIdInput("!a1b2c3d4"))
        assertEquals(0x1f, parseNodeIdInput(" !1F "))
    }

    @Test
    fun `eight digits without the mark are still hex`() {
        assertEquals(0x12345678, parseNodeIdInput("12345678"))
        assertEquals(0xdeadbeef.toInt(), parseNodeIdInput("DEADBEEF"))
    }

    @Test
    fun `other digit runs are the decimal node number`() {
        assertEquals(2_712_847_316.toUInt().toInt(), parseNodeIdInput("2712847316"))
        assertEquals(42, parseNodeIdInput("42"))
    }

    @Test
    fun `zero and broadcast and junk are refused`() {
        assertNull(parseNodeIdInput("!00000000"))
        assertNull(parseNodeIdInput("!ffffffff"))
        assertNull(parseNodeIdInput("!a1b2c3d4e"))
        assertNull(parseNodeIdInput("node"))
        assertNull(parseNodeIdInput(""))
        assertNull(parseNodeIdInput("!"))
    }
}
