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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.Single
import org.meshtastic.core.common.di.ServiceScope
import org.meshtastic.core.common.util.nowSeconds
import org.meshtastic.core.fwplus.FwPlusPortNum
import org.meshtastic.core.fwplus.portNumValue
import org.meshtastic.core.model.MeshLog
import org.meshtastic.core.repository.MeshLogRepository
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.fwplus.proto.SenderCount
import org.meshtastic.fwplus.proto.SenderGroup
import org.meshtastic.fwplus.proto.SenderTable
import org.meshtastic.proto.MeshPacket
import org.meshtastic.proto.PortNum

/** One packet the node passed to the phone: when, from whom, and what kind (the firmware's group numbers). */
internal data class HeardPacket(
    val timeSec: Long,
    val from: Int,
    val group: Int,
    val port: Int = 0,
    val id: Int = 0,
    val to: Int = 0,
)

/** The kinds of packet in the sender table, numbered as the FW+ firmware numbers them. */
internal object SenderKind {
    const val TEXT = 0
    const val POSITION = 1
    const val NODEINFO = 2
    const val TELEMETRY = 3
    const val ROUTING = 4
    const val UNKNOWN = 5
    const val OTHER = 6
}

/**
 * What the app counted in the last two hours: the sender table and what our own node sent, as (port number, packets).
 */
data class AppCounted(val table: SenderTable = SenderTable(), val ownSent: List<Pair<Int, Int>> = emptyList())

private const val WINDOW_SECS = 2 * 3600L
private const val TOP = 3

/** The node feeds its own position and telemetry to the phone on a timer, apart from what it sends to the mesh. */
private val PHONE_COPY_KINDS = setOf(SenderKind.POSITION, SenderKind.TELEMETRY)
private const val MAX_EVENTS = 40_000
private const val ANY_PORT = -1

/** The app's own queries (on-demand statistics) and the admin chatter are not mesh traffic, so they are not counted. */
private fun isAppTraffic(port: Int?): Boolean = port == FwPlusPortNum.ON_DEMAND_APP || port == PortNum.ADMIN_APP.value

/** What the node and the app say to each other (settings, replies) never goes on the air. */
private fun isLocalTalk(packet: MeshPacket, myNum: Int?): Boolean = packet.from == myNum && packet.to == myNum

/** The kind of [port] as the sender table groups it; null port (the packet stayed encrypted) is "unknown". */
internal fun senderKindOf(port: PortNum?): Int = when (port) {
    null -> SenderKind.UNKNOWN

    PortNum.TEXT_MESSAGE_APP,
    PortNum.TEXT_MESSAGE_COMPRESSED_APP,
    -> SenderKind.TEXT

    PortNum.POSITION_APP -> SenderKind.POSITION

    PortNum.NODEINFO_APP -> SenderKind.NODEINFO

    PortNum.TELEMETRY_APP -> SenderKind.TELEMETRY

    PortNum.ROUTING_APP,
    PortNum.TRACEROUTE_APP,
    -> SenderKind.ROUTING

    else -> SenderKind.OTHER
}

/**
 * The sender table for the last two hours counted from [events], in the same shape the FW+ node answers with. The
 * window is the time since [startedSec] when that is under an hour, so a short collection is not passed off as a full
 * hour.
 */
internal fun buildSenderTable(
    events: List<HeardPacket>,
    nowSec: Long,
    startedSec: Long,
    ownNode: Int? = null,
): SenderTable {
    val since = nowSec - WINDOW_SECS
    val recent = events.filter { it.timeSec >= since }
    val others = recent.filter { it.from != ownNode }
    val groups =
        others
            .groupBy { it.group }
            .map { (group, packets) ->
                val counts = packets.groupingBy { it.from }.eachCount().entries.sortedByDescending { it.value }
                val top = counts.take(TOP).map { SenderCount(node_id = it.key, count = it.value) }
                SenderGroup(group = group, total = packets.size, top = top)
            }
    val window = (nowSec - startedSec).coerceIn(0L, WINDOW_SECS)
    val table = SenderTable(window_secs = window.toInt(), groups = groups)
    if (ownNode == null) return table
    val ownByGroup = recent.filter { it.from == ownNode }.groupingBy { it.group }.eachCount()
    return table.withOwn(ownNode, ownByGroup)
}

