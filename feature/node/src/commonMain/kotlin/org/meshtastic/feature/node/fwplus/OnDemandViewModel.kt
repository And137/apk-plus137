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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.ByteString
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.fwplus.FwPlusPortNum
import org.meshtastic.core.fwplus.portNumValue
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.FW_PLUS_ADMIN_ONDEMAND_MIN_VERSION
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.effectiveLongName
import org.meshtastic.core.model.fwPlusVersionOf
import org.meshtastic.core.model.util.decodeOrNull
import org.meshtastic.core.repository.CommandSender
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.fwplus.proto.OnDemand
import org.meshtastic.fwplus.proto.OnDemandRequest
import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.fwplus.proto.OnDemandType
import org.meshtastic.proto.MeshPacket
import kotlin.time.Duration.Companion.seconds

/** What the screen shows under one query button. */
sealed interface OnDemandResult {
    /**
     * Sent, answer not complete yet. For a multi-packet answer [receivedPackets] of [totalPackets] have arrived (both 0
     * until the first part), so the button can show that the node answers and how much is still on its way.
     */
    data class Waiting(val receivedPackets: Int = 0, val totalPackets: Int = 0) : OnDemandResult

    data object NoResponse : OnDemandResult

    /** The node's firmware does not answer this query (too old a FW+ build, or it answered UNKNOWN_TYPE). */
    data object NotSupported : OnDemandResult

    /** The node answers this query only to nodes whose key is among its admin keys (RESPONSE_NOT_AUTHORIZED). */
    data object NotAuthorized : OnDemandResult

    data class Received(
        val response: OnDemandResponse,
        val ping: PingMeasurement? = null,
        /** When the response arrived (epoch millis); ages in the response count back from here. */
        val receivedAtMillis: Long = 0L,
        /** Set when the wait ran out before every packet of a multi-packet answer arrived: what did arrive. */
        val partial: PartialPackets? = null,
    ) : OnDemandResult

    data class PartialPackets(val received: Int, val total: Int)
}

/** Round trip of a ping and how we heard the reply. */
data class PingMeasurement(
    val roundTripMillis: Long,
    /** Hops the reply travelled, or null when the packet did not say. */
    val hops: Int?,
    val rxRssi: Int,
    val rxSnr: Float,
)

/**
 * The remote refresh of backup next hops (OnDemand REQUEST_BACKUP_TRACE, FW+ 13719+): the node queues the destinations
 * and traces them itself, one at a time. It sends no answer, so only the requests sent and a refusal are shown.
 */
data class BackupTraceState(
    val sending: Boolean = false,
    val sent: Int = 0,
    val total: Int = 0,
    /** The node answered RESPONSE_NOT_AUTHORIZED: our key is not among its admin keys. */
    val refused: Boolean = false,
)

data class OnDemandUiState(
    /** The queries whose results are open; opening one keeps the others open (fw+ 137.7), the list scrolls. */
    val expanded: Set<OnDemandQuery> = emptySet(),
    val results: Map<OnDemandQuery, OnDemandResult> = emptyMap(),
    /** When each query may be sent again (epoch millis); before that a tap only shows or hides its last result. */
    val cooldownUntil: Map<OnDemandQuery, Long> = emptyMap(),
)

