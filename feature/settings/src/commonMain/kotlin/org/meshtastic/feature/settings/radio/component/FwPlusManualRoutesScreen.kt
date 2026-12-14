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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import org.meshtastic.core.common.util.NumberFormatter
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.fwplus.isIncomplete
import org.meshtastic.core.fwplus.manualRoutes
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.effectiveLongName
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_backup_auto
import org.meshtastic.core.resources.fwplus_backup_auto_hours
import org.meshtastic.core.resources.fwplus_backup_auto_summary
import org.meshtastic.core.resources.fwplus_backup_check
import org.meshtastic.core.resources.fwplus_manual_routes
import org.meshtastic.core.resources.fwplus_mr_add
import org.meshtastic.core.resources.fwplus_mr_add_button
import org.meshtastic.core.resources.fwplus_mr_capacity
import org.meshtastic.core.resources.fwplus_mr_delete
import org.meshtastic.core.resources.fwplus_mr_destination
import org.meshtastic.core.resources.fwplus_mr_empty
import org.meshtastic.core.resources.fwplus_mr_entries
import org.meshtastic.core.resources.fwplus_mr_fetch
import org.meshtastic.core.resources.fwplus_mr_full
import org.meshtastic.core.resources.fwplus_mr_neighbor_signal
import org.meshtastic.core.resources.fwplus_mr_neighbors
import org.meshtastic.core.resources.fwplus_mr_neighbors_fetch
import org.meshtastic.core.resources.fwplus_mr_neighbors_no_response
import org.meshtastic.core.resources.fwplus_mr_neighbors_none
import org.meshtastic.core.resources.fwplus_mr_neighbors_partial
import org.meshtastic.core.resources.fwplus_mr_neighbors_summary
import org.meshtastic.core.resources.fwplus_mr_neighbors_wait
import org.meshtastic.core.resources.fwplus_mr_neighbors_waiting
import org.meshtastic.core.resources.fwplus_mr_next_hop
import org.meshtastic.core.resources.fwplus_mr_next_hop_value
import org.meshtastic.core.resources.fwplus_mr_not_permanent
import org.meshtastic.core.resources.fwplus_mr_permanent
import org.meshtastic.core.resources.fwplus_mr_permanent_summary
import org.meshtastic.core.resources.fwplus_mr_summary
import org.meshtastic.core.ui.component.EditTextPreference
import org.meshtastic.core.ui.component.SwitchPreference
import org.meshtastic.core.ui.component.TitledCard
import org.meshtastic.core.ui.icon.Delete
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.feature.settings.component.InactiveNodesBar
import org.meshtastic.feature.settings.component.isInactiveFor
import org.meshtastic.feature.settings.navigation.ModuleRoute
import org.meshtastic.feature.settings.radio.RadioConfigViewModel
import org.meshtastic.feature.settings.radio.RebootBehavior
import org.meshtastic.fwplus.proto.ManualRoutesConfig

/** Entries a node keeps when it does not report its own limit (builds 13714-13717: nanopb max_count 10). */
internal const val MANUAL_ROUTES_MAX = 10

/** How many entries the node keeps: its reported [ManualRoutesConfig.max_routes], else [MANUAL_ROUTES_MAX]. */
internal val ManualRoutesConfig.capacity: Int
    get() = max_routes.takeIf { it > 0 } ?: MANUAL_ROUTES_MAX

private const val MILLIS_PER_SECOND = 1_000L

/** Period switched on by the automatic backup check, and the longest the node accepts. */
private const val AUTO_TRACE_DEFAULT_HOURS = 6
private const val AUTO_TRACE_MAX_HOURS = 168

/** The shortest cycle the node accepts (it clamps shorter values to this too). */
private const val AUTO_TRACE_MIN_HOURS = 3

/**
 * [routes] with [route] added: an entry for the same destination is replaced in place, a new one goes last. Null when
 * the list is full.
 */
internal fun ManualRoutesConfig.withRoute(route: ManualRoutesConfig.Route): ManualRoutesConfig? {
    val index = routes.indexOfFirst { it.dest == route.dest }
    return when {
        index >= 0 -> copy(routes = routes.toMutableList().also { it[index] = route })
        routes.size >= capacity -> null
        else -> copy(routes = routes + route)
    }
}

internal fun ManualRoutesConfig.withoutRoute(dest: Int): ManualRoutesConfig =
    copy(routes = routes.filter { it.dest != dest })

// --- FW+ Manual next hops (ModuleConfig.manual_routes, FW+ 13714) -------------------------------------------

