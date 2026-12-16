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

import org.meshtastic.core.model.MeshLog
import org.meshtastic.fwplus.proto.SenderCount
import org.meshtastic.fwplus.proto.SenderGroup
import org.meshtastic.fwplus.proto.SenderTable
import org.meshtastic.proto.Data
import org.meshtastic.proto.FromRadio
import org.meshtastic.proto.LocalStats
import org.meshtastic.proto.MeshPacket
import org.meshtastic.proto.PortNum
import org.meshtastic.proto.Telemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private fun reading(time: Int, noise_floor: Int = 0, num_packets_rx: Int = 0): Telemetry = Telemetry.Builder()
    .also {
        it.time = time
        it.local_stats =
            LocalStats.Builder()
                .also { stats ->
                    stats.noise_floor = noise_floor
                    stats.num_packets_rx = num_packets_rx
                }
                .build()
    }
    .build()

class StockStatsTest {
    @Test
    fun portsFallIntoTheFirmwareGroups() {
        assertEquals(SenderKind.TEXT, senderKindOf(PortNum.TEXT_MESSAGE_APP))
        assertEquals(SenderKind.ROUTING, senderKindOf(PortNum.TRACEROUTE_APP))
        assertEquals(SenderKind.UNKNOWN, senderKindOf(null))
        assertEquals(SenderKind.OTHER, senderKindOf(PortNum.STORE_FORWARD_APP))
    }

    @Test
    fun senderTableCountsTheLoudestFirstAndDropsOldPackets() {
        val now = 10_000L
        val events =
            listOf(
                HeardPacket(now - 8000, 9, SenderKind.TEXT),
                HeardPacket(now - 10, 1, SenderKind.TEXT),
                HeardPacket(now - 20, 2, SenderKind.TEXT),
                HeardPacket(now - 30, 2, SenderKind.TEXT),
                HeardPacket(now - 40, 3, SenderKind.POSITION),
            )
        val table = buildSenderTable(events, now, startedSec = now - 600)
        assertEquals(600, table.window_secs)
        assertEquals(listOf(SenderKind.TEXT, SenderKind.POSITION), table.groups.map { it.group })
        val text = table.groups.first()
        assertEquals(3, text.total)
        assertEquals(listOf(2, 1), text.top.map { it.node_id })
        assertEquals(2, text.top.first().count)
    }

    @Test
    fun ownNodeIsRankedInOnlyWhenItIsLoud() {
        val now = 10_000L

        fun heard(from: Int, count: Int) = List(count) { HeardPacket(now - 10, from, SenderKind.TELEMETRY) }
        val others = heard(1, 5) + heard(2, 4) + heard(3, 3) + heard(4, 2)
        val quiet = buildSenderTable(others + heard(99, 1), now, now - 600, ownNode = 99).groups.single()
        assertEquals(listOf(1, 2, 3, 99), quiet.top.map { it.node_id })
        val loud = buildSenderTable(others + heard(99, 10), now, now - 600, ownNode = 99).groups.single()
        assertEquals(listOf(99, 1, 2, 3), loud.top.map { it.node_id })
        assertEquals(24, loud.total)
    }

    @Test
    fun firmwareOwnCountsRankTheNodeInWithoutDroppingOthers() {
        val telemetry =
            SenderGroup(
                group = SenderKind.TELEMETRY,
                total = 20,
                own = 8,
                top = listOf(SenderCount(node_id = 1, count = 9), SenderCount(node_id = 2, count = 6)),
            )
        val text =
            SenderGroup(group = SenderKind.TEXT, total = 5, own = 2, top = listOf(SenderCount(node_id = 1, count = 5)))
        val position =
            SenderGroup(group = SenderKind.POSITION, total = 3, top = listOf(SenderCount(node_id = 1, count = 3)))
        val table = SenderTable(groups = listOf(telemetry, text, position))
        val ranked = table.withFirmwareOwn(77)
        val ranking = ranked.groups.first { it.group == SenderKind.TELEMETRY }
        assertEquals(listOf(1, 77, 2), ranking.top.map { it.node_id })
        assertEquals(28, ranking.total)
        // Fewer packets than the quietest listed sender: the node closes the list.
        assertEquals(listOf(1, 77), ranked.groups.first { it.group == SenderKind.TEXT }.top.map { it.node_id })
        // Nothing sent: the group stays as it was.
        assertEquals(listOf(1), ranked.groups.first { it.group == SenderKind.POSITION }.top.map { it.node_id })
        assertEquals(table, table.withFirmwareOwn(null))
    }

