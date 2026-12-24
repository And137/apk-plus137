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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.fwplus.FwPlusPortNum
import org.meshtastic.core.fwplus.portNumValue
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.messageChannelOfSlot
import org.meshtastic.core.model.util.decodeOrNull
import org.meshtastic.core.repository.CommandSender
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.fwplus.proto.NodeEntry
import org.meshtastic.fwplus.proto.OnDemand
import org.meshtastic.fwplus.proto.OnDemandRequest
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.proto.MeshPacket
import kotlin.time.Duration.Companion.seconds

/** A direct neighbor of the configured node, from its OnDemand "direct nodes" answer. */
data class ManualRouteNeighbor(val nodeNum: Int, val name: String?, val snr: Float, val rssi: Int)

sealed interface NeighborsState {
    data object Idle : NeighborsState

    /** Asked; [neighbors] holds the parts of a multi-packet answer that arrived so far. */
    data class Waiting(val neighbors: List<ManualRouteNeighbor>) : NeighborsState

    data class Received(val neighbors: List<ManualRouteNeighbor>, val complete: Boolean) : NeighborsState

    data object NoResponse : NeighborsState
}

/**
 * Asks the node being configured for its direct neighbors (OnDemand REQUEST_NODES_DIRECT_ONLINE), so the manual next
 * hop screen can offer them as next hops. The list stays while the entries are edited.
 */
@KoinViewModel
class ManualRoutesNeighborsViewModel(
    @InjectedParam private val destNum: Int,
    private val commandSender: CommandSender,
    private val nodeRepository: NodeRepository,
    serviceRepository: ServiceRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<NeighborsState>(NeighborsState.Idle)
    val state: StateFlow<NeighborsState> = _state.asStateFlow()

    /** Known nodes, to name destinations and next hops. */
    val nodes: StateFlow<Map<Int, Node>> = nodeRepository.nodeDBbyNum

    private val _canAskAt = MutableStateFlow(0L)

    /** When the node answers the next request (epoch millis); FW+ limits repeated OnDemand requests. */
    val canAskAt: StateFlow<Long> = _canAskAt.asStateFlow()

    private val parts = mutableMapOf<Int, List<NodeEntry>>()
    private var expectedParts = 0
    private var timeout: Job? = null

    private val isOwnNode: Boolean
        get() = destNum == nodeRepository.myNodeInfo.value?.myNodeNum

    init {
        viewModelScope.launch { serviceRepository.meshPacketFlow.collect(::onPacket) }
    }

    fun request() {
        if (_state.value is NeighborsState.Waiting || nowMillis < _canAskAt.value) return
        parts.clear()
        expectedParts = 0
        _state.value = NeighborsState.Waiting(emptyList())
        _canAskAt.value = nowMillis + (if (isOwnNode) OWN_NODE_COOLDOWN else REMOTE_COOLDOWN).inWholeMilliseconds
        val request = OnDemand(request = OnDemandRequest(request_type = OnDemandType.REQUEST_NODES_DIRECT_ONLINE))
        val packet =
            DataPacket(
                to = NodeAddress.numToDefaultId(destNum),
                bytes = request.encodeByteString(),
                dataType = FwPlusPortNum.ON_DEMAND_APP,
                channel = messageChannelOfSlot(nodeRepository.nodeDBbyNum.value[destNum]?.channel ?: 0),
                wantAck = false,
            )
        viewModelScope.launch {
            safeCatching { commandSender.sendData(packet) }
                .onFailure { Logger.w(it) { "Direct neighbors request failed" } }
        }
        timeout?.cancel()
        timeout = viewModelScope.launch {
            delay(RESPONSE_TIMEOUT)
            if (_state.value is NeighborsState.Waiting) {
                _state.value =
                    if (parts.isEmpty()) {
                        NeighborsState.NoResponse
                    } else {
                        NeighborsState.Received(merged(), complete = false)
                    }
            }
        }
    }

    /** [packet] as a part of the direct nodes answer from the configured node, or null for anything else. */
    private fun neighborsPart(packet: MeshPacket): OnDemand? {
        val myNum = nodeRepository.myNodeInfo.value?.myNodeNum
        val fromTarget = packet.from == destNum || (packet.from == 0 && destNum == myNum)
        return packet.decoded
            ?.takeIf { fromTarget && it.portNumValue == FwPlusPortNum.ON_DEMAND_APP }
            ?.let { OnDemand.ADAPTER.decodeOrNull(it.payload, Logger) }
            ?.takeIf { it.response?.response_type == OnDemandType.RESPONSE_NODES_ONLINE }
    }

    private fun onPacket(packet: MeshPacket) {
        if (_state.value !is NeighborsState.Waiting) return
        val message = neighborsPart(packet) ?: return
        val response = checkNotNull(message.response)
        val index = message.packet_index ?: 1
        expectedParts = maxOf(expectedParts, message.packet_total ?: 1)
        parts[index] = response.node_list?.node_list.orEmpty()
        if (parts.size >= expectedParts) {
            timeout?.cancel()
            _state.value = NeighborsState.Received(merged(), complete = true)
        } else {
            _state.value = NeighborsState.Waiting(merged())
        }
    }

    private fun merged(): List<ManualRouteNeighbor> = parts.keys
        .sorted()
        .flatMap { parts.getValue(it) }
        .distinctBy { it.node_id }
        .map { entry ->
            ManualRouteNeighbor(
                nodeNum = entry.node_id,
                name = entry.long_name.ifBlank { entry.short_name }.ifBlank { null },
                snr = entry.snr,
                rssi = entry.rx_rssi,
            )
        }
        .sortedByDescending { it.snr }

    private companion object {
        val RESPONSE_TIMEOUT = 60.seconds
        val OWN_NODE_COOLDOWN = 5.seconds

        // FW+ answers a node holding its admin key again after 55 s for lists (remote admin needs that key).
        val REMOTE_COOLDOWN = 60.seconds
    }
}
