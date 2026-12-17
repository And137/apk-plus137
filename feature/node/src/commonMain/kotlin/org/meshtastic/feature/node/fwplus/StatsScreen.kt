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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.annotation.KoinViewModel
import org.koin.core.parameter.parametersOf
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.common.util.nowSeconds
import org.meshtastic.core.model.Node
import org.meshtastic.core.repository.MeshLogRepository
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_od_air_activity
import org.meshtastic.core.resources.fwplus_od_node_stats
import org.meshtastic.core.resources.fwplus_od_noise_floor
import org.meshtastic.core.resources.fwplus_od_port_counters
import org.meshtastic.core.resources.fwplus_od_rx_avg_time
import org.meshtastic.core.resources.fwplus_od_rx_history
import org.meshtastic.core.resources.fwplus_od_sender_table
import org.meshtastic.core.resources.stats_connect_first
import org.meshtastic.core.resources.stats_needs_fwplus
import org.meshtastic.core.resources.stats_no_telemetry
import org.meshtastic.core.resources.stats_noise_from_app
import org.meshtastic.core.resources.stats_refresh
import org.meshtastic.core.resources.stats_stock_only_fwplus
import org.meshtastic.core.resources.stats_title
import org.meshtastic.core.ui.component.MainAppBar
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.Refresh
import org.meshtastic.fwplus.proto.OnDemandResponse
import org.meshtastic.proto.Telemetry

private const val STOP_TIMEOUT_MS = 5_000L

/** The charts of the node's OnDemand screen, in the order they are shown after the sender table. */
private val CHART_QUERIES =
    listOf(
        OnDemandQuery.NOISE_FLOOR,
        OnDemandQuery.RX_HISTORY,
        OnDemandQuery.RX_AVG_TIME,
        OnDemandQuery.AIR_ACTIVITY,
        OnDemandQuery.PORT_COUNTERS,
    )

private val OnDemandQuery.sectionTitle: StringResource
    get() =
        when (this) {
            OnDemandQuery.NOISE_FLOOR -> Res.string.fwplus_od_noise_floor
            OnDemandQuery.RX_HISTORY -> Res.string.fwplus_od_rx_history
            OnDemandQuery.RX_AVG_TIME -> Res.string.fwplus_od_rx_avg_time
            OnDemandQuery.AIR_ACTIVITY -> Res.string.fwplus_od_air_activity
            else -> Res.string.fwplus_od_port_counters
        }

/** Which node the Stats tab asks: the one the phone is connected to. */
@KoinViewModel
class StatsViewModel(
    nodeRepository: NodeRepository,
    meshLogRepository: MeshLogRepository,
    private val senderTracker: SenderTracker,
) : ViewModel() {
    /** What the app counted itself: the only sender table a stock node has, and a comparison for a FW+ node. */
    internal val appCounted: StateFlow<AppCounted> = senderTracker.counted

    /** The node's own statistics from the LocalStats telemetry it sends, for a node that cannot answer OnDemand. */
    val telemetry: StateFlow<List<Telemetry>> =
        nodeRepository.myNodeInfo
            .map { it?.myNodeNum }
            .flatMapLatest { num -> if (num == null) flowOf(emptyList()) else meshLogRepository.getTelemetryFrom(num) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    fun refreshAppCounted() = senderTracker.refresh()

    val myNodeNum: StateFlow<Int?> =
        nodeRepository.myNodeInfo
            .map { it?.myNodeNum }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                nodeRepository.myNodeInfo.value?.myNodeNum,
            )
}

/**
 * The Stats tab (FW+ 13720): the connected node's own counters (OnDemand node statistics) and the loudest senders of
 * the last two hours per kind of packet (OnDemand sender table).
 */