@Suppress("LongMethod")
@Composable
fun FwPlusManualRoutesScreen(viewModel: RadioConfigViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.radioConfigState.collectAsStateWithLifecycle()
    val destNode by viewModel.destNode.collectAsStateWithLifecycle()
    val formState = rememberConfigState(initialValue = state.moduleConfig.manualRoutes ?: ManualRoutesConfig())
    // Pages still missing (a read that stopped part way): saving then would drop the entries not yet received.
    val enabled = state.connected && state.moduleConfig.manualRoutes?.isIncomplete != true
    val targetNum = destNode?.num ?: 0
    val neighborsViewModel =
        koinViewModel<ManualRoutesNeighborsViewModel>(key = "manualRoutesNeighbors-$targetNum") {
            parametersOf(targetNum)
        }
    val nodes by neighborsViewModel.nodes.collectAsStateWithLifecycle()

    // The new entry's fields live here, outside the list items, so they survive scrolling.
    var destText by rememberSaveable { mutableStateOf("") }
    var hopText by rememberSaveable { mutableStateOf("") }
    var permanent by rememberSaveable { mutableStateOf(true) }

    // Entries ticked for a quick clean-up: those whose destination or next hop was not heard for a chosen time.
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var checkedCount by remember { mutableStateOf<Int?>(null) }
    // The traceroutes go out from the phone's own node, so only its own backups can be refreshed this way.
    val backupCheck = koinViewModel<BackupCheckViewModel>()
    BackupCheckDialogs(backupCheck, nodes)
    var showBackupPicker by remember { mutableStateOf(false) }
    if (showBackupPicker) {
        BackupCheckPicker(
            destinations = formState.value.routes.map { it.dest },
            nodes = nodes,
            onStart = {
                showBackupPicker = false
                backupCheck.start(it)
            },
            onDismiss = { showBackupPicker = false },
        )
    }

    RadioConfigScreenList(
        modifier = modifier,
        rebootBehavior = RebootBehavior.NEVER,
        title = stringResource(Res.string.fwplus_manual_routes),
        onBack = onBack,
        configState = formState,
        enabled = enabled,
        responseState = state.responseState,
        showConnectPrompt = state.connectPromptVisible,
        onDismissPacketResponse = viewModel::clearPacketResponse,
        onSave = { config ->
            // Typing "12" passes through "1", so the minimum is applied when saving.
            val hours = config.auto_trace_hours
            viewModel.setManualRoutes(
                if (hours in 1 until AUTO_TRACE_MIN_HOURS) {
                    config.copy(auto_trace_hours = AUTO_TRACE_MIN_HOURS)
                } else {
                    config
                },
            )
        },
    ) {
        fieldItem(noManualRouteFields) {
            ManualRoutesListCard(
                config = formState.value,
                nodes = nodes,
                enabled = enabled,
                canFetch = state.connected,
                onFetch = { viewModel.setResponseStateLoading(ModuleRoute.FW_PLUS_MANUAL_ROUTES) },
                onCheckBackups = if (state.isLocal) ({ showBackupPicker = true }) else null,
                onDelete = {
                    formState.value = formState.value.withoutRoute(it)
                    selected = selected - it
                },
                selected = selected,
                checkedCount = checkedCount,
                onToggle = { dest -> selected = if (dest in selected) selected - dest else selected + dest },
                onCheckInactive = { hours ->
                    val inactive =
                        formState.value.routes
                            .filter { nodes[it.dest].isInactiveFor(hours) || nodes[it.next_hop].isInactiveFor(hours) }
                            .map { it.dest }
                            .toSet()
                    selected = inactive
                    checkedCount = inactive.size
                },
                onClearSelection = {
                    selected = emptySet()
                    checkedCount = null
                },
                onDeleteSelection = {
                    formState.value =
                        formState.value.copy(routes = formState.value.routes.filter { it.dest !in selected })
                    selected = emptySet()
                    checkedCount = null
                },
            )
        }
        fieldItem(noManualRouteFields) {
            TitledCard(title = stringResource(Res.string.fwplus_backup_check)) {
                SwitchPreference(
                    title = stringResource(Res.string.fwplus_backup_auto),
                    summary = stringResource(Res.string.fwplus_backup_auto_summary),
                    checked = formState.value.auto_trace_hours > 0,
                    enabled = enabled,
                    onCheckedChange = {
                        formState.value =
                            formState.value.copy(auto_trace_hours = if (it) AUTO_TRACE_DEFAULT_HOURS else 0)
                    },
                )
                if (formState.value.auto_trace_hours > 0) {
                    HorizontalDivider()
                    val focusManager = LocalFocusManager.current
                    EditTextPreference(
                        title = stringResource(Res.string.fwplus_backup_auto_hours),
                        value = formState.value.auto_trace_hours,
                        enabled = enabled,
                        keyboardActions =
                        KeyboardActions(
                            onDone = {
                                val hours = formState.value.auto_trace_hours
                                if (hours < AUTO_TRACE_MIN_HOURS) {
                                    formState.value = formState.value.copy(auto_trace_hours = AUTO_TRACE_MIN_HOURS)
                                }
                                focusManager.clearFocus()
                            },
                        ),
                        onValueChanged = { hours ->
                            if (hours in 1..AUTO_TRACE_MAX_HOURS) {
                                formState.value = formState.value.copy(auto_trace_hours = hours)
                            }
                        },
                    )
                }
            }
        }
        fieldItem(noManualRouteFields) {
            ManualRouteAddCard(
                destText = destText,
                hopText = hopText,
                permanent = permanent,
                full = formState.value.routes.size >= formState.value.capacity,
                nodes = nodes,
                targetNum = targetNum,
                enabled = enabled,
                onDestText = { destText = it },
                onHopText = { hopText = it },
                onPermanent = { permanent = it },
                onAdd = { route ->
                    formState.value.withRoute(route)?.let {
                        formState.value = it
                        destText = ""
                        hopText = ""
                    }
                },
            )
        }
        fieldItem(noManualRouteFields) {
            ManualRouteNeighborsCard(neighborsViewModel, enabled, onPick = { hopText = nodeInputText(it, nodes) })
        }
    }
}

