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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.stats_app_counted_note
import org.meshtastic.core.resources.stats_app_counted_title
import org.meshtastic.core.resources.stats_fw_own_note
import org.meshtastic.core.resources.stats_fw_own_title
import org.meshtastic.core.resources.stats_own_sent_none
import org.meshtastic.core.resources.stats_own_sent_note
import org.meshtastic.core.resources.stats_own_sent_title
import org.meshtastic.core.resources.stats_own_sent_total
import org.meshtastic.fwplus.proto.SenderTable

/** The sender table the app counted itself, labelled as such so nobody takes it for the node's own table. */
@Composable
internal fun AppCountedSection(counted: AppCounted, nodes: Map<Int, Node>, ownNode: Int, onSelectNode: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatsSection(Res.string.stats_app_counted_title) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(Res.string.stats_app_counted_note), style = MaterialTheme.typography.bodySmall)
                    SenderTableContent(counted.table, nodes, onSelectNode, ownNode)
                }
            }
        }
        OwnSentSection(counted.ownSent)
    }
}

/** What our own node sent in the last hour per kind of packet: a yardstick against the others. */
@Composable
private fun OwnSentSection(ownSent: List<Pair<Int, Int>>) {
    StatsSection(Res.string.stats_own_sent_title) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.stats_own_sent_note), style = MaterialTheme.typography.bodySmall)
                if (ownSent.isEmpty()) Text(stringResource(Res.string.stats_own_sent_none))
                ownSent.forEach { (port, count) -> KeyValue(portName(port), count.toString()) }
                if (ownSent.isNotEmpty()) {
                    KeyValue(stringResource(Res.string.stats_own_sent_total), ownSent.sumOf { it.second }.toString())
                }
            }
        }
    }
}

/** What the FW+ node counted itself as originated for the radio, phone and own modules alike: the surest figure. */
@Composable
internal fun FirmwareOwnSection(table: SenderTable) {
    val own = table.orderedGroups().filter { it.own > 0 }
    StatsSection(Res.string.stats_fw_own_title) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.stats_fw_own_note), style = MaterialTheme.typography.bodySmall)
                if (own.isEmpty()) Text(stringResource(Res.string.stats_own_sent_none))
                own.forEach { group ->
                    KeyValue(stringResource(senderGroupTitle(group.group)), group.own.toString())
                }
                if (own.isNotEmpty()) {
                    KeyValue(stringResource(Res.string.stats_own_sent_total), own.sumOf { it.own }.toString())
                }
            }
        }
    }
}
