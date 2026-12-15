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

import org.meshtastic.core.model.noiseFloorOrNull
import org.meshtastic.fwplus.proto.NodeStats
import org.meshtastic.fwplus.proto.NoiseFloorHistory
import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.proto.Telemetry

private const val NOISE_WINDOW_SECS = 24L * 3600L

/** The telemetry packets that carry the node's own LocalStats, oldest first. */
private fun List<Telemetry>.localStatsReadings() = filter { it.local_stats != null }.sortedBy { it.time }

/**
 * The noise floor history of a stock node, from the LocalStats it reports to the phone, in the form the FW+ answer has
 * so the same chart draws it. Null when no reading is known.
 */
internal fun noiseFloorFromTelemetry(telemetry: List<Telemetry>, nowSec: Long): OnDemandResponse? {
    val points =
        telemetry
            .localStatsReadings()
            .mapNotNull { t -> t.local_stats?.noiseFloorOrNull?.let { it to (nowSec - t.time) } }
            .filter { (_, age) -> age in 0..NOISE_WINDOW_SECS }
            .reversed()
    if (points.isEmpty()) return null
    return OnDemandResponse(
        response_type = OnDemandType.RESPONSE_NOISE_FLOOR_HISTORY,
        noise_floor_history =
        NoiseFloorHistory(noise_floor = points.map { it.first }, age_secs = points.map { it.second.toInt() }),
    )
}

/**
 * The node statistics of a stock node, from its latest LocalStats telemetry, in the form the FW+ answer has. Null when
 * the node has not reported any yet.
 */
internal fun nodeStatsFromTelemetry(telemetry: List<Telemetry>): OnDemandResponse? {
    val s = telemetry.localStatsReadings().lastOrNull()?.local_stats ?: return null
    return OnDemandResponse(
        response_type = OnDemandType.RESPONSE_NODE_STATS,
        node_stats =
        NodeStats(
            channel_utilization = s.channel_utilization,
            air_util_tx = s.air_util_tx,
            uptime_seconds = s.uptime_seconds,
            num_packets_tx = s.num_packets_tx,
            num_packets_rx = s.num_packets_rx,
            num_packets_rx_bad = s.num_packets_rx_bad,
            num_online_nodes = s.num_online_nodes,
            num_total_nodes = s.num_total_nodes,
            num_rx_dupe = s.num_rx_dupe,
            num_tx_relay = s.num_tx_relay,
            num_tx_relay_canceled = s.num_tx_relay_canceled,
        ),
    )
}