@Suppress("TooManyFunctions") // one screen's request, cooldown, reassembly and admin-key bookkeeping
@KoinViewModel
class OnDemandViewModel(
    @InjectedParam val destNum: Int,
    private val nodeRepository: NodeRepository,
    private val commandSender: CommandSender,
    serviceRepository: ServiceRepository,
    private val uiPrefs: UiPrefs,
) : ViewModel() {

    private val assembler = OnDemandAssembler()
    private val pendingSince = mutableMapOf<OnDemandQuery, Long>()

    /** When each query was last sent, to shorten running cooldowns once the node shows it holds our admin key. */
    private val lastSentAt = mutableMapOf<OnDemandQuery, Long>()
    private val timeouts = mutableMapOf<OnDemandQuery, Job>()

    /** The FW+ version the node reported in this session (OnDemand REQUEST_FW_PLUS_VERSION). */
    private var reportedFwPlusVersion: Int? = null

    /** Queries waiting for the node's FW+ version before they may be sent. */
    private val awaitingVersion = mutableSetOf<OnDemandQuery>()

    private val _state = MutableStateFlow(OnDemandUiState())
    val state: StateFlow<OnDemandUiState> = _state.asStateFlow()

    /** Our own node answers every query, admin key or not. */
    val isOwnNode: Boolean
        get() = destNum == nodeRepository.myNodeInfo.value?.myNodeNum

    private fun adminEntry(): String? = nodeRepository.myNodeInfo.value?.myNodeNum?.let { "$it:$destNum" }

    /**
     * The node answered an admin-only query for our radio before (stored until it refuses one): its admin-only queries
     * need no key hint and its waits are the admin ones.
     */
    val adminConfirmed: StateFlow<Boolean> =
        uiPrefs.onDemandAdminNodes
            .map { entries -> adminEntry() in entries }
            .stateIn(viewModelScope, SharingStarted.Eagerly, adminEntry() in uiPrefs.onDemandAdminNodes.value)

    private fun isAdminConfirmed(): Boolean = adminEntry()?.let { it in uiPrefs.onDemandAdminNodes.value } == true

    /** Known nodes, for naming node numbers in lists and the routing table. */
    val nodes: StateFlow<Map<Int, Node>> = nodeRepository.nodeDBbyNum

    val nodeName: StateFlow<String> =
        nodeRepository.nodeDBbyNum
            .map { it[destNum]?.effectiveLongName ?: NodeAddress.numToDefaultId(destNum) }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                NodeAddress.numToDefaultId(destNum),
            )

    private val _backupTrace = MutableStateFlow(BackupTraceState())
    val backupTrace: StateFlow<BackupTraceState> = _backupTrace.asStateFlow()
    private var backupTraceJob: Job? = null

    init {
        viewModelScope.launch {
            serviceRepository.meshPacketFlow.collect {
                onPacket(it)
                onBackupTraceRefusal(it)
            }
        }
    }

    /**
     * Asks the node to trace the route to each of [targets] (at most [BACKUP_TRACE_MAX], the size of its queue), so the
     * replies refresh their backup next hops. The requests go out [BACKUP_TRACE_SPACING] apart; the node needs one of
     * our keys among its admin keys and does the tracing by itself, 10.5 s apart.
     */
    fun requestBackupTrace(targets: List<Int>) {
        if (backupTraceJob?.isActive == true) return
        val list = targets.filter { it != 0 && it != destNum }.distinct().take(BACKUP_TRACE_MAX)
        if (list.isEmpty()) return
        _backupTrace.value = BackupTraceState(sending = true, total = list.size)
        backupTraceJob = viewModelScope.launch {
            try {
                list.forEachIndexed { index, target ->
                    val request =
                        OnDemandRequest(request_type = OnDemandType.REQUEST_BACKUP_TRACE, target_node = target)
                    val packet = onDemandPacket(OnDemand(request = request).encodeByteString())
                    safeCatching { commandSender.sendData(packet) }
                        .onFailure { Logger.w(it) { "OnDemand backup trace request failed" } }
                    _backupTrace.update { it.copy(sent = index + 1) }
                    if (index < list.lastIndex) delay(BACKUP_TRACE_SPACING)
                }
            } finally {
                _backupTrace.update { it.copy(sending = false) }
            }
        }
    }

    /** The node refuses the request when our key is not among its admin keys: it names the refused request. */
    private fun onBackupTraceRefusal(packet: MeshPacket) {
        if (!isFromTarget(packet)) return
        val payload = packet.decoded?.takeIf { it.portNumValue == FwPlusPortNum.ON_DEMAND_APP }?.payload
        val response = payload?.let { OnDemand.ADAPTER.decodeOrNull(it, Logger) }?.response
        if (
            response?.response_type == OnDemandType.RESPONSE_NOT_AUTHORIZED &&
            response.refused_request == OnDemandType.REQUEST_BACKUP_TRACE
        ) {
            _backupTrace.update { it.copy(refused = true) }
        }
    }

    private fun onDemandPacket(bytes: ByteString) = DataPacket(
        to = NodeAddress.numToDefaultId(destNum),
        bytes = bytes,
        dataType = FwPlusPortNum.ON_DEMAND_APP,
        channel = nodeRepository.nodeDBbyNum.value[destNum]?.channel ?: 0,
        wantAck = false,
    )

    /** Opens [query]'s result and sends the request; tapping an open query again closes only that one. */
    fun onQueryClicked(query: OnDemandQuery) {
        val current = _state.value
        val coolingDown = (current.cooldownUntil[query] ?: 0L) > nowMillis
        when {
            query in current.expanded && current.results[query] !is OnDemandResult.Waiting ->
                _state.update { it.copy(expanded = it.expanded - query) }

            // Already on its way (or waiting for the version answer): never a second request.
            current.results[query] is OnDemandResult.Waiting ->
                _state.update { it.copy(expanded = it.expanded + query) }

            // Still cooling down: show the last result again instead of loading the mesh with a repeat request.
            coolingDown && current.results[query] != null -> _state.update { it.copy(expanded = it.expanded + query) }

            else -> send(query)
        }
    }

    /**
     * Sends [query] for a screen that shows its result itself: unlike [onQueryClicked] it never closes the result, and
     * it does nothing while the query is on its way or cooling down after an answer.
     */
    fun load(query: OnDemandQuery) {
        val current = _state.value
        val coolingDown = (current.cooldownUntil[query] ?: 0L) > nowMillis && current.results[query] != null
        if (current.results[query] is OnDemandResult.Waiting || coolingDown) return
        send(query)
    }

    /** This session's FW+ version answer, else the version stored from an earlier answer, else the firmware string. */
    private fun knownFwPlusVersion(): Int? {
        val node = nodeRepository.nodeDBbyNum.value[destNum]
        return reportedFwPlusVersion ?: node?.fwPlusVersion ?: fwPlusVersionOf(node?.metadata?.firmware_version)
    }

    /**
     * Build 13713+ answers a node without one of its admin keys only after three times the wait. Until the node has
     * answered an admin-only query (which proves it holds our key), assume the longer wait; an unknown version is
     * treated as a new one.
     */
    private fun waitsAsNonAdmin(): Boolean {
        if (isAdminConfirmed()) return false
        val version = knownFwPlusVersion()
        return version == null || version >= FW_PLUS_ADMIN_ONDEMAND_MIN_VERSION
    }

    private fun send(query: OnDemandQuery) {
        val minVersion = query.minFwPlusVersion
        val version = knownFwPlusVersion()
        when {
            minVersion == null || (version != null && version >= minVersion) -> sendRequest(query)

            // A version from this session's FW_VERSION answer is authoritative; a stored one may predate an update, so
            // a too-old stored version is asked again below.
            reportedFwPlusVersion != null -> setResult(query, OnDemandResult.NotSupported, expand = true)

            else -> {
                // Ask for the version first; the query goes out once the answer allows it.
                awaitingVersion += query
                _state.update {
                    it.copy(expanded = it.expanded + query, results = it.results + (query to OnDemandResult.Waiting()))
                }
                if (OnDemandQuery.FW_VERSION !in pendingSince) sendRequest(OnDemandQuery.FW_VERSION, expand = false)
            }
        }
    }

    private fun setResult(query: OnDemandQuery, result: OnDemandResult, expand: Boolean = false) {
        _state.update {
            it.copy(
                expanded = if (expand) it.expanded + query else it.expanded,
                results = it.results + (query to result),
            )
        }
    }

    /** The FW_VERSION answer (or its absence) decides the queries that waited for it. */
    private fun onVersionKnown(version: Int?) {
        val waiting = awaitingVersion.toList()
        awaitingVersion.clear()
        waiting.forEach { query ->
            val minVersion = query.minFwPlusVersion ?: 0
            when {
                version == null -> setResult(query, OnDemandResult.NoResponse)

                // A short gap after the version answer keeps the request from meeting the tail of that exchange.
                version >= minVersion ->
                    viewModelScope.launch {
                        delay(FOLLOW_UP_DELAY)
                        sendRequest(query, expand = query in _state.value.expanded)
                    }

                else -> setResult(query, OnDemandResult.NotSupported)
            }
        }
    }

    private fun sendRequest(query: OnDemandQuery, expand: Boolean = true) {
        // NODES and NODES_DIRECT share a response type: only one of them may wait at a time.
        OnDemandQuery.entries.filter { it != query && it.response == query.response }.forEach { cancel(it) }
        assembler.reset(query.response)
        val sentAt = nowMillis
        pendingSince[query] = sentAt
        lastSentAt[query] = sentAt
        _state.update {
            it.copy(
                expanded = if (expand) it.expanded + query else it.expanded,
                results = it.results + (query to OnDemandResult.Waiting()),
                cooldownUntil =
                it.cooldownUntil + (query to sentAt + query.cooldownMillis(isOwnNode, waitsAsNonAdmin())),
            )
        }

        val packet = onDemandPacket(query.requestPayload())
        viewModelScope.launch {
            safeCatching { commandSender.sendData(packet) }
                .onFailure { Logger.w(it) { "OnDemand ${query.name} send failed" } }
        }
        armTimeout(query)
    }

    /** (Re)starts [query]'s wait; every part of a multi-packet answer restarts it, so a slow list is not cut short. */
    private fun armTimeout(query: OnDemandQuery) {
        timeouts[query]?.cancel()
        timeouts[query] = viewModelScope.launch {
            delay(RESPONSE_TIMEOUT)
            if (pendingSince.remove(query) != null) {
                // Some parts of a multi-packet answer may have come: show them rather than "no response".
                val partial = assembler.partial(query.response)
                assembler.reset(query.response)
                val result =
                    partial?.let {
                        OnDemandResult.Received(
                            response = it.response,
                            receivedAtMillis = nowMillis,
                            partial = OnDemandResult.PartialPackets(it.receivedPackets, it.totalPackets),
                        )
                    } ?: OnDemandResult.NoResponse
                _state.update { it.copy(results = it.results + (query to result)) }
                if (query == OnDemandQuery.FW_VERSION) onVersionKnown(null)
            }
        }
    }

    private fun cancel(query: OnDemandQuery) {
        timeouts.remove(query)?.cancel()
        if (pendingSince.remove(query) != null) {
            // Its answer can no longer arrive (the other query took the shared response type): close its card too.
            _state.update { it.copy(results = it.results - query, expanded = it.expanded - query) }
        }
    }

    private fun onPacket(packet: MeshPacket) {
        val (query, response) = completedResponse(packet) ?: return
        val sentAt = pendingSince.remove(query) ?: return
        timeouts.remove(query)?.cancel()
        when (response.response_type) {
            OnDemandType.UNKNOWN_TYPE -> setResult(query, OnDemandResult.NotSupported)

            OnDemandType.RESPONSE_NOT_AUTHORIZED -> {
                // A refusal ends the stored confirmation (our key or theirs changed): key hints and long waits return.
                nodeRepository.myNodeInfo.value?.myNodeNum?.let { uiPrefs.setOnDemandAdmin(it, destNum, false) }
                setResult(query, OnDemandResult.NotAuthorized)
            }

            else -> {
                if (query.needsAdminKey) onAdminConfirmed()
                onAnswered(packet, query, response, sentAt)
            }
        }
    }

    /**
     * An answered admin-only query proves the node holds our key. It is stored (key hints go away), and on a build that
     * limits others the short waits apply from now on, also to the cooldowns already running.
     */
    private fun onAdminConfirmed() {
        val myNum = nodeRepository.myNodeInfo.value?.myNodeNum
        if (isOwnNode || myNum == null || isAdminConfirmed()) return
        uiPrefs.setOnDemandAdmin(myNum, destNum, true)
        val version = knownFwPlusVersion()
        if (version == null || version < FW_PLUS_ADMIN_ONDEMAND_MIN_VERSION) return
        _state.update { state ->
            state.copy(
                cooldownUntil =
                state.cooldownUntil +
                    lastSentAt.map { (query, sentAt) -> query to sentAt + query.cooldownMillis(toOwnNode = false) },
            )
        }
    }

    private fun onAnswered(packet: MeshPacket, query: OnDemandQuery, response: OnDemandResponse, sentAt: Long) {
        val ping =
            if (query == OnDemandQuery.PING || query == OnDemandQuery.PING_ACK) {
                PingMeasurement(
                    roundTripMillis = nowMillis - sentAt,
                    hops = (packet.hop_start - packet.hop_limit).takeIf { packet.hop_start > 0 && it >= 0 },
                    rxRssi = packet.rx_rssi ?: 0,
                    rxSnr = packet.rx_snr,
                )
            } else {
                null
            }
        _state.update {
            it.copy(results = it.results + (query to OnDemandResult.Received(response, ping, nowMillis)))
        }
        if (query == OnDemandQuery.FW_VERSION) {
            reportedFwPlusVersion = response.fw_plus_version?.version_number
            onVersionKnown(reportedFwPlusVersion ?: 0)
        }
    }

    /** The pending query [packet] completes, with its (reassembled) response; null for anything else. */
    private fun completedResponse(packet: MeshPacket): Pair<OnDemandQuery, OnDemandResponse>? {
        val payload =
            packet.decoded?.takeIf { it.portNumValue == FwPlusPortNum.ON_DEMAND_APP && isFromTarget(packet) }?.payload
        val message = payload?.let { OnDemand.ADAPTER.decodeOrNull(it, Logger) }
        val response = message?.let(assembler::accept)
        if (response == null) message?.response?.response_type?.let(::showProgress)
        val query = response?.let { r ->
            OnDemandQuery.entries.firstOrNull { it.response == r.response_type && it in pendingSince }
                ?: unnamedAnswer(r)
        }
        return query?.let { it to checkNotNull(response) }
    }

    /** A part of a multi-packet answer of [type] arrived: the waiting query's button shows "received / total". */
    private fun showProgress(type: OnDemandType) {
        val progress = assembler.progress(type)
        val query = OnDemandQuery.entries.firstOrNull { it.response == type && it in pendingSince }
        if (progress != null && query != null) {
            setResult(query, OnDemandResult.Waiting(progress.first, progress.second))
            armTimeout(query)
        }
    }

    /**
     * Answers that name no query, matched to the one waiting that can get them: a firmware that does not know a request
     * answers UNKNOWN_TYPE, which from a FW+ node only version-gated queries meet; a refusal (RESPONSE_NOT_AUTHORIZED)
     * names the refused request from build 13713 and is always the routing table's on builds 13711 and 13712.
     */
    private fun unnamedAnswer(response: OnDemandResponse): OnDemandQuery? {
        val canGet: (OnDemandQuery) -> Boolean =
            when (response.response_type) {
                OnDemandType.UNKNOWN_TYPE -> { q ->
                    q.minFwPlusVersion != null
                }

                // Build 13713+ names the refused request; 13711/13712 refuse only the routing table.
                OnDemandType.RESPONSE_NOT_AUTHORIZED -> { q ->
                    if (response.refused_request == OnDemandType.UNKNOWN_TYPE) {
                        q == OnDemandQuery.ROUTING_TABLE
                    } else {
                        q.request == response.refused_request
                    }
                }

                else -> return null
            }
        return OnDemandQuery.entries.firstOrNull { canGet(it) && it in pendingSince }
    }

    // A request to our own node is answered over the phone link, where the reply may carry from = 0.
    private fun isFromTarget(packet: MeshPacket): Boolean {
        val myNum = nodeRepository.myNodeInfo.value?.myNodeNum
        return packet.from == destNum || (packet.from == 0 && destNum == myNum)
    }

    private companion object {
        val RESPONSE_TIMEOUT = 45.seconds
        val FOLLOW_UP_DELAY = 2.seconds
        const val STOP_TIMEOUT_MS = 5_000L
        const val BACKUP_TRACE_MAX = 32
        val BACKUP_TRACE_SPACING = 3.seconds
    }
}
