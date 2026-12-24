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
package org.meshtastic.core.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import co.touchlab.kermit.Logger
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.meshtastic.core.common.SlotContext
import org.meshtastic.core.repository.LiveUpdateMode
import org.meshtastic.core.repository.LiveUpdatePrefs

/**
 * The Stop action on a Live Update notification. Turning the mode off is all it takes: the service notification
 * re-renders as the plain connection state, and the radio stays connected.
 */
open class LiveUpdateStopReceiver :
    BroadcastReceiver(),
    KoinComponent {

    private val prefs: LiveUpdatePrefs by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) {
            Logger.w { "LiveUpdateStopReceiver: ignoring ${intent.action}" }
            return
        }
        prefs.setMode(LiveUpdateMode.Off)
    }

    companion object {
        const val ACTION_STOP = "org.meshtastic.app.STOP_LIVE_UPDATE"
    }
}

/**
 * apk-plus137: [LiveUpdateStopReceiver] of multi-node card 2, in process `:slot2`, so Stop disconnects card 2's node.
 */
class LiveUpdateStopReceiverSlot2 : LiveUpdateStopReceiver()

/** apk-plus137: [LiveUpdateStopReceiver] of multi-node card 3, in process `:slot3`. */
class LiveUpdateStopReceiverSlot3 : LiveUpdateStopReceiver()

/** apk-plus137: [LiveUpdateStopReceiver] of multi-node card 4, in process `:slot4`. */
class LiveUpdateStopReceiverSlot4 : LiveUpdateStopReceiver()

/** The Live Update Stop receiver of this process's card (apk-plus137). */
@Suppress("MagicNumber") // card numbers
internal fun liveUpdateStopReceiverClass(): Class<out LiveUpdateStopReceiver> =
    when (SlotContext.slot) {
        2 -> LiveUpdateStopReceiverSlot2::class.java
        3 -> LiveUpdateStopReceiverSlot3::class.java
        4 -> LiveUpdateStopReceiverSlot4::class.java
        else -> LiveUpdateStopReceiver::class.java
    }
