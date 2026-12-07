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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.formatDuration
import org.meshtastic.core.resources.fwplus_favorites_ignored
import org.meshtastic.core.resources.fwplus_fi_add
import org.meshtastic.core.resources.fwplus_fi_add_favorite
import org.meshtastic.core.resources.fwplus_fi_add_ignored
import org.meshtastic.core.resources.fwplus_fi_confirmed
import org.meshtastic.core.resources.fwplus_fi_favorite_note
import org.meshtastic.core.resources.fwplus_fi_fetch
import org.meshtastic.core.resources.fwplus_fi_flood_guard
import org.meshtastic.core.resources.fwplus_fi_lists
import org.meshtastic.core.resources.fwplus_fi_lists_local
import org.meshtastic.core.resources.fwplus_fi_lists_unsupported
import org.meshtastic.core.resources.fwplus_fi_no_response
import org.meshtastic.core.resources.fwplus_fi_node
import org.meshtastic.core.resources.fwplus_fi_node_hint
import org.meshtastic.core.resources.fwplus_fi_not_authorized
import org.meshtastic.core.resources.fwplus_fi_not_confirmed
import org.meshtastic.core.resources.fwplus_fi_not_read
import org.meshtastic.core.resources.fwplus_fi_partial
import org.meshtastic.core.resources.fwplus_fi_remove
import org.meshtastic.core.resources.fwplus_fi_remove_favorite
import org.meshtastic.core.resources.fwplus_fi_remove_ignored
import org.meshtastic.core.resources.fwplus_fi_resolved
import org.meshtastic.core.resources.fwplus_fi_sending
import org.meshtastic.core.resources.fwplus_fi_summary
import org.meshtastic.core.resources.fwplus_fi_unknown
import org.meshtastic.core.resources.fwplus_fi_waiting
import org.meshtastic.core.resources.fwplus_fi_waiting_parts
import org.meshtastic.core.resources.fwplus_mr_neighbors_wait
import org.meshtastic.core.resources.fwplus_od_flood_penalty
import org.meshtastic.core.resources.fwplus_od_no_favorites
import org.meshtastic.core.resources.fwplus_od_no_ignored
import org.meshtastic.core.resources.fwplus_od_nodes_favorite
import org.meshtastic.core.resources.fwplus_od_nodes_ignored
import org.meshtastic.core.ui.component.TitledCard
import org.meshtastic.core.ui.icon.Delete
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.feature.settings.radio.RadioConfigViewModel
import org.meshtastic.feature.settings.radio.RebootBehavior
import org.meshtastic.fwplus.proto.FloodPenalty
import org.meshtastic.fwplus.proto.NodeIdLists

private const val MILLIS_PER_SECOND = 1_000L

private val noFavoritesIgnoredFields = emptyList<String>()

// --- FW+ Favorites and ignored (OnDemand REQUEST_NODE_ID_LISTS + admin set/remove, FW+ 13716) --------------------

@Composable
fun FwPlusFavoritesIgnoredScreen(viewModel: RadioConfigViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.radioConfigState.collectAsStateWithLifecycle()
    val destNode by viewModel.destNode.collectAsStateWithLifecycle()
    val targetNum = destNode?.num ?: 0
    val listsViewModel =
        koinViewModel<FavoritesIgnoredViewModel>(key = "favoritesIgnored-$targetNum") { parametersOf(targetNum) }
    // Nothing to save as a whole: every change goes to the node at once. The form state only satisfies the scaffold.
    val formState = rememberConfigState(initialValue = NodeIdLists())
    val enabled = state.connected
    val listsSupported = sendsNodeIdLists(state.metadata)
    // Our own node answers at once and costs no airtime, so its lists are read on opening (once per node and support).
    @Suppress("UnnecessaryLaunchedEffect")
    LaunchedEffect(listsSupported, targetNum) {
        if (listsSupported && listsViewModel.isOwnNode) listsViewModel.request()
    }

    RadioConfigScreenList(
        modifier = modifier,
        rebootBehavior = RebootBehavior.NEVER,
        title = stringResource(Res.string.fwplus_favorites_ignored),
        onBack = onBack,
        configState = formState,
        enabled = enabled,
        responseState = state.responseState,
        showConnectPrompt = state.connectPromptVisible,
        onDismissPacketResponse = viewModel::clearPacketResponse,
        onSave = {},
    ) {
        fieldItem(noFavoritesIgnoredFields) { NodeListsCard(listsViewModel, enabled, listsSupported) }
        fieldItem(noFavoritesIgnoredFields) { AddNodeCard(listsViewModel, enabled, exclude = targetNum) }
    }
}