private val noManualRouteFields = emptyList<String>()

private fun nodeLabel(nodeNum: Int, nodes: Map<Int, Node>, fallbackName: String? = null): String {
    val name = nodes[nodeNum]?.effectiveLongName ?: fallbackName
    val id = formatNodeId(nodeNum)
    return if (name.isNullOrBlank() || name == id) id else "$name ($id)"
}

@Suppress("LongParameterList", "LongMethod")
@Composable
private fun ManualRoutesListCard(
    config: ManualRoutesConfig,
    nodes: Map<Int, Node>,
    enabled: Boolean,
    canFetch: Boolean,
    onFetch: () -> Unit,
    onCheckBackups: (() -> Unit)?,
    onDelete: (Int) -> Unit,
    selected: Set<Int>,
    checkedCount: Int?,
    onToggle: (Int) -> Unit,
    onCheckInactive: (Int) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelection: () -> Unit,
) {
    TitledCard(title = stringResource(Res.string.fwplus_mr_entries)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.fwplus_mr_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Only a node that reports its limit gets one shown: the limit differs per build and per board (PSRAM).
            if (config.max_routes > 0) {
                Text(
                    pluralStringResource(Res.plurals.fwplus_mr_capacity, config.max_routes, config.max_routes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onFetch, enabled = canFetch) { Text(stringResource(Res.string.fwplus_mr_fetch)) }
            if (onCheckBackups != null && config.routes.isNotEmpty()) {
                OutlinedButton(onClick = onCheckBackups, enabled = enabled) {
                    Text(stringResource(Res.string.fwplus_backup_check))
                }
            }
        }
        if (config.routes.isNotEmpty()) {
            HorizontalDivider()
            InactiveNodesBar(
                checkedCount = checkedCount,
                selectedCount = selected.size,
                enabled = enabled,
                onCheck = onCheckInactive,
                onClear = onClearSelection,
                onDeleteSelection = onDeleteSelection,
            )
        }
        HorizontalDivider()
        if (config.routes.isEmpty()) {
            Text(
                stringResource(Res.string.fwplus_mr_empty),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        config.routes.forEachIndexed { index, route ->
            if (index > 0) HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = route.dest in selected,
                    onCheckedChange = { onToggle(route.dest) },
                    enabled = enabled,
                )
                Column(Modifier.weight(1f)) {
                    Text(nodeLabel(route.dest, nodes), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(Res.string.fwplus_mr_next_hop_value, nodeLabel(route.next_hop, nodes)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(
                            if (route.permanent) Res.string.fwplus_mr_permanent else Res.string.fwplus_mr_not_permanent,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color =
                        if (route.permanent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(onClick = { onDelete(route.dest) }, enabled = enabled) {
                    Icon(MeshtasticIcons.Delete, contentDescription = stringResource(Res.string.fwplus_mr_delete))
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ManualRouteAddCard(
    destText: String,
    hopText: String,
    permanent: Boolean,
    full: Boolean,
    nodes: Map<Int, Node>,
    targetNum: Int,
    enabled: Boolean,
    onDestText: (String) -> Unit,
    onHopText: (String) -> Unit,
    onPermanent: (Boolean) -> Unit,
    onAdd: (ManualRoutesConfig.Route) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    // The app's own node database suggests both nodes; the target's NodeDB is not fetched for this.
    val dest = resolveNodeInput(destText, nodes)
    val hop = resolveNodeInput(hopText, nodes)
    val exclude = setOf(targetNum)
    TitledCard(title = stringResource(Res.string.fwplus_mr_add)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            NodeInputField(
                text = destText,
                onTextChange = onDestText,
                label = stringResource(Res.string.fwplus_mr_destination),
                nodes = nodes,
                enabled = enabled,
                exclude = exclude,
            )
            NodeInputField(
                text = hopText,
                onTextChange = onHopText,
                label = stringResource(Res.string.fwplus_mr_next_hop),
                nodes = nodes,
                enabled = enabled,
                exclude = exclude,
            )
        }
        HorizontalDivider()
        SwitchPreference(
            title = stringResource(Res.string.fwplus_mr_permanent),
            summary = stringResource(Res.string.fwplus_mr_permanent_summary),
            checked = permanent,
            enabled = enabled,
            onCheckedChange = onPermanent,
        )
        HorizontalDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (full) {
                Text(
                    stringResource(Res.string.fwplus_mr_full),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    focusManager.clearFocus()
                    onAdd(
                        ManualRoutesConfig.Route(
                            dest = checkNotNull(dest),
                            next_hop = checkNotNull(hop),
                            permanent = permanent,
                        ),
                    )
                },
                enabled = enabled && dest != null && hop != null,
            ) {
                Text(stringResource(Res.string.fwplus_mr_add_button))
            }
        }
    }
}

@Composable
private fun ManualRouteNeighborsCard(
    viewModel: ManualRoutesNeighborsViewModel,
    enabled: Boolean,
    onPick: (Int) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val canAskAt by viewModel.canAskAt.collectAsStateWithLifecycle()
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()
    var now by rememberSaveable { mutableLongStateOf(nowMillis) }
    LaunchedEffect(canAskAt) {
        while (nowMillis < canAskAt) {
            now = nowMillis
            delay(MILLIS_PER_SECOND)
        }
        now = nowMillis
    }
    // Rounded up, so the button unlocks when the count reaches 0.
    val waitSecs = ((canAskAt - now + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).coerceAtLeast(0)
    TitledCard(title = stringResource(Res.string.fwplus_mr_neighbors)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.fwplus_mr_neighbors_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = viewModel::request,
                enabled = enabled && state !is NeighborsState.Waiting && waitSecs == 0L,
            ) {
                Text(stringResource(Res.string.fwplus_mr_neighbors_fetch))
            }
            val status =
                when {
                    state is NeighborsState.Waiting -> stringResource(Res.string.fwplus_mr_neighbors_waiting)

                    state is NeighborsState.NoResponse -> stringResource(Res.string.fwplus_mr_neighbors_no_response)

                    (state as? NeighborsState.Received)?.neighbors?.isEmpty() == true ->
                        stringResource(Res.string.fwplus_mr_neighbors_none)

                    (state as? NeighborsState.Received)?.complete == false ->
                        stringResource(Res.string.fwplus_mr_neighbors_partial)

                    else -> null
                }
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (waitSecs > 0 && state !is NeighborsState.Waiting) {
                Text(
                    stringResource(Res.string.fwplus_mr_neighbors_wait, waitSecs.toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val neighbors =
            when (val s = state) {
                is NeighborsState.Waiting -> s.neighbors
                is NeighborsState.Received -> s.neighbors
                else -> emptyList()
            }
        neighbors.forEach { neighbor ->
            HorizontalDivider()
            Column(
                Modifier.fillMaxWidth().clickable(enabled = enabled) { onPick(neighbor.nodeNum) }.padding(16.dp, 8.dp),
            ) {
                Text(nodeLabel(neighbor.nodeNum, nodes, neighbor.name), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(
                        Res.string.fwplus_mr_neighbor_signal,
                        NumberFormatter.format(neighbor.snr, 1),
                        neighbor.rssi,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