@Composable
fun StatsScreen(modifier: Modifier = Modifier, hostViewModel: StatsViewModel = koinViewModel()) {
    val destNum by hostViewModel.myNodeNum.collectAsStateWithLifecycle()
    val telemetry by hostViewModel.telemetry.collectAsStateWithLifecycle()
    val appCounted by hostViewModel.appCounted.collectAsStateWithLifecycle()
    destNum?.let { StatsContent(it, telemetry, appCounted, hostViewModel::refreshAppCounted, modifier) }
        ?: StatsNotConnected(modifier)
}

@Composable
private fun StatsNotConnected(modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { StatsAppBar(onRefresh = null) }) { padding ->
        Text(
            stringResource(Res.string.stats_connect_first),
            modifier = Modifier.padding(padding).padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun StatsContent(
    destNum: Int,
    telemetry: List<Telemetry>,
    appCounted: AppCounted,
    onRefreshCounts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = koinViewModel<OnDemandViewModel>(key = "stats-$destNum") { parametersOf(destNum) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()
    val center = nodes[destNum]
    // A stock node cannot answer OnDemand, so it is not asked; its numbers come from the telemetry it reports.
    val fwPlus = center?.looksFwPlus == true
    val refresh = {
        onRefreshCounts()
        if (fwPlus) {
            viewModel.load(OnDemandQuery.NODE_STATS)
            viewModel.load(OnDemandQuery.SENDER_TABLE)
            CHART_QUERIES.forEach(viewModel::load)
        }
    }
    DisposableEffect(destNum, fwPlus) {
        refresh()
        onDispose {}
    }
    val ignoreViewModel = koinViewModel<IgnoreViewModel>()
    val ignoredNodes = remember(nodes) { nodes.values.filter { it.isIgnored }.sortedBy { it.num }.map { it.num } }
    val senderTable = (state.results[OnDemandQuery.SENDER_TABLE] as? OnDemandResult.Received)?.response?.sender_table
    val penalties = senderTable?.flood_penalties.orEmpty()
    val ignoreState by ignoreViewModel.state.collectAsStateWithLifecycle()
    val adminNodes by ignoreViewModel.adminNodes.collectAsStateWithLifecycle()
    val ignoreActions =
        remember(ignoreViewModel) {
            IgnoreActions(
                onClear = ignoreViewModel::clearSelection,
                onIgnoreLocally = ignoreViewModel::ignoreLocally,
                onToggleAll = ignoreViewModel::toggleAll,
                onTick = ignoreViewModel::setTicked,
                onStart = ignoreViewModel::start,
            )
        }

    Scaffold(modifier = modifier, topBar = { StatsAppBar(onRefresh = refresh) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // A FW+ build from before the sender table has none to show: the app's own count stands alone then.
            if (fwPlus && state.results[OnDemandQuery.SENDER_TABLE] !is OnDemandResult.NotSupported) {
                item {
                    StatsSection(Res.string.fwplus_od_sender_table) {
                        StatsResult(OnDemandQuery.SENDER_TABLE, state, nodes, center, ignoreViewModel::select)
                    }
                }
            }
            if (fwPlus) senderTable?.let { table -> item { FirmwareOwnSection(table) } }
            item { AppCountedSection(appCounted, nodes, destNum, ignoreViewModel::select) }
            item { IgnoreCard(ignoreState, nodes, adminNodes, ignoreActions) }
            item { PenaltyCard(ignoredNodes, penalties, nodes, ignoreViewModel::unignore) }
            if (fwPlus) {
                fwPlusItems(state, nodes, center, telemetry)
            } else {
                stockItems(telemetry, nodes, center)
            }
        }
    }
}

/** The charts and counters of a FW+ node: the node's own answers, with the app's noise history beside the node's. */
private fun LazyListScope.fwPlusItems(
    state: OnDemandUiState,
    nodes: Map<Int, Node>,
    center: Node?,
    telemetry: List<Telemetry>,
) {
    CHART_QUERIES.forEach { query ->
        // A node that cannot answer the noise history (an older FW+ build) has no chart of its own: only the app's one
        // is shown, not the same telemetry twice.
        val noNodeNoise = query == OnDemandQuery.NOISE_FLOOR && state.results[query] is OnDemandResult.NotSupported
        if (!noNodeNoise) {
            item(key = query) {
                StatsSection(query.sectionTitle) {
                    StatsResult(query, state, nodes, center, fallback = telemetryResponse(query, telemetry))
                }
            }
        }
        // The node keeps its own, denser noise history; the app's log of what the node reported comes
        // after.
        if (query == OnDemandQuery.NOISE_FLOOR) {
            item(key = "noise-app") {
                StatsSection(Res.string.stats_noise_from_app) {
                    StockResult(query, telemetryResponse(query, telemetry), nodes, center)
                }
            }
        }
    }
    item {
        StatsSection(Res.string.fwplus_od_node_stats) {
            StatsResult(
                OnDemandQuery.NODE_STATS,
                state,
                nodes,
                center,
                fallback = telemetryResponse(OnDemandQuery.NODE_STATS, telemetry),
            )
        }
    }
}

/** One query's result; a node whose firmware cannot answer gets one short sentence instead of the OnDemand wording. */
@Composable
private fun StatsResult(
    query: OnDemandQuery,
    state: OnDemandUiState,
    nodes: Map<Int, Node>,
    center: Node?,
    onSelectNode: ((Int) -> Unit)? = null,
    fallback: OnDemandResponse? = null,
) {
    val result = state.results[query]
    if (result is OnDemandResult.NotSupported && fallback != null) {
        // An older FW+ build that cannot answer: what the node reported over the mesh stands in.
        StockResult(query, fallback, nodes, center)
    } else if (result is OnDemandResult.NotSupported) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(Res.string.stats_needs_fwplus),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    } else {
        ResultCard(query, result, nodes, center, onSelectNode)
    }
}

@Composable
internal fun StatsSection(title: StringResource, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun StatsAppBar(onRefresh: (() -> Unit)?) {
    MainAppBar(
        title = stringResource(Res.string.stats_title),
        ourNode = null,
        showNodeChip = false,
        canNavigateUp = false,
        onNavigateUp = {},
        actions = {
            if (onRefresh != null) {
                IconButton(onClick = onRefresh) {
                    Icon(MeshtasticIcons.Refresh, contentDescription = stringResource(Res.string.stats_refresh))
                }
            }
        },
        onClickChip = {},
    )
}

/** What a stock node offers: the noise floor and the counters from its LocalStats telemetry. */
private fun telemetryResponse(query: OnDemandQuery, telemetry: List<Telemetry>): OnDemandResponse? = when (query) {
    OnDemandQuery.NOISE_FLOOR -> noiseFloorFromTelemetry(telemetry, nowSeconds)
    OnDemandQuery.NODE_STATS -> nodeStatsFromTelemetry(telemetry)
    else -> null
}

private fun LazyListScope.stockItems(telemetry: List<Telemetry>, nodes: Map<Int, Node>, center: Node?) {
    val noise = noiseFloorFromTelemetry(telemetry, nowSeconds)
    val stats = nodeStatsFromTelemetry(telemetry)
    item {
        StatsSection(Res.string.stats_noise_from_app) {
            StockResult(OnDemandQuery.NOISE_FLOOR, noise, nodes, center)
        }
    }
    item {
        StatsSection(Res.string.fwplus_od_node_stats) { StockResult(OnDemandQuery.NODE_STATS, stats, nodes, center) }
    }
    item {
        Text(stringResource(Res.string.stats_stock_only_fwplus), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StockResult(query: OnDemandQuery, response: OnDemandResponse?, nodes: Map<Int, Node>, center: Node?) {
    if (response == null) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(Res.string.stats_no_telemetry),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    } else {
        ResultCard(query, OnDemandResult.Received(response, receivedAtMillis = nowMillis), nodes, center)
    }
}
