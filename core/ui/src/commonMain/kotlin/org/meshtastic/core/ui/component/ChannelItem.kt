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
package org.meshtastic.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_ext_channel_badge
import org.meshtastic.core.ui.theme.AppTheme

/**
 * One channel in a list. apk-plus137: [fwPlusExtra] marks an FW+ channel (8-15 on FW+137 13729+), which stock apps
 * never see and stock firmware drops: a tinted card and an "FW+" badge next to its number.
 */
@Composable
fun ChannelItem(
    index: Int,
    title: String,
    enabled: Boolean,
    onClick: () -> Unit = {},
    fwPlusExtra: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val fontColor = if (index == 0) MaterialTheme.colorScheme.primary else Color.Unspecified
    val colors =
        if (fwPlusExtra) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = FW_PLUS_EXTRA_TINT_ALPHA),
            )
        } else {
            CardDefaults.cardColors()
        }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable(enabled = enabled) { onClick() },
        colors = colors,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp),
        ) {
            AssistChip(onClick = onClick, label = { Text(text = "$index", color = fontColor) })
            if (fwPlusExtra) {
                Text(
                    text = stringResource(Res.string.fwplus_ext_channel_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(start = 4.dp, end = 6.dp),
                )
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = fontColor,
            )
            content()
        }
    }
}

private const val FW_PLUS_EXTRA_TINT_ALPHA = 0.45f

@Preview
@Composable
fun ChannelItemPreview() {
    AppTheme { ChannelItem(index = 0, title = "Medium Fast", enabled = true) {} }
}