@Composable
private fun NodeListsCard(viewModel: FavoritesIgnoredViewModel, enabled: Boolean, listsSupported: Boolean) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val readLists by viewModel.lists.collectAsStateWithLifecycle()
    val localLists by viewModel.localLists.collectAsStateWithLifecycle()
    val lists =
        when {
            listsSupported -> readLists
            viewModel.isOwnNode -> localLists
            else -> null
        }
    val change by viewModel.change.collectAsStateWithLifecycle()
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()
    val canAskAt by viewModel.canAskAt.collectAsStateWithLifecycle()
    val busy = change != null && change?.confirmed == null
    TitledCard(title = stringResource(Res.string.fwplus_fi_lists)) {
        if (listsSupported) {
            ListsRequestSection(state, canAskAt, enabled, onRequest = viewModel::request)
        } else {
            UnsupportedListsNote(local = viewModel.isOwnNode)
        }
        val current = lists
        if (current == null) {
            if (!listsSupported) return@TitledCard
            HorizontalDivider()
            Text(
                stringResource(Res.string.fwplus_fi_not_read),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            return@TitledCard
        }
        NodeKindSection(NodeListKind.FAVORITE, current.favorites, nodes, enabled && !busy, viewModel::setMember)
        NodeKindSection(NodeListKind.IGNORED, current.ignored, nodes, enabled && !busy, viewModel::setMember)
        if (current.floodPenalties.isNotEmpty()) {
            FloodPenaltySection(current.floodPenalties, current.ignored, nodes, enabled && !busy) {
                viewModel.setMember(NodeListKind.IGNORED, it, true)
            }
        }
    }
}