    @Test
    fun ownPacketsAreCountedPerPort() {
        val now = 10_000L
        val events =
            listOf(
                HeardPacket(now - 1, 7, 3, 67),
                HeardPacket(now - 2, 7, 3, 67),
                HeardPacket(now - 3, 7, 1, 3),
                HeardPacket(now - 3, 8, 1, 3),
            )
        assertEquals(listOf(67 to 2, 3 to 1), buildOwnSent(events, now, 7))
    }

    @Test
    fun windowIsAtMostTwoHours() {
        assertEquals(7200, buildSenderTable(emptyList(), 100_000L, 0L).window_secs)
    }

    @Test
    fun noiseFloorIsBuiltFromLocalStatsAndSkipsMissingReadings() {
        val now = 100_000L
        val telemetry =
            listOf(
                reading((now - 600).toInt(), noise_floor = -110),
                reading((now - 300).toInt(), noise_floor = 0),
                reading((now - 100).toInt(), noise_floor = -105),
            )
        val history = assertNotNull(noiseFloorFromTelemetry(telemetry, now)?.noise_floor_history)
        assertEquals(listOf(-105, -110), history.noise_floor)
        assertEquals(listOf(100, 600), history.age_secs)
        assertNull(noiseFloorFromTelemetry(emptyList(), now))
    }

    @Test
    fun nodeStatsUseTheLatestLocalStats() {
        val telemetry =
            listOf(
                reading(100, num_packets_rx = 5),
                reading(200, num_packets_rx = 9),
            )
        assertEquals(9, nodeStatsFromTelemetry(telemetry)?.node_stats?.num_packets_rx)
        assertNull(nodeStatsFromTelemetry(emptyList()))
    }

    private fun packetOn(port: PortNum, id: Int): MeshPacket = MeshPacket.Builder()
        .also { packet ->
            packet.id = id
            packet.decoded = Data.Builder().also { it.portnum = port }.build()
        }
        .build()

    @Test
    fun packetsTheAppSentAreCountedButItsOwnQueriesAreNot() {
        fun sent(port: PortNum, type: String = "Packet") = MeshLog(
            uuid = "u",
            message_type = type,
            received_date = 5_000,
            raw_message = "",
            fromRadio = FromRadio.Builder().also { it.packet = packetOn(port, 7) }.build(),
        )
        assertEquals(
            HeardPacket(5, 0, SenderKind.ROUTING, PortNum.TRACEROUTE_APP.value, 7),
            heardFromSent(sent(PortNum.TRACEROUTE_APP)),
        )
        assertNull(heardFromSent(sent(PortNum.ADMIN_APP)))
        // The node's own telemetry and position copies are logged with the phone's own packets: not counted.
        assertNull(heardFromSent(sent(PortNum.TELEMETRY_APP)))
        assertNull(heardFromSent(sent(PortNum.POSITION_APP)))
        assertNull(heardFromSent(sent(PortNum.TRACEROUTE_APP, type = "NodeInfo")))
    }

    @Test
    fun aSentPacketTheNodeCopiedBackIsCountedOnce() {
        val sent =
            listOf(HeardPacket(5, 0, SenderKind.ROUTING, 70, id = 7), HeardPacket(6, 0, SenderKind.TEXT, 1, id = 8))
        val echo = HeardPacket(5, 99, SenderKind.ROUTING, 70, id = 7)
        val merged = withSent(listOf(echo), sent, ownNode = 99)
        assertEquals(listOf(7, 8), merged.map { it.id })
        assertEquals(listOf(99, 99), merged.map { it.from })
        assertEquals(listOf(7, 8), withSent(emptyList(), sent, ownNode = 99).map { it.id })
        // A packet addressed to our own node (a setting, a query) is not on the air.
        val local = listOf(HeardPacket(5, 0, SenderKind.OTHER, 278, id = 9, to = 99))
        assertEquals(emptyList(), withSent(emptyList(), local, ownNode = 99))
    }
}
