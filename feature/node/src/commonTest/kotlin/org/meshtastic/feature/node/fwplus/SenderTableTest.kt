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
package org.meshtastic.feature.node.fwplus

import org.meshtastic.fwplus.proto.OnDemand
import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.fwplus.proto.SenderCount
import org.meshtastic.fwplus.proto.SenderGroup
import org.meshtastic.fwplus.proto.SenderTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SenderTableTest {

    private fun group(number: Int, total: Int, vararg counts: Int) = SenderGroup(
        group = number,
        total = total,
        top = counts.mapIndexed { i, c -> SenderCount(node_id = i + 1, count = c) },
    )

    @Test
    fun shareIsAWholePercentAndNeverOver100() {
        assertEquals(25, sharePercent(25, 100))
        assertEquals(100, sharePercent(150, 100))
        assertEquals(0, sharePercent(5, 0))
    }

    @Test
    fun aLoudSenderWithEnoughPacketsIsFlagged() {
        assertTrue(group(0, total = 100, 60, 20, 10).isDominated())
    }

    @Test
    fun aSmallShareOrAFewPacketsAreNotFlagged() {
        assertFalse(group(0, total = 100, 30, 30, 20).isDominated())
        assertFalse(group(0, total = 20, 15, 3).isDominated())
        assertFalse(group(0, total = 0).isDominated())
    }

    @Test
    fun groupsComeOutInTheFirmwaresOrder() {
        val table = SenderTable(groups = listOf(group(5, 1), group(0, 1), group(3, 1)))
        assertEquals(listOf(0, 3, 5), table.orderedGroups().map { it.group })
    }

    @Test
    fun aSenderTableSplitOverPacketsIsJoinedByTheAssembler() {
        fun packet(index: Int, vararg groups: SenderGroup) = OnDemand(
            packet_index = index,
            packet_total = 2,
            response =
            OnDemandResponse(
                response_type = OnDemandType.RESPONSE_SENDER_TABLE,
                sender_table = SenderTable(window_secs = 900, groups = groups.toList()),
            ),
        )

        val assembler = OnDemandAssembler()
        assertEquals(null, assembler.accept(packet(2, group(4, 10, 6))))
        val joined = assembler.accept(packet(1, group(0, 50, 40, 5)))
        val table = assertNotNull(joined?.sender_table)
        assertEquals(900, table.window_secs)
        assertEquals(listOf(0, 4), table.orderedGroups().map { it.group })
    }

    @Test
    fun theSenderTableIsAnOpenMultiPacketQueryWithALongWaitForOthers() {
        val query = OnDemandQuery.SENDER_TABLE
        assertFalse(query.needsAdminKey)
        assertTrue(query.multiPacket)
        assertEquals(0L, query.cooldownMillis(toOwnNode = true))
        assertEquals(
            ON_DEMAND_NON_ADMIN_MULTI_PACKET_COOLDOWN_MS,
            query.cooldownMillis(toOwnNode = false, nonAdmin = true),
        )
        assertEquals(ON_DEMAND_MULTI_PACKET_COOLDOWN_MS, query.cooldownMillis(toOwnNode = false))
        assertEquals(OnDemandType.REQUEST_SENDER_TABLE, query.request)
    }
}