@Composable
private fun UnsupportedListsNote(local: Boolean) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.fwplus_fi_lists_unsupported),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (local) Text(stringResource(Res.string.fwplus_fi_lists_local), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ListsRequestSection(state: NodeListsState, canAskAt: Long, enabled: Boolean, onRequest: () -> Unit) {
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
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.fwplus_fi_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = onRequest,
            enabled = enabled && state !is NodeListsState.Waiting && waitSecs == 0L,
        ) {
            Text(stringResource(Res.string.fwplus_fi_fetch))
        }
        val status =
            when (state) {
                is NodeListsState.Waiting ->
                    if (state.total > 1) {
                        stringResource(Res.string.fwplus_fi_waiting_parts, state.received, state.total)
                    } else {
                        stringResource(Res.string.fwplus_fi_waiting)
                    }

                NodeListsState.NoResponse -> stringResource(Res.string.fwplus_fi_no_response)

                NodeListsState.NotAuthorized -> stringResource(Res.string.fwplus_fi_not_authorized)

                is NodeListsState.Received -> if (state.complete) null else stringResource(Res.string.fwplus_fi_partial)

                NodeListsState.Idle -> null
            }
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (waitSecs > 0 && state !is NodeListsState.Waiting) {
            Text(
                stringResource(Res.string.fwplus_mr_neighbors_wait, waitSecs.toInt()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NodeKindSection(
    kind: NodeListKind,
    ids: List<Int>,
    nodes: Map<Int, Node>,
    enabled: Boolean,
    onSetMember: (NodeListKind, Int, Boolean) -> Unit,
) {
    val favorite = kind == NodeListKind.FAVORITE
    val title = if (favorite) Res.string.fwplus_od_nodes_favorite else Res.string.fwplus_od_nodes_ignored
    val empty = if (favorite) Res.string.fwplus_od_no_favorites else Res.string.fwplus_od_no_ignored
    Column {
        HorizontalDivider()
        SectionTitle(title, ids.size)
        if (ids.isEmpty()) {
            Text(
                stringResource(empty),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ids.sortedBy { listNodeLabel(it, nodes).lowercase() }
            .forEach { nodeNum ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        listNodeLabel(nodeNum, nodes),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    IconButton(onClick = { onSetMember(kind, nodeNum, false) }, enabled = enabled) {
                        Icon(MeshtasticIcons.Delete, contentDescription = stringResource(Res.string.fwplus_fi_remove))
                    }
                }
            }
    }
}

@Composable
private fun SectionTitle(title: StringResource, count: Int) {
    Text(
        "${stringResource(title)} ($count)",
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun FloodPenaltySection(
    penalties: List<FloodPenalty>,
    ignored: List<Int>,
    nodes: Map<Int, Node>,
    enabled: Boolean,
    onIgnore: (Int) -> Unit,
) {
    Column {
        HorizontalDivider()
        SectionTitle(Res.string.fwplus_fi_flood_guard, penalties.size)
        penalties.forEach { penalty ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(listNodeLabel(penalty.node_id, nodes), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(
                            Res.string.fwplus_od_flood_penalty,
                            formatDuration(penalty.penalty_secs.toUInt().toLong()),
                            penalty.strikes.coerceAtLeast(1),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // One tap turns the passing penalty into a lasting ignore; not offered once the node is ignored.
                if (penalty.node_id !in ignored) {
                    TextButton(onClick = { onIgnore(penalty.node_id) }, enabled = enabled) {
                        Text(stringResource(Res.string.fwplus_fi_add_ignored))
                    }
                }
            }
        }
    }
}

@Composable
private fun AddNodeCard(viewModel: FavoritesIgnoredViewModel, enabled: Boolean, exclude: Int) {
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()
    val change by viewModel.change.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf("") }
    val resolved = resolveNodeInput(text, nodes)
    val suggestions = nodeSuggestions(text, nodes, exclude = setOf(exclude))
    val busy = change != null && change?.confirmed == null
    TitledCard(title = stringResource(Res.string.fwplus_fi_add)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                singleLine = true,
                label = { Text(stringResource(Res.string.fwplus_fi_node)) },
                supportingText = { Text(stringResource(Res.string.fwplus_fi_node_hint)) },
                isError = text.isNotBlank() && resolved == null && suggestions.isEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )
            // Right under the field, so a match is one tap away while typing.
            suggestions.forEach { node ->
                Text(
                    listNodeLabel(node.num, nodes),
                    modifier =
                    Modifier.fillMaxWidth()
                        .clickable(enabled = enabled) {
                            text = nodeInputText(node.num, nodes)
                            focusManager.clearFocus()
                        }
                        .padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            when {
                resolved != null ->
                    Text(
                        stringResource(Res.string.fwplus_fi_resolved, listNodeLabel(resolved, nodes)),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                text.isNotBlank() && suggestions.isEmpty() ->
                    Text(
                        stringResource(Res.string.fwplus_fi_unknown),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
            }
            MemberButtons(enabled = enabled && !busy && resolved != null) { kind, member ->
                focusManager.clearFocus()
                viewModel.setMember(kind, checkNotNull(resolved), member)
                text = ""
            }
            Text(
                stringResource(Res.string.fwplus_fi_favorite_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            change?.let { ChangeStatus(it, nodes) }
        }
    }
}

/** Add and remove for both lists, so a node whose lists cannot be read (stock firmware) can still be edited. */
@Composable
private fun MemberButtons(enabled: Boolean, onChange: (NodeListKind, Boolean) -> Unit) {
    // Two equal columns, favorites left and ignored right, each label on one line.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onChange(NodeListKind.FAVORITE, true) },
                enabled = enabled,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(Res.string.fwplus_fi_add_favorite), maxLines = 1)
            }
            Button(
                onClick = { onChange(NodeListKind.IGNORED, true) },
                enabled = enabled,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(Res.string.fwplus_fi_add_ignored), maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onChange(NodeListKind.FAVORITE, false) },
                enabled = enabled,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(Res.string.fwplus_fi_remove_favorite), maxLines = 1)
            }
            OutlinedButton(
                onClick = { onChange(NodeListKind.IGNORED, false) },
                enabled = enabled,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(Res.string.fwplus_fi_remove_ignored), maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChangeStatus(change: NodeListChange, nodes: Map<Int, Node>) {
    val label = listNodeLabel(change.nodeNum, nodes)
    val (text, isError) =
        when (change.confirmed) {
            null -> stringResource(Res.string.fwplus_fi_sending, label) to false
            true -> stringResource(Res.string.fwplus_fi_confirmed, label) to false
            false -> stringResource(Res.string.fwplus_fi_not_confirmed, label) to true
        }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}
