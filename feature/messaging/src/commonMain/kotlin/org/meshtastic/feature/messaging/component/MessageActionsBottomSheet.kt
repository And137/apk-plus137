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
package org.meshtastic.feature.messaging.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.MessageStatus
import org.meshtastic.core.model.getAckProofStatusRes
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.action_copy_message
import org.meshtastic.core.resources.action_delete_message
import org.meshtastic.core.resources.action_more_message_actions
import org.meshtastic.core.resources.action_react_with_emoji
import org.meshtastic.core.resources.action_select_message
import org.meshtastic.core.resources.action_send_reply
import org.meshtastic.core.resources.action_show_message_status
import org.meshtastic.core.resources.action_toggle_translation
import org.meshtastic.core.resources.action_translate_message
import org.meshtastic.core.resources.copy
import org.meshtastic.core.resources.delete
import org.meshtastic.core.resources.device_metrics_label_value
import org.meshtastic.core.resources.message_delivery_status
import org.meshtastic.core.resources.more_reactions
import org.meshtastic.core.resources.reply
import org.meshtastic.core.resources.security_signed_message_info
import org.meshtastic.core.resources.security_signed_verified
import org.meshtastic.core.resources.select
import org.meshtastic.core.resources.show_original
import org.meshtastic.core.resources.show_translation
import org.meshtastic.core.resources.timestamp
import org.meshtastic.core.resources.translate
import org.meshtastic.core.ui.icon.AddReaction
import org.meshtastic.core.ui.icon.Copy
import org.meshtastic.core.ui.icon.Dangerous
import org.meshtastic.core.ui.icon.Delete
import org.meshtastic.core.ui.icon.History
import org.meshtastic.core.ui.icon.KeyOff
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.More
import org.meshtastic.core.ui.icon.Reply
import org.meshtastic.core.ui.icon.SelectAll
import org.meshtastic.core.ui.icon.ShieldCheck
import org.meshtastic.core.ui.icon.Translate
import org.meshtastic.proto.MeshPacket