/** The packets our own node sent in the last two hours per port, most first. */
internal fun buildOwnSent(events: List<HeardPacket>, nowSec: Long, ownNode: Int?): List<Pair<Int, Int>> = events
    .filter { it.from == ownNode && it.timeSec >= nowSec - WINDOW_SECS }
    .groupingBy { it.port }
    .eachCount()
    .toList()
    .sortedByDescending { it.second }

/**
 * A packet this app sent to its node, from the log of outgoing packets: the node does not copy what the phone sent back
 * unless it is set to (the FW+ advanced packet viewer), so this is the only sure way to see it. The sender is filled in
 * later.
 */
internal fun heardFromSent(log: MeshLog): HeardPacket? {
    val packet = log.fromRadio.packet
    val data = packet?.decoded
    val port = data?.portNumValue
    // The log of our own node holds both what the phone sent and the copies the node feeds the phone itself
    // (telemetry, position, status), and the two cannot be told apart, so only what a person sends from the phone
    // counts.
    if (log.message_type != "Packet" || data == null || port !in SENT_FROM_PHONE_PORTS) return null
    return HeardPacket(
        timeSec = log.received_date / MILLIS_PER_SEC,
        from = 0,
        group = senderKindOf(data.portnum),
        port = port ?: 0,
        id = packet.id,
        to = packet.to,
    )
}

/**
 * The packets the node passed to the phone plus the ones the app sent, each packet once: a sent packet the node also
 * copied back (same id, from our node) is already among [heard].
 */
internal fun withSent(heard: List<HeardPacket>, sent: List<HeardPacket>, ownNode: Int?): List<HeardPacket> {
    if (ownNode == null) return heard
    val echoed = heard.filter { it.from == ownNode && it.id != 0 }.mapTo(HashSet()) { it.id }
    // What is addressed to the node itself (settings, queries) never goes on the air.
    val onAir = sent.filter { it.to != ownNode && (it.id == 0 || it.id !in echoed) }
    return heard + onAir.map { it.copy(from = ownNode) }
}

private const val MILLIS_PER_SEC = 1000L

/** What the phone sends on its own account: messages, positions it shares, node info, waypoints, traceroutes. */
private val SENT_FROM_PHONE_PORTS =
    setOf(
        PortNum.TEXT_MESSAGE_APP.value,
        PortNum.TEXT_MESSAGE_COMPRESSED_APP.value,
        PortNum.NODEINFO_APP.value,
        PortNum.WAYPOINT_APP.value,
        PortNum.TRACEROUTE_APP.value,
    )

/**
 * Counts, in the app, who the packets the connected node passes to the phone come from. This is the only sender table a
 * stock firmware can have: it covers just what the app saw while it was running, and it is the node's own view only.
 */
@Single
class SenderTracker(
    serviceRepository: ServiceRepository,
    private val nodeRepository: NodeRepository,
    meshLogRepository: MeshLogRepository,
    scope: ServiceScope,
) {
    private val sent = MutableStateFlow<List<HeardPacket>>(emptyList())
    private val events = MutableStateFlow<List<HeardPacket>>(emptyList())
    private val startedSec = nowSeconds

    private val _counted = MutableStateFlow(AppCounted())

    /** The counts as of the last [refresh]. */
    val counted: StateFlow<AppCounted> = _counted.asStateFlow()

    init {
        scope.launch { serviceRepository.meshPacketFlow.collect(::note) }
        scope.launch {
            meshLogRepository.getLogsFrom(MeshLog.NODE_NUM_LOCAL, ANY_PORT).collect { logs ->
                sent.value = logs.mapNotNull(::heardFromSent)
            }
        }
    }

    private fun note(packet: MeshPacket) {
        val from = packet.from
        val myNum = nodeRepository.myNodeInfo.value?.myNodeNum
        if (from == 0 || isAppTraffic(packet.decoded?.portNumValue) || isLocalTalk(packet, myNum)) return
        val now = nowSeconds
        val port = packet.decoded?.portnum
        val group = senderKindOf(port)
        if (from == myNum && group in PHONE_COPY_KINDS) return
        val heard = HeardPacket(now, from, group, port?.value ?: 0, packet.id)
        events.update { old -> (old.dropWhile { it.timeSec < now - WINDOW_SECS } + heard).takeLast(MAX_EVENTS) }
    }

    /** Recounts the table; the screen calls this on open and on refresh. */
    fun refresh() {
        val own = nodeRepository.myNodeInfo.value?.myNodeNum
        val now = nowSeconds
        val all = withSent(events.value, sent.value, own)
        _counted.value = AppCounted(buildSenderTable(all, now, startedSec, own), buildOwnSent(all, now, own))
    }
}
