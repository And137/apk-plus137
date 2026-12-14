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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.common.util.nowSeconds
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.util.OnlineWindow
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_inactive_check
import org.meshtastic.core.resources.fwplus_inactive_clear
import org.meshtastic.core.resources.fwplus_inactive_delete_selected
import org.meshtastic.core.resources.fwplus_inactive_none
import org.meshtastic.core.resources.fwplus_inactive_picker_summary
import org.meshtastic.core.resources.fwplus_inactive_selected
import org.meshtastic.core.resources.okay

private const val SECONDS_PER_HOUR = 3600L

/**
 * True when [this] node was not heard for [hours] hours or more, or is not known to the app at all (a node never heard
 * has no last-heard time).
 */
internal fun Node?.isInactiveFor(hours: Int): Boolean =
    this == null || lastHeard == 0 || nowSeconds - lastHeard > hours * SECONDS_PER_HOUR

/**
 * "Check inactive" for a list of nodes: the button opens the hour choices of the app's inactivity setting (start value:
 * that setting), [onCheck] gets the hours picked after OK, and the result line says how many entries it marked. When
 * something is selected, [onDeleteSelection] and [onClear] show up.
 */
@Composable
internal fun InactiveNodesBar(
    checkedCount: Int?,
    selectedCount: Int,
    enabled: Boolean,
    onCheck: (hours: Int) -> Unit,
    onClear: () -> Unit,
    onDeleteSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { picking = true }, enabled = enabled) {
            Text(stringResource(Res.string.fwplus_inactive_check))
        }
        checkedCount?.let {
            Text(
                if (it == 0) {
                    stringResource(Res.string.fwplus_inactive_none)
                } else {
                    pluralStringResource(Res.plurals.fwplus_inactive_selected, it, it)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (selectedCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDeleteSelection, enabled = enabled) {
                    Text(stringResource(Res.string.fwplus_inactive_delete_selected, selectedCount))
                }
                TextButton(onClick = onClear) { Text(stringResource(Res.string.fwplus_inactive_clear)) }
            }
        }
    }
    if (picking) {
        OnlineWindowPickerDialog(
            currentHours = OnlineWindow.hours.value,
            onSelect = onCheck,
            onDismiss = { picking = false },
            title = stringResource(Res.string.fwplus_inactive_check),
            summary = stringResource(Res.string.fwplus_inactive_picker_summary),
            confirmText = stringResource(Res.string.okay),
        )
    }
}
