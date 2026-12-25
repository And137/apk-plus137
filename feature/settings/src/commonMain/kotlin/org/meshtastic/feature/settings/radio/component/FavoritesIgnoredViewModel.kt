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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.fwplus.FwPlusPortNum
import org.meshtastic.core.fwplus.hasNodeMod
import org.meshtastic.core.fwplus.portNumValue
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.FW_PLUS_FAVORITE_ANY_NODE_MIN_VERSION
import org.meshtastic.core.model.FW_PLUS_NODE_ID_LISTS_MIN_VERSION
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.fwPlusVersionOf
import org.meshtastic.core.model.messageChannelOfSlot
import org.meshtastic.core.model.util.decodeOrNull
import org.meshtastic.core.repository.CommandSender
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.fwplus.proto.FloodPenalty
import org.meshtastic.fwplus.proto.NodeIdLists
import org.meshtastic.fwplus.proto.OnDemand
import org.meshtastic.fwplus.proto.OnDemandRequest
import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.proto.AdminMessage
import org.meshtastic.proto.DeviceMetadata
import org.meshtastic.proto.MeshPacket
import kotlin.time.Duration.Companion.seconds

enum class NodeListKind {
    FAVORITE,
    IGNORED,
}

/** The configured node's lists as it last reported them, with our confirmed changes applied since. */
data class FavoritesIgnoredLists(
    val favorites: List<Int> = emptyList(),
    val ignored: List<Int> = emptyList(),
    val floodPenalties: List<FloodPenalty> = emptyList(),
) {
    fun ids(kind: NodeListKind): List<Int> = if (kind == NodeListKind.FAVORITE) favorites else ignored

    fun with(kind: NodeListKind, nodeNum: Int, member: Boolean): FavoritesIgnoredLists {
        val updated = ids(kind).filter { it != nodeNum } + listOfNotNull(nodeNum.takeIf { member })
        return if (kind == NodeListKind.FAVORITE) copy(favorites = updated) else copy(ignored = updated)
    }
}

sealed interface NodeListsState {
    data object Idle : NodeListsState

    /** Asked; [received] of [total] packets are in (total 0 until the first one arrives). */
    data class Waiting(val received: Int, val total: Int) : NodeListsState

    data class Received(val complete: Boolean) : NodeListsState

    data object NoResponse : NodeListsState

    /** A remote node refused: our key is not among its admin keys. */
    data object NotAuthorized : NodeListsState
}

/** The last add or remove sent from the screen, until the node confirms it or not. */
data class NodeListChange(val kind: NodeListKind, val nodeNum: Int, val member: Boolean, val confirmed: Boolean?)

/**
 * The connected node's lists as the app holds them: the node sends its whole node list with the favorite and ignored
 * flags at connection, and the node menu keeps those flags in step. Stock firmware has no other way to give its lists.
 */
internal fun localNodeLists(nodes: Map<Int, Node>, myNodeNum: Int?): FavoritesIgnoredLists = FavoritesIgnoredLists(
    favorites = nodes.values.filter { it.isFavorite && it.num != myNodeNum }.map { it.num },
    ignored = nodes.values.filter { it.isIgnored }.map { it.num },
)

/** Whether the node sends its whole favorite and ignored lists (FW+ 13716 and newer); stock firmware cannot. */
internal fun sendsNodeIdLists(metadata: DeviceMetadata?): Boolean {
    val fwPlusVersion = fwPlusVersionOf(metadata?.firmware_version) ?: 0
    return metadata?.hasNodeMod == true && fwPlusVersion >= FW_PLUS_NODE_ID_LISTS_MIN_VERSION
}

/**
 * Whether the node marks any node as favorite (FW+ 13729 and newer). Older FW+, stock firmware and a node whose version
 * is not known yet mark only a node in their node list, and confirm the change for any other node all the same.
 */
internal fun marksAnyFavorite(metadata: DeviceMetadata?): Boolean = metadata?.hasNodeMod == true &&
    (fwPlusVersionOf(metadata.firmware_version) ?: 0) >= FW_PLUS_FAVORITE_ANY_NODE_MIN_VERSION

