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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_fi_node_hint
import org.meshtastic.core.resources.fwplus_fi_resolved
import org.meshtastic.core.resources.fwplus_fi_unknown

/**
 * A "node id or name" field with the app's known nodes matching it listed right under it (a tap fills the node in) and
 * the node it names below them. [nodes] is the app's own node database, not the target node's.
 */
@Suppress("LongParameterList")
@Composable
internal fun NodeInputField(
    text: String,
    onTextChange: (String) -> Unit,
    label: String,
    nodes: Map<Int, Node>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    exclude: Set<Int> = emptySet(),
) {
    val focusManager = LocalFocusManager.current
    val resolved = resolveNodeInput(text, nodes)
    val suggestions = nodeSuggestions(text, nodes, exclude = exclude)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            label = { Text(label) },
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
                        onTextChange(nodeInputText(node.num, nodes))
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
    }
}
