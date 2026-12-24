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
package org.meshtastic.feature.settings.component

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.fwplus.FwPlusPortNum
import org.meshtastic.core.fwplus.hasNodeMod
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.core.model.fwPlusVersionOf
import org.meshtastic.core.model.messageChannelOfSlot
import org.meshtastic.core.repository.CommandSender
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.fwplus.proto.OnDemand
import org.meshtastic.fwplus.proto.OnDemandRequest
import org.meshtastic.fwplus.proto.OnDemandType
import kotlin.time.Duration.Companion.seconds

private const val STOP_TIMEOUT_MS = 5_000L
private const val RESPONSE_WAIT_SECONDS = 30
private val TICK = 1.seconds

/**
 * Asks a remotely administered node for its FW+ version over OnDemand when the app does not know whether it runs FW+
 * (no `hasNodemod` in its metadata, no FW+ firmware string, never answered OnDemand). The answer marks the node as FW+
 * (see MeshDataHandlerImpl), which lets the module list offer the FW+ screens. Asked once per screen visit; a refusal
 * is remembered per node until the node answers an OnDemand request, and a missing answer is reported.
 */
@KoinViewModel
class FwPlusVersionProbeViewModel(
    @InjectedParam private val destNum: Int,
    private val nodeRepository: NodeRepository,
    private val commandSender: CommandSender,
    private val uiPrefs: UiPrefs,
) : ViewModel() {

    private val handled = MutableStateFlow(false)
    private var waiting: Job? = null

    private val _noResponse = MutableStateFlow(false)

    private val _remainingSeconds = MutableStateFlow<Int?>(null)

    /** Seconds left to wait for the answer, counting down from 30; null when no request is pending. */
    val remainingSeconds: StateFlow<Int?> = _remainingSeconds.asStateFlow()

    /** True after a request the node did not answer in time, until the message is dismissed. */
    val noResponse: StateFlow<Boolean> = _noResponse.asStateFlow()

    /** True while the node's metadata is known, shows no sign of FW+, and the question was not answered or declined. */
    val shouldAsk: StateFlow<Boolean> =
        combine(nodeRepository.nodeDBbyNum, handled, uiPrefs.fwPlusVersionQueryDeclined) { nodes, done, declined ->
            val node = nodes[destNum]
            val metadata = node?.metadata
            !done &&
                destNum !in declined &&
                metadata != null &&
                !metadata.hasNodeMod &&
                fwPlusVersionOf(metadata.firmware_version) == null &&
                !node.fwPlusSeen &&
                node.fwPlusVersion == null
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    init {
        // An OnDemand answer overrides an earlier refusal: the node is FW+ now (for instance after being reflashed).
        viewModelScope.launch {
            nodeRepository.nodeDBbyNum.collect { nodes ->
                val node = nodes[destNum] ?: return@collect
                if (node.fwPlusSeen || node.fwPlusVersion != null) {
                    waiting?.cancel()
                    _remainingSeconds.value = null
                    if (destNum in uiPrefs.fwPlusVersionQueryDeclined.value) {
                        uiPrefs.setFwPlusVersionQueryDeclined(destNum, false)
                    }
                }
            }
        }
    }

    fun decline() {
        handled.value = true
        uiPrefs.setFwPlusVersionQueryDeclined(destNum, true)
    }

    /** Stops waiting for the answer; the node may still answer later and is then recognised as FW+. */
    fun cancelWaiting() {
        waiting?.cancel()
        _remainingSeconds.value = null
    }

    fun dismissNoResponse() {
        _noResponse.update { false }
    }

    fun ask() {
        handled.value = true
        val packet =
            DataPacket(
                to = NodeAddress.numToDefaultId(destNum),
                bytes = OnDemand(request = OnDemandRequest(OnDemandType.REQUEST_FW_PLUS_VERSION)).encodeByteString(),
                dataType = FwPlusPortNum.ON_DEMAND_APP,
                channel = messageChannelOfSlot(nodeRepository.nodeDBbyNum.value[destNum]?.channel ?: 0),
                wantAck = false,
            )
        viewModelScope.launch {
            safeCatching { commandSender.sendData(packet) }.onFailure { Logger.w(it) { "FW+ version request failed" } }
        }
        waiting?.cancel()
        waiting = viewModelScope.launch {
            _remainingSeconds.value = RESPONSE_WAIT_SECONDS
            repeat(RESPONSE_WAIT_SECONDS) {
                delay(TICK)
                _remainingSeconds.value = RESPONSE_WAIT_SECONDS - it - 1
            }
            _remainingSeconds.value = null
            val node = nodeRepository.nodeDBbyNum.value[destNum]
            if (node?.fwPlusSeen != true && node?.fwPlusVersion == null) _noResponse.value = true
        }
    }
}
