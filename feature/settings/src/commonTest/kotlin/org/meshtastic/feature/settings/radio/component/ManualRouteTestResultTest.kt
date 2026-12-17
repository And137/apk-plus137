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

import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.fwplus.proto.RoutingTable
import org.meshtastic.fwplus.proto.RoutingTableEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ManualRouteTestResultTest {

    private fun answer(code: Int, alt: Int = 0, type: OnDemandType = OnDemandType.RESPONSE_MANUAL_ROUTE_TEST) =
        OnDemandResponse(
            response_type = type,
            routing_table =
            RoutingTable(
                routes = listOf(RoutingTableEntry(dest = 0x1234, confidence = code, backup_next_hop_node = alt)),
            ),
        )

    @Test
    fun `result codes map to outcomes`() {
        assertEquals(ManualRouteTestOutcome.WORKS, manualRouteTestResult(answer(0))?.outcome)
        assertEquals(ManualRouteTestOutcome.OTHER_HOP, manualRouteTestResult(answer(1, alt = 0x55))?.outcome)
        assertEquals(ManualRouteTestOutcome.NO_REPLY, manualRouteTestResult(answer(2))?.outcome)
        assertEquals(ManualRouteTestOutcome.NO_ENTRY, manualRouteTestResult(answer(3))?.outcome)
    }

    @Test
    fun `result carries the destination and the hop that worked`() {
        val result = manualRouteTestResult(answer(1, alt = 0x55))
        assertEquals(0x1234, result?.dest)
        assertEquals(0x55, result?.altHop)
    }

    @Test
    fun `other responses and empty answers are ignored`() {
        assertNull(manualRouteTestResult(answer(0, type = OnDemandType.RESPONSE_ROUTING_TABLE)))
        assertNull(manualRouteTestResult(OnDemandResponse(response_type = OnDemandType.RESPONSE_MANUAL_ROUTE_TEST)))
    }
}
