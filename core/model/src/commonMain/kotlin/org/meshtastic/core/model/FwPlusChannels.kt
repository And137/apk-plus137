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
package org.meshtastic.core.model

/**
 * The first FW+ build with channels 9-16 ("FW+ channels"): kept in their own file, so stock firmware and stock apps see
 * only channels 1-8, and a downgrade to stock firmware drops 9-16 while keeping 1-8.
 */
const val FW_PLUS_EXT_CHANNELS_MIN_VERSION = 13729

/** Channels any stock firmware and stock app knows. */
const val STOCK_MAX_CHANNELS = 8

/** Channels of an FW+ node from [FW_PLUS_EXT_CHANNELS_MIN_VERSION]: the stock 8 and the FW+ channels 9-16. */
const val FW_PLUS_MAX_CHANNELS = 16

/**
 * Heartbeat nonce by which Mesh+ 137 tells FW+137 ([FW_PLUS_EXT_CHANNELS_MIN_VERSION]+) that this connection shows
 * channels 9-16; stock firmware ignores it. Same value as the firmware's FWPLUS_CLIENT_HEARTBEAT_NONCE.
 */
const val FW_PLUS_CLIENT_HEARTBEAT_NONCE: Int = 0xF137C4A9.toInt()

/** How many channels a node with FW+ version [fwPlusVersion] (null for any other firmware) holds. */
fun fwPlusMaxChannels(fwPlusVersion: Int?): Int =
    if (fwPlusVersion != null && fwPlusVersion >= FW_PLUS_EXT_CHANNELS_MIN_VERSION) {
        FW_PLUS_MAX_CHANNELS
    } else {
        STOCK_MAX_CHANNELS
    }

/** True for the 0-based [index] of an FW+ channel (9-16): invisible to stock apps, lost on a downgrade. */
fun isFwPlusExtChannel(index: Int): Boolean = index in STOCK_MAX_CHANNELS until FW_PLUS_MAX_CHANNELS

/*
 * apk-plus137: message channels vs radio channel slots. A message channel (DataPacket.channel, the number in front of
 * a contact key, a stored packet's channel) equals the radio slot for slots 0-7, but 8 already means a PKI direct
 * message ([NodeAddress.PKC_CHANNEL_INDEX]) in every stored conversation. So FW+ slots 8-15 are message channels 9-16,
 * and no stored conversation changes meaning. The radio (MeshPacket.channel, NodeInfo.channel, set_channel) always
 * uses the slot.
 */

/** The message channel of radio channel slot [slot]: FW+ slots 8-15 become 9-16, past the PKI channel 8. */
fun messageChannelOfSlot(slot: Int): Int = if (slot >= STOCK_MAX_CHANNELS) slot + 1 else slot

/** The radio channel slot of message channel [channel], or null for the PKI channel 8, which is no slot. */
fun slotOfMessageChannel(channel: Int): Int? = when {
    channel < NodeAddress.PKC_CHANNEL_INDEX -> channel
    channel == NodeAddress.PKC_CHANNEL_INDEX -> null
    else -> channel - 1
}
