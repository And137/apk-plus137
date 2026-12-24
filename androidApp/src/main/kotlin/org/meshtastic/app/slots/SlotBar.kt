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
package org.meshtastic.app.slots

import android.app.Activity
import android.os.Process
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.meshtastic.app.openSlot
import org.meshtastic.core.common.SlotContext
import org.meshtastic.core.common.publishCardDevice
import org.meshtastic.core.repository.FirmwareUpdateStatusRepository
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_slot_card
import org.meshtastic.core.resources.fwplus_slot_close
import org.meshtastic.core.resources.fwplus_slot_locked_update
import org.meshtastic.core.service.MeshService

private val ConnectedColor = Color(0xFF4CAF50)
private val ConnectingColor = Color(0xFFFFB300)
private val ButtonHeight = 30.dp
private val RailButtonHeight = 44.dp
private val LedSize = 9.dp
private val CurrentBorderWidth = 1.5.dp
private const val LOCKED_ALPHA = 0.4f

/**
 * apk-plus137 multi-node cards: four equal buttons in the bottom bar, one per card. A card without a connection is
 * "Node N"; a connected one shows its node's short name. The dot is the card's LED: grey = not open (a tap opens a new
 * card), amber = connecting, green = connected. A long press closes the current card 2, 3 or 4.
 */
@Composable
fun SlotButtons(registry: SlotRegistry, modifier: Modifier = Modifier, vertical: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val slots by registry.slots.collectAsStateWithLifecycle(initialValue = emptyList())
    // Each card is its own process. Switched to the back during a firmware update, this card's process may be frozen or
    // ended by Android, which broke the transfer (no progress bar on return): the other cards stay shut until it ends.
    val firmwareStatus = koinInject<FirmwareUpdateStatusRepository>()
    val updating by
        remember(firmwareStatus) {
            combine(firmwareStatus.progress, firmwareStatus.status) { progress, status ->
                progress != null || status.isOtaUpdateActive
            }
        }
            .collectAsStateWithLifecycle(initialValue = false)
    val lockedMessage = stringResource(Res.string.fwplus_slot_locked_update)

    // A row of equal buttons in the phone's bottom bar, a column in a tablet's navigation rail.
    val buttons: @Composable (Modifier) -> Unit = { buttonModifier ->
        for (slot in 1..SlotContext.MAX_SLOTS) {
            val info = slots.firstOrNull { it.slot == slot }
            val current = slot == SlotContext.slot
            val closable = current && !SlotContext.isMainSlot
            // Only a running, connected card shows its node; a closed card keeps its last state in the registry.
            val nodeLabel = info?.nodeName?.takeIf { info.alive && info.state == SlotState.Connected }
            SlotButton(
                label = nodeLabel ?: stringResource(Res.string.fwplus_slot_card, slot),
                led = if (info?.alive == true) info.state else null,
                current = current,
                locked = updating && !current,
                onClick = {
                    when {
                        current -> Unit
                        updating -> Toast.makeText(context, lockedMessage, Toast.LENGTH_LONG).show()
                        else -> context.openSlot(slot)
                    }
                },
                onLongClickLabel = if (closable && !updating) stringResource(Res.string.fwplus_slot_close) else null,
                onLongClick =
                if (closable && !updating) {
                    { scope.launch { closeThisCard(context as? Activity, registry) } }
                } else {
                    null
                },
                vertical = vertical,
                modifier = buttonModifier,
            )
        }
    }
    if (vertical) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            buttons(Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SlotButton(
    label: String,
    led: SlotState?,
    current: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    onLongClickLabel: String?,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val ledColor =
        when (led) {
            SlotState.Connected -> ConnectedColor
            SlotState.Connecting -> ConnectingColor
            SlotState.Disconnected -> colors.outline
            null -> colors.outlineVariant
        }
    val labelText: @Composable () -> Unit = {
        Text(
            label,
            style = if (vertical) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (led == null) colors.onSurfaceVariant else colors.onSurface,
        )
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (current) colors.secondaryContainer else colors.surfaceContainerHighest,
        border = if (current) BorderStroke(CurrentBorderWidth, colors.primary) else null,
        modifier =
        modifier
            .height(if (vertical) RailButtonHeight else ButtonHeight)
            .alpha(if (locked) LOCKED_ALPHA else 1f)
            .combinedClickable(onClick = onClick, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick),
    ) {
        if (vertical) {
            // Rail: the LED above the name, like the rail's own icon-over-label items.
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Box(Modifier.size(LedSize).background(ledColor, CircleShape))
                labelText()
            }
        } else {
            // Four buttons share a phone's width, so the padding stays small to leave room for the node name.
            Row(
                modifier = Modifier.padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                Box(Modifier.size(LedSize).background(ledColor, CircleShape))
                labelText()
            }
        }
    }
}

/**
 * Ends this card (2+): stops its service, which disconnects its node, removes it from the bar and from the window, and
 * ends the process so no second copy of the app stays in memory.
 */
private suspend fun closeThisCard(activity: Activity?, registry: SlotRegistry) {
    if (activity == null || SlotContext.isMainSlot) return
    activity.stopService(MeshService.createIntent(activity))
    registry.clear()
    publishCardDevice(null)
    // Card 1 comes to the front of the shared task first, then only this card's screen ends (not the whole task).
    activity.openSlot(1)
    activity.finish()
    Process.killProcess(Process.myPid())
}
