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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.fwplus.FwPlusPortNum
import org.meshtastic.core.fwplus.portNumValue
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.messageChannelOfSlot
import org.meshtastic.core.model.util.decodeOrNull
import org.meshtastic.core.repository.CommandSender
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.fwplus.proto.OnDemand
import org.meshtastic.fwplus.proto.OnDemandRequest
import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.proto.MeshPacket
import kotlin.time.Duration.Companion.seconds

/**
 * The two tests the node runs with the same mechanism (a traceroute per destination from its own trace queue, an answer
 * when the reply is back or has timed out): of the permanent manual next hops (FW+ 13723) and of the backup next hops
 * (FW+ 13724).
 */
enum class RouteTestKind(val request: OnDemandType, val response: OnDemandType) {
    MANUAL(OnDemandType.REQUEST_MANUAL_ROUTE_TEST, OnDemandType.RESPONSE_MANUAL_ROUTE_TEST),
    BACKUP(OnDemandType.REQUEST_BACKUP_ROUTE_TEST, OnDemandType.RESPONSE_BACKUP_ROUTE_TEST),
}

/** What a test of one route found (FW+ 13723, RESPONSE_MANUAL_ROUTE_TEST; 13724, RESPONSE_BACKUP_ROUTE_TEST). */
enum class ManualRouteTestOutcome {
    /** The trace went out through the main hop (the manual one) and came back: that route works. */
    WORKS,

    /**
     * The trace went out through another hop ([ManualRouteTestResult.altHop]); for a backup test it is saved as the
     * backup.
     */
    OTHER_HOP,

    /** No reply to the trace: the destination may be off, or the hop does not work. */
    NO_REPLY,

    /** The node holds no permanent entry for the destination (the list on screen is out of date). */
    NO_ENTRY,
}

data class ManualRouteTestResult(val dest: Int, val outcome: ManualRouteTestOutcome, val altHop: Int)

data class ManualRouteTestState(
    val running: Boolean = false,
    val sent: Int = 0,
    val total: Int = 0,
    val results: Map<Int, ManualRouteTestResult> = emptyMap(),
    /** Destinations asked and not answered yet. */
    val pending: Set<Int> = emptySet(),
    /** The node answered RESPONSE_NOT_AUTHORIZED: our key is not among its admin keys. */
    val refused: Boolean = false,
    /** Nothing came back before the wait ran out: a node with an older FW+ build, or no connection. */
    val noAnswer: Boolean = false,
)

/** The outcome of a test answer, from the result code the node puts in the entry's confidence field. */
internal fun manualRouteTestResult(response: OnDemandResponse): ManualRouteTestResult? {
    val entry =
        response.routing_table?.routes?.firstOrNull()?.takeIf {
            RouteTestKind.entries.any { kind -> response.response_type == kind.response }
        }
    return entry?.let { ManualRouteTestResult(it.dest, outcomeOf(it.confidence), it.backup_next_hop_node) }
}

private fun outcomeOf(code: Int): ManualRouteTestOutcome = when (code) {
    RESULT_WORKS -> ManualRouteTestOutcome.WORKS
    RESULT_OTHER_HOP -> ManualRouteTestOutcome.OTHER_HOP
    RESULT_NO_REPLY -> ManualRouteTestOutcome.NO_REPLY
    else -> ManualRouteTestOutcome.NO_ENTRY
}

private const val RESULT_WORKS = 0
private const val RESULT_OTHER_HOP = 1
private const val RESULT_NO_REPLY = 2

/**
 * Asks the node being configured to test its next hops ([kind]: the permanent manual ones, OnDemand
 * REQUEST_MANUAL_ROUTE_TEST, FW+ 13723, or the backup ones, REQUEST_BACKUP_ROUTE_TEST, FW+ 13724): for each destination
 * it sends a traceroute and answers when the reply is back or has timed out. What to do with a route that does not
 * answer is left to the screen.
 */
@KoinViewModel
class ManualRouteTestViewModel(
    @InjectedParam private val destNum: Int,
    @InjectedParam private val kind: RouteTestKind,
    private val commandSender: CommandSender,
    private val nodeRepository: NodeRepository,
    serviceRepository: ServiceRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ManualRouteTestState())
    val state: StateFlow<ManualRouteTestState> = _state.asStateFlow()

    private var sendJob: Job? = null
    private var watchdog: Job? = null

    init {
        viewModelScope.launch { serviceRepository.meshPacketFlow.collect(::onPacket) }
    }

    fun start(destinations: List<Int>) {
        val list = destinations.filter { it != 0 && it != destNum }.distinct().take(MAX_TESTS)
        if (sendJob?.isActive == true || list.isEmpty()) return
        _state.value = ManualRouteTestState(running = true, total = list.size, pending = list.toSet())
        sendJob = viewModelScope.launch {
            try {
                list.forEachIndexed { index, dest ->
                    val request = OnDemandRequest(request_type = kind.request, target_node = dest)
                    val packet =
                        DataPacket(
                            to = NodeAddress.numToDefaultId(destNum),
                            bytes = OnDemand(request = request).encodeByteString(),
                            dataType = FwPlusPortNum.ON_DEMAND_APP,
                            channel = messageChannelOfSlot(nodeRepository.nodeDBbyNum.value[destNum]?.channel ?: 0),
                            wantAck = false,
                        )
                    safeCatching { commandSender.sendData(packet) }
                        .onFailure { Logger.w(it) { "Route test request ($kind) failed" } }
                    _state.update { it.copy(sent = index + 1) }
                    if (index < list.lastIndex) delay(TRACE_SPACING)
                }
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
        watchdog?.cancel()
        watchdog = viewModelScope.launch {
            // The node traces one destination per 15 s and waits up to 90 s for each reply.
            delay(TRACE_SPACING * list.size + REPLY_WAIT)
            _state.update { it.copy(noAnswer = it.results.isEmpty() && !it.refused, pending = emptySet()) }
        }
    }

    private fun onPacket(packet: MeshPacket) {
        val myNum = nodeRepository.myNodeInfo.value?.myNodeNum
        val fromTarget = packet.from == destNum || (packet.from == 0 && destNum == myNum)
        packet.decoded
            ?.takeIf { fromTarget && it.portNumValue == FwPlusPortNum.ON_DEMAND_APP }
            ?.let { OnDemand.ADAPTER.decodeOrNull(it.payload, Logger) }
            ?.response
            ?.let(::onResponse)
    }

    private fun onResponse(response: OnDemandResponse) {
        val refused =
            response.response_type == OnDemandType.RESPONSE_NOT_AUTHORIZED && response.refused_request == kind.request
        val result = manualRouteTestResult(response)?.takeIf { response.response_type == kind.response }
        when {
            refused -> _state.update { it.copy(refused = true, pending = emptySet()) }

            result != null ->
                _state.update {
                    it.copy(results = it.results + (result.dest to result), pending = it.pending - result.dest)
                }
        }
    }

    private companion object {
        const val MAX_TESTS = 32
        val TRACE_SPACING = 15.seconds
        val REPLY_WAIT = 100.seconds
    }
}