/** Joins the parts of an OnDemand NodeIdLists answer the firmware split over several packets. */
internal fun mergeNodeIdLists(parts: Collection<NodeIdLists>): FavoritesIgnoredLists = FavoritesIgnoredLists(
    favorites = parts.flatMap { it.favorite_ids }.distinct(),
    ignored = parts.flatMap { it.ignored_ids }.distinct(),
    floodPenalties = parts.flatMap { it.flood_penalties }.distinctBy { it.node_id },
)

/**
 * The favorite and ignored lists of the node being configured, changed one node at a time with the stock admin messages
 * (set/remove favorite and ignored). FW+ 13716 and newer sends its whole lists over OnDemand REQUEST_NODE_ID_LISTS; for
 * the connected node on other firmware the screen shows [localLists].
 */
@KoinViewModel
class FavoritesIgnoredViewModel(
    @InjectedParam private val destNum: Int,
    private val commandSender: CommandSender,
    private val radioController: RadioController,
    private val nodeRepository: NodeRepository,
    serviceRepository: ServiceRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<NodeListsState>(NodeListsState.Idle)
    val state: StateFlow<NodeListsState> = _state.asStateFlow()

    private val _lists = MutableStateFlow<FavoritesIgnoredLists?>(null)

    /** Null until the node has answered once. */
    val lists: StateFlow<FavoritesIgnoredLists?> = _lists.asStateFlow()

    private val _change = MutableStateFlow<NodeListChange?>(null)
    val change: StateFlow<NodeListChange?> = _change.asStateFlow()

    /** Known nodes, to name list entries and to suggest nodes while typing. */
    val nodes: StateFlow<Map<Int, Node>> = nodeRepository.nodeDBbyNum

    /** The connected node's lists from the app's copy of its node list (see [localNodeLists]). */
    val localLists: StateFlow<FavoritesIgnoredLists> =
        nodeRepository.nodeDBbyNum
            .map { localNodeLists(it, nodeRepository.myNodeInfo.value?.myNodeNum) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FavoritesIgnoredLists())

    private val _canAskAt = MutableStateFlow(0L)

    /** When the node answers the next request (epoch millis); FW+ limits repeated OnDemand list requests. */
    val canAskAt: StateFlow<Long> = _canAskAt.asStateFlow()

    private val parts = mutableMapOf<Int, NodeIdLists>()
    private var expectedParts = 0
    private var timeout: Job? = null

    val isOwnNode: Boolean
        get() = destNum == nodeRepository.myNodeInfo.value?.myNodeNum

    init {
        viewModelScope.launch { serviceRepository.meshPacketFlow.collect(::onPacket) }
    }

    fun request() {
        if (_state.value is NodeListsState.Waiting || nowMillis < _canAskAt.value) return
        parts.clear()
        expectedParts = 0
        _state.value = NodeListsState.Waiting(received = 0, total = 0)
        _canAskAt.value = nowMillis + (if (isOwnNode) OWN_NODE_COOLDOWN else REMOTE_COOLDOWN).inWholeMilliseconds
        val request = OnDemand(request = OnDemandRequest(request_type = OnDemandType.REQUEST_NODE_ID_LISTS))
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
                .onFailure { Logger.w(it) { "Favorite and ignored lists request failed" } }
        }
        armTimeout()
    }

    /** Adds [nodeNum] to the [kind] list on the node ([member]) or removes it. */
    fun setMember(kind: NodeListKind, nodeNum: Int, member: Boolean) {
        if (_change.value?.confirmed == null && _change.value != null) return
        _change.value = NodeListChange(kind, nodeNum, member, confirmed = null)
        viewModelScope.launch {
            val confirmed = safeCatching {
                send(kind, nodeNum, member)
            }
                .onFailure { Logger.w(it) { "Favorite/ignored change failed" } }
                .getOrDefault(false)
            if (confirmed) _lists.value = (_lists.value ?: FavoritesIgnoredLists()).with(kind, nodeNum, member)
            _change.value = NodeListChange(kind, nodeNum, member, confirmed)
        }
    }

    /**
     * Removes every node in [items] from its list, one after the other (the node takes one change at a time). Stops at
     * the first change the node does not confirm; those done stay done.
     */
    fun removeMembers(items: List<Pair<NodeListKind, Int>>) {
        if (items.isEmpty() || (_change.value != null && _change.value?.confirmed == null)) return
        viewModelScope.launch {
            for ((kind, nodeNum) in items) {
                _change.value = NodeListChange(kind, nodeNum, false, confirmed = null)
                val confirmed = safeCatching {
                    send(kind, nodeNum, false)
                }
                    .onFailure { Logger.w(it) { "Favorite/ignored change failed" } }
                    .getOrDefault(false)
                if (confirmed) _lists.value = (_lists.value ?: FavoritesIgnoredLists()).with(kind, nodeNum, false)
                _change.value = NodeListChange(kind, nodeNum, false, confirmed)
                if (!confirmed) break
            }
        }
    }

    private suspend fun send(kind: NodeListKind, nodeNum: Int, member: Boolean): Boolean {
        val known = nodeRepository.nodeDBbyNum.value[nodeNum]
        val localFlag = known?.let { if (kind == NodeListKind.FAVORITE) it.isFavorite else it.isIgnored }
        // Our own node and a node the app knows: the app's node controller sends the change and updates the app's own
        // copy (node list, hidden messages) as the node menu does. It sends only when the app's flag differs.
        if (isOwnNode && localFlag != null && localFlag != member) {
            if (kind == NodeListKind.FAVORITE) {
                radioController.setFavorite(nodeNum, member)
            } else {
                radioController.setIgnored(nodeNum, member)
            }
            return true
        }
        return commandSender.sendAdminAwait(destNum) {
            AdminMessage.Builder()
                .also { b ->
                    when {
                        kind == NodeListKind.FAVORITE && member -> b.set_favorite_node = nodeNum
                        kind == NodeListKind.FAVORITE -> b.remove_favorite_node = nodeNum
                        member -> b.set_ignored_node = nodeNum
                        else -> b.remove_ignored_node = nodeNum
                    }
                }
                .build()
        }
    }

    private fun armTimeout() {
        timeout?.cancel()
        timeout = viewModelScope.launch {
            delay(RESPONSE_TIMEOUT)
            if (_state.value is NodeListsState.Waiting) {
                _state.value = if (parts.isEmpty()) NodeListsState.NoResponse else NodeListsState.Received(false)
            }
        }
    }

    /** [packet] as an OnDemand answer from the configured node, or null for anything else. */
    private fun answerFromTarget(packet: MeshPacket): OnDemand? {
        val myNum = nodeRepository.myNodeInfo.value?.myNodeNum
        val fromTarget = packet.from == destNum || (packet.from == 0 && destNum == myNum)
        return packet.decoded
            ?.takeIf { fromTarget && it.portNumValue == FwPlusPortNum.ON_DEMAND_APP }
            ?.let { OnDemand.ADAPTER.decodeOrNull(it.payload, Logger) }
    }

    private fun onPacket(packet: MeshPacket) {
        val message = answerFromTarget(packet)?.takeIf { _state.value is NodeListsState.Waiting }
        val response = message?.response ?: return
        when {
            response.response_type == OnDemandType.RESPONSE_NOT_AUTHORIZED &&
                response.refused_request == OnDemandType.REQUEST_NODE_ID_LISTS -> {
                timeout?.cancel()
                _state.value = NodeListsState.NotAuthorized
            }

            response.response_type == OnDemandType.RESPONSE_NODE_ID_LISTS -> onListsPart(message, response)
        }
    }

    private fun onListsPart(message: OnDemand, response: OnDemandResponse) {
        expectedParts = maxOf(expectedParts, message.packet_total ?: 1)
        parts[message.packet_index ?: 1] = response.node_id_lists ?: NodeIdLists()
        _lists.value = mergeNodeIdLists(parts.keys.sorted().map { parts.getValue(it) })
        if (parts.size >= expectedParts) {
            timeout?.cancel()
            _state.value = NodeListsState.Received(complete = true)
        } else {
            _state.value = NodeListsState.Waiting(received = parts.size, total = expectedParts)
            armTimeout() // each part restarts the wait, as a long list arrives packet by packet
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        val RESPONSE_TIMEOUT = 60.seconds
        val OWN_NODE_COOLDOWN = 5.seconds

        // FW+ answers a node holding its admin key again after 55 s for lists.
        val REMOTE_COOLDOWN = 60.seconds
    }
}
