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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.ignore_all
import org.meshtastic.core.resources.ignore_all_explain
import org.meshtastic.core.resources.ignore_clear
import org.meshtastic.core.resources.ignore_explain
import org.meshtastic.core.resources.ignore_local
import org.meshtastic.core.resources.ignore_local_done
import org.meshtastic.core.resources.ignore_local_failed
import org.meshtastic.core.resources.ignore_no_remote_nodes
import org.meshtastic.core.resources.ignore_pick_hint
import org.meshtastic.core.resources.ignore_selected
import org.meshtastic.core.resources.ignore_start
import org.meshtastic.core.resources.ignore_step_done
import org.meshtastic.core.resources.ignore_step_failed
import org.meshtastic.core.resources.ignore_step_pending
import org.meshtastic.core.resources.ignore_step_retrying
import org.meshtastic.core.resources.ignore_step_sending
import org.meshtastic.core.resources.ignore_step_skipped
import org.meshtastic.core.resources.ignore_this_node
import org.meshtastic.core.resources.ignore_title

/**
 * The frame on the Stats tab for ignoring a node picked in the sender table: on the connected node, or one after the
 * other on every node whose admin key we hold.
 */
@Composable
internal fun IgnoreCard(
    state: IgnoreUiState,
    nodes: Map<Int, Node>,
    adminNodes: List<Int>,
    actions: IgnoreActions,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.ignore_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(Res.string.ignore_explain), style = MaterialTheme.typography.bodySmall)
            SelectedNode(state, nodes, actions.onClear)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = actions.onIgnoreLocally,
                    enabled = state.selected != null && !state.running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(Res.string.ignore_local),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    onClick = actions.onToggleAll,
                    enabled = state.selected != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(Res.string.ignore_all),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            state.localResult?.let { done ->
                Text(
                    stringResource(if (done) Res.string.ignore_local_done else Res.string.ignore_local_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (state.allExpanded && state.selected != null) {
                HorizontalDivider()
                AllNodesPanel(state, nodes, adminNodes, actions)
            }
        }
    }
}

/** What the frame can do; one object keeps the composables' parameter lists short. */
internal class IgnoreActions(
    val onClear: () -> Unit,
    val onIgnoreLocally: () -> Unit,
    val onToggleAll: () -> Unit,
    val onTick: (Int, Boolean) -> Unit,
    val onStart: () -> Unit,
)

@Composable
private fun SelectedNode(state: IgnoreUiState, nodes: Map<Int, Node>, onClear: () -> Unit) {
    val selected = state.selected
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            if (selected == null) {
                stringResource(Res.string.ignore_pick_hint)
            } else {
                stringResource(Res.string.ignore_selected, nodeLabel(selected, nodes))
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (selected != null && !state.running) {
            TextButton(onClick = onClear) { Text(stringResource(Res.string.ignore_clear)) }
        }
    }
}

@Composable
private fun AllNodesPanel(state: IgnoreUiState, nodes: Map<Int, Node>, adminNodes: List<Int>, actions: IgnoreActions) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.ignore_all_explain), style = MaterialTheme.typography.bodySmall)
        if (adminNodes.size <= 1) {
            Text(stringResource(Res.string.ignore_no_remote_nodes), style = MaterialTheme.typography.bodySmall)
        }
        adminNodes.forEachIndexed { index, nodeNum ->
            val label = nodeLabel(nodeNum, nodes)
            AdminNodeRow(
                label = if (index == 0) stringResource(Res.string.ignore_this_node, label) else label,
                ticked = nodeNum !in state.unticked,
                enabled = !state.running,
                step = state.steps[nodeNum],
                onTick = { actions.onTick(nodeNum, it) },
            )
        }
        Button(
            onClick = actions.onStart,
            enabled = !state.running && adminNodes.any { it !in state.unticked },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(Res.string.ignore_start))
        }
    }
}

@Composable
private fun AdminNodeRow(
    label: String,
    ticked: Boolean,
    enabled: Boolean,
    step: IgnoreStep?,
    onTick: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = ticked, onCheckedChange = onTick, enabled = enabled)
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            step?.let {
                Text(
                    stringResource(it.title),
                    style = MaterialTheme.typography.bodySmall,
                    color =
                    when (it) {
                        IgnoreStep.DONE -> MaterialTheme.colorScheme.primary
                        IgnoreStep.FAILED -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

private val IgnoreStep.title: StringResource
    get() =
        when (this) {
            IgnoreStep.PENDING -> Res.string.ignore_step_pending
            IgnoreStep.SENDING -> Res.string.ignore_step_sending
            IgnoreStep.RETRYING -> Res.string.ignore_step_retrying
            IgnoreStep.DONE -> Res.string.ignore_step_done
            IgnoreStep.FAILED -> Res.string.ignore_step_failed
            IgnoreStep.SKIPPED -> Res.string.ignore_step_skipped
        }
