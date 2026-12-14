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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.util.OnlineWindow
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.cancel
import org.meshtastic.core.resources.online_window_dialog_summary
import org.meshtastic.core.resources.online_window_hours
import org.meshtastic.core.resources.online_window_title
import org.meshtastic.core.ui.component.MeshtasticDialog

/** Summary line for the current choice, e.g. "2 hours". */
@Composable
fun onlineWindowSummary(hours: Int): String = pluralStringResource(Res.plurals.online_window_hours, hours, hours)

/**
 * Single-choice dialog for how many hours a node may stay silent before it counts as inactive. By default a tap applies
 * the choice at once; with [confirmText] a tap only marks it and the OK button applies it.
 */
@Composable
fun OnlineWindowPickerDialog(
    currentHours: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(Res.string.online_window_title),
    summary: String = stringResource(Res.string.online_window_dialog_summary),
    confirmText: String? = null,
) {
    var pending by remember { mutableIntStateOf(currentHours) }
    // A value outside the list (written by hand or by a later build) stays selectable as its own row.
    val choices = (OnlineWindow.CHOICES_HOURS + currentHours).distinct().sorted()
    MeshtasticDialog(
        modifier = modifier,
        title = title,
        onDismiss = onDismiss,
        confirmText = confirmText,
        onConfirm =
        confirmText?.let {
            {
                onSelect(pending)
                onDismiss()
            }
        },
        dismissText = confirmText?.let { stringResource(Res.string.cancel) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Column(modifier = Modifier.selectableGroup()) {
                    choices.forEach { hours ->
                        val selected = hours == (if (confirmText != null) pending else currentHours)
                        Row(
                            modifier =
                            Modifier.fillMaxWidth()
                                .height(48.dp)
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        if (confirmText != null) {
                                            pending = hours
                                        } else {
                                            onSelect(hours)
                                            onDismiss()
                                        }
                                    },
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(
                                text = onlineWindowSummary(hours),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}
