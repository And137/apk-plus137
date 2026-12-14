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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.effectiveLongName
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.cancel
import org.meshtastic.core.resources.fwplus_backup_check
import org.meshtastic.core.resources.fwplus_backup_check_done
import org.meshtastic.core.resources.fwplus_backup_check_pick_summary
import org.meshtastic.core.resources.fwplus_backup_check_progress
import org.meshtastic.core.resources.fwplus_backup_check_start
import org.meshtastic.core.resources.fwplus_backup_check_stop
import org.meshtastic.core.resources.okay
import org.meshtastic.core.ui.component.MeshtasticDialog

private fun label(nodeNum: Int, nodes: Map<Int, Node>): String {
    val name = nodes[nodeNum]?.effectiveLongName
    val id = formatNodeId(nodeNum)
    return if (name.isNullOrBlank() || name == id) id else "$name ($id)"
}

/** Choice of the destinations whose backup next hop is to be checked; all are ticked to begin with. */
@Composable
internal fun BackupCheckPicker(
    destinations: List<Int>,
    nodes: Map<Int, Node>,
    onStart: (List<Int>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf(destinations.toSet()) }
    MeshtasticDialog(
        title = stringResource(Res.string.fwplus_backup_check),
        text = {
            Column {
                Text(
                    stringResource(Res.string.fwplus_backup_check_pick_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                    destinations.forEach { dest ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = dest in chosen,
                                onCheckedChange = { chosen = if (dest in chosen) chosen - dest else chosen + dest },
                            )
                            Text(label(dest, nodes), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmText = stringResource(Res.string.fwplus_backup_check_start),
        onConfirm = { onStart(destinations.filter { it in chosen }) },
        dismissText = stringResource(Res.string.cancel),
        onDismiss = onDismiss,
    )
}

/** The running check (with its stop button) and the notice shown when it has gone through every destination. */
@Composable
internal fun BackupCheckDialogs(viewModel: BackupCheckViewModel, nodes: Map<Int, Node>) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val finished by viewModel.finished.collectAsStateWithLifecycle()
    progress?.let { p ->
        MeshtasticDialog(
            title = stringResource(Res.string.fwplus_backup_check),
            message =
            stringResource(
                Res.string.fwplus_backup_check_progress,
                p.index,
                p.total,
                label(p.dest, nodes),
                p.secondsLeft,
            ),
            dismissText = stringResource(Res.string.fwplus_backup_check_stop),
            onDismiss = viewModel::stop,
            dismissable = false,
        )
    }
    if (finished) {
        MeshtasticDialog(
            title = stringResource(Res.string.fwplus_backup_check),
            message = stringResource(Res.string.fwplus_backup_check_done),
            confirmText = stringResource(Res.string.okay),
            onConfirm = viewModel::dismissFinished,
            onDismiss = viewModel::dismissFinished,
        )
    }
}
