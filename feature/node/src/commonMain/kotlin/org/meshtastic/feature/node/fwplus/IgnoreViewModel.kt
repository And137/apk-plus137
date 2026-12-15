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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.model.Node
import org.meshtastic.core.repository.CommandSender
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.proto.AdminMessage

/** Where one node is in "ignore on all nodes". */
enum class IgnoreStep {
    PENDING,
    SENDING,

    /** The first command had no ACK; it is sent once more before the next node. */
    RETRYING,
    DONE,
    FAILED,

    /** The node to ignore is the node asked: it cannot ignore itself. */
    SKIPPED,
}

data class IgnoreUiState(
    /** The node picked in the sender table, or null. */
    val selected: Int? = null,
    /** Result of "ignore locally" for [selected]: true done, false failed, null not tried yet. */
    val localResult: Boolean? = null,
    val allExpanded: Boolean = false,
    /** Admin nodes the user took out of the run; everything else in the list is ticked. */
    val unticked: Set<Int> = emptySet(),
    val steps: Map<Int, IgnoreStep> = emptyMap(),
    val running: Boolean = false,
)

/** True for a ticked node that has not been delivered to (or skipped) yet, so Start goes back to the failed ones. */
private fun IgnoreUiState.needsDelivery(nodeNum: Int): Boolean =
    nodeNum !in unticked && steps[nodeNum] != IgnoreStep.DONE && steps[nodeNum] != IgnoreStep.SKIPPED

/**
 * The nodes we hold an admin key for, our own first: [entries] are the "ourNode:node" pairs the app stored when a node
 * answered an admin-only OnDemand query, so only those that belong to [myNodeNum] count.
 */
internal fun adminTargets(myNodeNum: Int?, entries: Set<String>): List<Int> {
    if (myNodeNum == null) return emptyList()
    val remote =
        entries
            .mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2 && parts[0].toIntOrNull() == myNodeNum) parts[1].toIntOrNull() else null
            }
            .filter { it != myNodeNum }
            .distinct()
            .sorted()
    return listOf(myNodeNum) + remote
}

/**
 * Ignoring a node from the Stats tab: on the connected node ("locally") or, one after the other, on every node whose
 * admin key we hold. The delivery of each command is confirmed by the radio (`sendAdminAwait`).
 */
@KoinViewModel
class IgnoreViewModel(
    private val nodeRepository: NodeRepository,
    private val commandSender: CommandSender,
    private val radioController: RadioController,
    uiPrefs: UiPrefs,
) : ViewModel() {

    private val _state = MutableStateFlow(IgnoreUiState())
    val state: StateFlow<IgnoreUiState> = _state.asStateFlow()

    val nodes: StateFlow<Map<Int, Node>> = nodeRepository.nodeDBbyNum

    /** Our own node first, then the nodes that answered an admin-only query for our radio. */
    val adminNodes: StateFlow<List<Int>> =
        combine(nodeRepository.myNodeInfo, uiPrefs.onDemandAdminNodes) { info, entries ->
            adminTargets(info?.myNodeNum, entries)
        }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val myNodeNum: Int?
        get() = nodeRepository.myNodeInfo.value?.myNodeNum

    /** Picks [nodeNum] for ignoring; our own node cannot be picked. */
    fun select(nodeNum: Int) {
        if (nodeNum == myNodeNum || _state.value.running) return
        _state.update { it.copy(selected = nodeNum, localResult = null, steps = emptyMap()) }
    }

    fun clearSelection() {
        if (_state.value.running) return
        _state.update { IgnoreUiState(unticked = it.unticked) }
    }

    fun toggleAll() = _state.update { it.copy(allExpanded = !it.allExpanded) }

    fun setTicked(nodeNum: Int, ticked: Boolean) = _state.update {
        it.copy(unticked = if (ticked) it.unticked - nodeNum else it.unticked + nodeNum)
    }

    /** Takes [nodeNum] off the ignored nodes of the connected node. */
    fun unignore(nodeNum: Int) {
        viewModelScope.launch {
            safeCatching { radioController.setIgnored(nodeNum, false) }
                .onFailure { Logger.w(it) { "Un-ignoring a node failed" } }
        }
    }

    /** Adds the picked node to the ignored nodes of the connected node. */
    fun ignoreLocally() {
        val target = _state.value.selected ?: return
        val my = myNodeNum ?: return
        viewModelScope.launch {
            val done = ignoreOn(my, target)
            _state.update { it.copy(localResult = done) }
        }
    }

    /**
     * Sends the ignore command to the ticked admin nodes, one after the other, and records each delivery. A command
     * without an ACK is sent once more before the next node; a node that still did not confirm stays marked, and Start
     * again goes back to it (nodes already delivered are not asked again).
     */
    fun start() {
        val current = _state.value
        val target = current.selected
        val run = adminNodes.value.filter { current.needsDelivery(it) }
        if (target == null || current.running || run.isEmpty()) return
        _state.update { it.copy(running = true, steps = it.steps + run.associateWith { IgnoreStep.PENDING }) }
        viewModelScope.launch {
            run.forEach { admin -> deliver(admin, target) }
            _state.update { it.copy(running = false) }
        }
    }

    private suspend fun deliver(admin: Int, target: Int) {
        if (admin == target) {
            setStep(admin, IgnoreStep.SKIPPED)
            return
        }
        var done = false
        repeat(ATTEMPTS) { attempt ->
            if (!done) {
                setStep(admin, if (attempt == 0) IgnoreStep.SENDING else IgnoreStep.RETRYING)
                done = ignoreOn(admin, target)
            }
        }
        setStep(admin, if (done) IgnoreStep.DONE else IgnoreStep.FAILED)
    }

    private fun setStep(nodeNum: Int, step: IgnoreStep) = _state.update {
        it.copy(steps = it.steps + (nodeNum to step))
    }

    /** True when [admin] confirmed that [target] is now ignored there. */
    private suspend fun ignoreOn(admin: Int, target: Int): Boolean = safeCatching {
        val known = nodeRepository.nodeDBbyNum.value[target]
        if (admin == myNodeNum && known != null) {
            // The app's own node controller sends it and keeps the app's node list in step, as the node menu does.
            if (!known.isIgnored) radioController.setIgnored(target, true)
            true
        } else {
            commandSender.sendAdminAwait(admin) { AdminMessage.Builder().also { it.set_ignored_node = target }.build() }
        }
    }
        .onFailure { Logger.w(it) { "Ignoring a node on $admin failed" } }
        .getOrDefault(false)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** The command and one repeat when its ACK does not come. */
        const val ATTEMPTS = 2
    }
}
