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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.common.util.NumberFormatter
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_sender_dominant
import org.meshtastic.core.resources.fwplus_sender_empty
import org.meshtastic.core.resources.fwplus_sender_group_nodeinfo
import org.meshtastic.core.resources.fwplus_sender_group_other
import org.meshtastic.core.resources.fwplus_sender_group_position
import org.meshtastic.core.resources.fwplus_sender_group_routing
import org.meshtastic.core.resources.fwplus_sender_group_telemetry
import org.meshtastic.core.resources.fwplus_sender_group_text
import org.meshtastic.core.resources.fwplus_sender_group_total
import org.meshtastic.core.resources.fwplus_sender_group_unknown
import org.meshtastic.core.resources.fwplus_sender_line
import org.meshtastic.core.resources.fwplus_sender_window
import org.meshtastic.fwplus.proto.SenderCount
import org.meshtastic.fwplus.proto.SenderGroup
import org.meshtastic.fwplus.proto.SenderTable

/** A sender needs at least this many packets of a kind in the window before its share counts as suspicious. */
internal const val DOMINANT_MIN_PACKETS = 30

/** A sender with at least this share (percent) of the packets of a kind, and [DOMINANT_MIN_PACKETS], is flagged. */
internal const val DOMINANT_SHARE_PERCENT = 40

private const val PERCENT = 100
private val GROUP_GAP = 14.dp
private val SELECT_PADDING = 4.dp

/**
 * The share of [total] that [count] is, in whole percent. The firmware's counts are upper bounds (a small heavy-hitters
 * table), so a share never goes over 100.
 */
internal fun sharePercent(count: Int, total: Int): Int =
    if (total <= 0) 0 else (count.toLong() * PERCENT / total).toInt().coerceIn(0, PERCENT)

/** True when the loudest sender of this kind has a large share of a meaningful number of packets (a flood suspect). */
internal fun SenderGroup.isDominated(): Boolean = top.firstOrNull()?.let { loudest ->
    loudest.count >= DOMINANT_MIN_PACKETS && sharePercent(loudest.count, total) >= DOMINANT_SHARE_PERCENT
} == true

/**
 * [table] with our own node ranked in. [ownByGroup] is how many packets the node originated per kind. A node that sent
 * more than one of the listed senders takes its place among them (none of the others is dropped); otherwise it closes
 * the list, so it never reads as one of the worst. The kind's total counts it too.
 */
internal fun SenderTable.withOwn(ownNode: Int, ownByGroup: Map<Int, Int>): SenderTable {
    val known = groups.associateBy { it.group }
    val merged =
        (known.keys + ownByGroup.keys).sorted().map { id ->
            val group = known[id] ?: SenderGroup(group = id)
            val own = ownByGroup[id] ?: 0
            if (own <= 0) {
                group
            } else {
                val at = group.top.indexOfFirst { it.count < own }.let { if (it < 0) group.top.size else it }
                val top = group.top.take(at) + SenderCount(node_id = ownNode, count = own) + group.top.drop(at)
                group.copy(total = group.total + own, top = top)
            }
        }
    return copy(groups = merged)
}

/** The firmware's table with our own node ranked in from the `own` counts it carries. */
internal fun SenderTable.withFirmwareOwn(ownNode: Int?): SenderTable =
    if (ownNode == null) this else withOwn(ownNode, groups.filter { it.own > 0 }.associate { it.group to it.own })

/** The groups in the firmware's order, whichever order the packets arrived in. */
internal fun SenderTable.orderedGroups(): List<SenderGroup> = groups.sortedBy { it.group }

internal fun senderGroupTitle(group: Int): StringResource = when (group) {
    GROUP_TEXT -> Res.string.fwplus_sender_group_text
    GROUP_POSITION -> Res.string.fwplus_sender_group_position
    GROUP_NODEINFO -> Res.string.fwplus_sender_group_nodeinfo
    GROUP_TELEMETRY -> Res.string.fwplus_sender_group_telemetry
    GROUP_ROUTING -> Res.string.fwplus_sender_group_routing
    GROUP_UNKNOWN -> Res.string.fwplus_sender_group_unknown
    else -> Res.string.fwplus_sender_group_other
}

private const val GROUP_TEXT = 0
private const val GROUP_POSITION = 1
private const val GROUP_NODEINFO = 2
private const val GROUP_TELEMETRY = 3
private const val GROUP_ROUTING = 4
private const val GROUP_UNKNOWN = 5

/** The loudest senders of the last two hours, one block per kind of packet. Shown on the Stats tab and in OnDemand. */
@Composable
internal fun SenderTableContent(
    table: SenderTable,
    nodes: Map<Int, Node>,
    onSelectNode: ((Int) -> Unit)? = null,
    ownNode: Int? = null,
) {
    // A gap between the kinds of packet keeps each block readable on its own.
    Column(verticalArrangement = Arrangement.spacedBy(GROUP_GAP)) {
        Text(
            stringResource(Res.string.fwplus_sender_window, formatDuration(table.window_secs.toLong())),
            style = MaterialTheme.typography.bodySmall,
        )
        if (table.groups.isEmpty()) {
            Text(stringResource(Res.string.fwplus_sender_empty), style = MaterialTheme.typography.bodyMedium)
        }
        table.orderedGroups().forEach { group -> SenderGroupBlock(group, nodes, onSelectNode, ownNode) }
    }
}

@Composable
private fun SenderGroupBlock(
    group: SenderGroup,
    nodes: Map<Int, Node>,
    onSelectNode: ((Int) -> Unit)?,
    ownNode: Int?,
) {
    Column {
        Text(
            "${stringResource(senderGroupTitle(group.group))} · " +
                pluralStringResource(Res.plurals.fwplus_sender_group_total, group.total, group.total),
            style = MaterialTheme.typography.titleSmall,
        )
        if (group.isDominated()) {
            Text(
                stringResource(Res.string.fwplus_sender_dominant),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        group.top.forEach { sender ->
            SenderLine(
                sender,
                group.total,
                nodes,
                onSelectNode.takeUnless { sender.node_id == ownNode },
                sender.node_id == ownNode,
            )
        }
    }
}

@Composable
private fun SenderLine(
    sender: SenderCount,
    total: Int,
    nodes: Map<Int, Node>,
    onSelectNode: ((Int) -> Unit)?,
    own: Boolean,
) {
    Text(
        stringResource(
            Res.string.fwplus_sender_line,
            nodeLabel(sender.node_id, nodes),
            NumberFormatter.format(sender.count.toDouble(), 0),
            sharePercent(sender.count, total).toString(),
        ),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (own) FontWeight.Bold else null,
        modifier =
        if (onSelectNode == null) {
            Modifier
        } else {
            Modifier.fillMaxWidth().clickable { onSelectNode(sender.node_id) }.padding(vertical = SELECT_PADDING)
        },
    )
}