@Suppress("LongMethod")
@Composable
fun MessageActionsContent(
    quickEmojis: List<String>,
    onReply: () -> Unit,
    onReact: (String) -> Unit,
    onMoreReactions: () -> Unit,
    onCopy: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    onStatus: () -> Unit,
    /** False for an archived conversation: there is no channel left to reply into. */
    canReply: Boolean = true,
    statusString: Pair<StringResource, StringResource>? = null,
    status: MessageStatus? = null,
    timestamp: String? = null,
    xeddsaSigned: Boolean = false,
    ackProofStatus: Int = 0,
    translationRowState: TranslationRowState? = null,
    onTranslate: () -> Unit = {},
    onToggleTranslation: () -> Unit = {},
) {
    Column {
        // An archived conversation shows no reaction affordances: the send path refuses them, so offering the row
        // would be a control that silently does nothing.
        if (quickEmojis.isNotEmpty()) {
            QuickEmojiRow(quickEmojis = quickEmojis, onReact = onReact, onMoreReactions = onMoreReactions)

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        }

        if (xeddsaSigned) {
            ListItem(
                headlineContent = { Text(stringResource(Res.string.security_signed_verified)) },
                supportingContent = { Text(stringResource(Res.string.security_signed_message_info)) },
                leadingContent = {
                    Icon(
                        MeshtasticIcons.ShieldCheck,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
            )
        }

        AckProofListItem(ackProofStatus)

        // The caller supplies the same compact or full timestamp shown in the conversation header.
        if (timestamp != null) {
            ListItem(
                headlineContent = {
                    Text(
                        stringResource(
                            Res.string.device_metrics_label_value,
                            stringResource(Res.string.timestamp),
                            timestamp,
                        ),
                    )
                },
                leadingContent = { Icon(MeshtasticIcons.History, contentDescription = null) },
            )
        }

        if (status != null) {
            val title =
                statusString?.first?.let { stringResource(it) } ?: stringResource(Res.string.message_delivery_status)
            val statusText = statusString?.second?.let { stringResource(it) }

            ListItem(
                headlineContent = {
                    Text(stringResource(Res.string.device_metrics_label_value, title, statusText.orEmpty()))
                },
                leadingContent = { MessageStatusIcon(status = status) },
                modifier =
                Modifier.clickable(
                    onClickLabel = stringResource(Res.string.action_show_message_status),
                    role = Role.Button,
                    onClick = onStatus,
                ),
            )
        }

        ReplyAction(canReply = canReply, onReply = onReply)

        ListItem(
            headlineContent = { Text(stringResource(Res.string.copy)) },
            leadingContent = { Icon(MeshtasticIcons.Copy, contentDescription = stringResource(Res.string.copy)) },
            modifier =
            Modifier.clickable(
                onClickLabel = stringResource(Res.string.action_copy_message),
                role = Role.Button,
                onClick = onCopy,
            ),
        )

        if (translationRowState != null) {
            val headline =
                when (translationRowState) {
                    TranslationRowState.Translate -> stringResource(Res.string.translate)
                    TranslationRowState.ShowOriginal -> stringResource(Res.string.show_original)
                    TranslationRowState.ShowTranslation -> stringResource(Res.string.show_translation)
                }
            val onClickLabel =
                when (translationRowState) {
                    TranslationRowState.Translate -> stringResource(Res.string.action_translate_message)
                    else -> stringResource(Res.string.action_toggle_translation)
                }
            ListItem(
                headlineContent = { Text(headline) },
                leadingContent = { Icon(MeshtasticIcons.Translate, contentDescription = headline) },
                modifier =
                Modifier.clickable(
                    onClickLabel = onClickLabel,
                    role = Role.Button,
                    onClick =
                    if (translationRowState == TranslationRowState.Translate) {
                        onTranslate
                    } else {
                        onToggleTranslation
                    },
                ),
            )
        }

        ListItem(
            headlineContent = { Text(stringResource(Res.string.select)) },
            leadingContent = {
                Icon(MeshtasticIcons.SelectAll, contentDescription = stringResource(Res.string.select))
            },
            modifier =
            Modifier.clickable(
                onClickLabel = stringResource(Res.string.action_select_message),
                role = Role.Button,
                onClick = onSelect,
            ),
        )

        ListItem(
            headlineContent = { Text(stringResource(Res.string.delete)) },
            leadingContent = { Icon(MeshtasticIcons.Delete, contentDescription = stringResource(Res.string.delete)) },
            modifier =
            Modifier.clickable(
                onClickLabel = stringResource(Res.string.action_delete_message),
                role = Role.Button,
                onClick = onDelete,
            ),
        )
    }
}

/**
 * The radio's verdict on the ack that closed out this message. Silent when no proof was carried, which is every ack
 * from firmware predating [MeshPacket.AckProofStatus] and every ack that simply did not carry one.
 */
@Composable
private fun AckProofListItem(ackProofStatus: Int) {
    val (headline, supporting) = getAckProofStatusRes(ackProofStatus) ?: return
    val proofStatus = MeshPacket.AckProofStatus.fromValue(ackProofStatus)
    val icon =
        when (proofStatus) {
            MeshPacket.AckProofStatus.ACK_PROOF_INVALID -> MeshtasticIcons.Dangerous
            MeshPacket.AckProofStatus.ACK_PROOF_NO_KEY -> MeshtasticIcons.KeyOff
            else -> MeshtasticIcons.ShieldCheck
        }
    val tint =
        when (proofStatus) {
            MeshPacket.AckProofStatus.ACK_PROOF_INVALID -> MaterialTheme.colorScheme.error
            MeshPacket.AckProofStatus.ACK_PROOF_NO_KEY -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.primary
        }
    ListItem(
        headlineContent = { Text(stringResource(headline)) },
        supportingContent = { Text(stringResource(supporting)) },
        leadingContent = { Icon(icon, contentDescription = null, tint = tint) },
    )
}

internal const val MAX_EMOJI_ROW_SIZE = 6

// apk-plus137: the bar sizes itself to the width it gets instead of scrolling. Buttons start at the largest size and
// spacing, shrink to the smallest that is still comfortable to tap, and only then does the bar drop trailing quick
// reactions, which stay one tap away in the full picker.
private val QUICK_BAR_MAX_BUTTON_SIZE = 38.dp
private val QUICK_BAR_MIN_BUTTON_SIZE = 32.dp
private val QUICK_BAR_WIDE_SPACING = 6.dp
private val QUICK_BAR_TIGHT_SPACING = 4.dp
private val QUICK_BAR_HORIZONTAL_PADDING = 12.dp
private val QUICK_BAR_DIVIDER_THICKNESS = 1.dp
private const val QUICK_BAR_ICON_RATIO = 0.47f
private const val QUICK_BAR_EMOJI_RATIO = 0.45f

/** How the quick bar fits its width: the button size, the gap between children, and how many reactions show. */
private data class QuickBarLayout(val buttonSize: Dp, val spacing: Dp, val emojiCount: Int)

/**
 * Picks the largest [QuickBarLayout] for [width]. [fixedButtons] counts every button that always shows (the picker and
 * the pinned actions); [hasDivider] adds the divider before the pinned actions as one more child.
 */
@Suppress("ReturnCount") // the first layout that fits wins
private fun quickBarLayout(width: Dp, maxEmojis: Int, fixedButtons: Int, hasDivider: Boolean): QuickBarLayout {
    fun sizeFor(emojis: Int, spacing: Dp): Dp {
        val buttons = emojis + fixedButtons
        val children = buttons + if (hasDivider) 1 else 0
        val divider = if (hasDivider) QUICK_BAR_DIVIDER_THICKNESS else 0.dp
        return ((width - spacing * (children - 1) - divider) / buttons).coerceAtMost(QUICK_BAR_MAX_BUTTON_SIZE)
    }
    for (emojis in maxEmojis downTo 0) {
        if (sizeFor(emojis, QUICK_BAR_WIDE_SPACING) >= QUICK_BAR_MAX_BUTTON_SIZE) {
            return QuickBarLayout(QUICK_BAR_MAX_BUTTON_SIZE, QUICK_BAR_WIDE_SPACING, emojis)
        }
        val tight = sizeFor(emojis, QUICK_BAR_TIGHT_SPACING)
        if (tight >= QUICK_BAR_MIN_BUTTON_SIZE) return QuickBarLayout(tight, QUICK_BAR_TIGHT_SPACING, emojis)
    }
    return QuickBarLayout(QUICK_BAR_MIN_BUTTON_SIZE, QUICK_BAR_TIGHT_SPACING, 0)
}

/**
 * Six one-tap reactions plus the full picker. [onMoreActions], when supplied, appends an overflow button — the inline
 * bar uses it to reach the actions sheet, which is where the row itself lives when opened the other way round.
 */
@Composable
internal fun QuickEmojiRow(
    quickEmojis: List<String>,
    onReact: (String) -> Unit,
    onMoreReactions: () -> Unit,
    onMoreActions: (() -> Unit)? = null,
    /** apk-plus137: copies the message text, offered in the bar a long press opens. */
    onCopy: (() -> Unit)? = null,
    /** apk-plus137: starts a reply, offered in the bar a long press opens. */
    onReply: (() -> Unit)? = null,
) {
    val pinnedActions = listOfNotNull(onReply, onCopy, onMoreActions).size
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val layout =
            quickBarLayout(
                width = maxWidth - QUICK_BAR_HORIZONTAL_PADDING * 2,
                maxEmojis = quickEmojis.size.coerceAtMost(MAX_EMOJI_ROW_SIZE),
                fixedButtons = 1 + pinnedActions,
                hasDivider = pinnedActions > 0,
            )
        val size = layout.buttonSize
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = QUICK_BAR_HORIZONTAL_PADDING, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(layout.spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            quickEmojis.take(layout.emojiCount).forEach { emoji ->
                QuickReactionButton(emoji = emoji, size = size, onClick = { onReact(emoji) })
            }
            QuickActionIconButton(
                MeshtasticIcons.AddReaction,
                stringResource(Res.string.more_reactions),
                size,
                onMoreReactions,
            )
            if (pinnedActions > 0) {
                // Separates the reactions from the actions on the message itself.
                VerticalDivider(
                    modifier = Modifier.height(size - 12.dp),
                    thickness = QUICK_BAR_DIVIDER_THICKNESS,
                )
            }
            if (onReply != null) {
                QuickActionIconButton(MeshtasticIcons.Reply, stringResource(Res.string.reply), size, onReply)
            }
            if (onCopy != null) {
                QuickActionIconButton(MeshtasticIcons.Copy, stringResource(Res.string.copy), size, onCopy)
            }
            if (onMoreActions != null) {
                QuickActionIconButton(
                    MeshtasticIcons.More,
                    stringResource(Res.string.action_more_message_actions),
                    size,
                    onMoreActions,
                )
            }
        }
    }
}

// apk-plus137: a plain clickable circle like the reaction chips, not an IconButton. IconButton pads itself to the
// 48dp minimum touch target and its background then filled that larger box, so these circles looked bigger than the
// reactions beside them.
@Composable
private fun QuickActionIconButton(icon: ImageVector, description: String, size: Dp, onClick: () -> Unit) {
    Box(
        modifier =
        Modifier.size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            modifier = Modifier.size(size * QUICK_BAR_ICON_RATIO),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One one-tap reaction, its emoji scaled with the button so a shrunken bar does not crowd the glyph. */
@Composable
private fun QuickReactionButton(emoji: String, size: Dp, onClick: () -> Unit) {
    val fontSize = with(LocalDensity.current) { (size * QUICK_BAR_EMOJI_RATIO).toSp() }
    Box(
        modifier =
        Modifier.size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(
                onClickLabel = stringResource(Res.string.action_react_with_emoji),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = emoji, fontSize = fontSize, maxLines = 1, softWrap = false)
    }
}

/** The sheet's Reply row, absent on an archived conversation because there is nothing to reply into. */
@Composable
private fun ReplyAction(canReply: Boolean, onReply: () -> Unit) {
    if (!canReply) return
    ListItem(
        headlineContent = { Text(stringResource(Res.string.reply)) },
        leadingContent = { Icon(MeshtasticIcons.Reply, contentDescription = stringResource(Res.string.reply)) },
        modifier =
        Modifier.clickable(
            onClickLabel = stringResource(Res.string.action_send_reply),
            role = Role.Button,
            onClick = onReply,
        ),
    )
}
