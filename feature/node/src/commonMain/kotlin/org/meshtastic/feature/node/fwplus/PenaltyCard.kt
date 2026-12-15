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
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.penalty_card_title
import org.meshtastic.core.resources.penalty_ignored_title
import org.meshtastic.core.resources.penalty_line
import org.meshtastic.core.resources.penalty_none
import org.meshtastic.core.resources.penalty_punished_title
import org.meshtastic.core.resources.penalty_unignore
import org.meshtastic.core.ui.icon.Delete
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.fwplus.proto.FloodPenalty

/** The nodes the flood guard punishes right now, one line each: who, how long is left, which penalty it is. */
@Composable
internal fun PenaltyList(penalties: List<FloodPenalty>, nodes: Map<Int, Node>) {
    Column {
        Text(stringResource(Res.string.penalty_punished_title), style = MaterialTheme.typography.titleSmall)
        if (penalties.isEmpty()) {
            Text(stringResource(Res.string.penalty_none), style = MaterialTheme.typography.bodyMedium)
        }
        penalties
            .distinctBy { it.node_id }
            .forEach { penalty ->
                Text(
                    stringResource(
                        Res.string.penalty_line,
                        nodeLabel(penalty.node_id, nodes),
                        formatDuration(penalty.penalty_secs.toLong()),
                        penalty.strikes.toString(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
    }
}

/** The frame on the Stats tab: the nodes ignored on this device and the nodes punished for flooding right now. */
@Composable
internal fun PenaltyCard(
    ignored: List<Int>,
    penalties: List<FloodPenalty>,
    nodes: Map<Int, Node>,
    onUnignore: (Int) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.penalty_card_title), style = MaterialTheme.typography.titleMedium)
            Column {
                Text(stringResource(Res.string.penalty_ignored_title), style = MaterialTheme.typography.titleSmall)
                if (ignored.isEmpty()) {
                    Text(stringResource(Res.string.penalty_none), style = MaterialTheme.typography.bodyMedium)
                }
                ignored.forEach { num ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            nodeLabel(num, nodes),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onUnignore(num) }) {
                            Icon(
                                MeshtasticIcons.Delete,
                                contentDescription = stringResource(Res.string.penalty_unignore),
                            )
                        }
                    }
                }
            }
            PenaltyList(penalties, nodes)
        }
    }
}
