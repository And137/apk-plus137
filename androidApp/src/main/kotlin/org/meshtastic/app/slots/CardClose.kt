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
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.meshtastic.app.MeshUtilApplication
import org.meshtastic.app.openSlot
import org.meshtastic.core.common.SlotContext
import org.meshtastic.core.common.publishCardDevice
import org.meshtastic.core.service.MeshService

/**
 * Ends this card (2+): stops its service, which disconnects its node, removes it from the bar, ends its screens (the
 * card's own and its bubbles) and ends the process, so no second copy of the app stays in memory.
 *
 * [front] is the card's screen when the card closes itself from its own bar: card 1 comes to the front of the shared
 * task first, so only this card's screen ends (not the whole task). A card closed from another card's bar is in the
 * back already, so nothing is brought forward.
 */
internal suspend fun closeThisCard(context: Context, registry: SlotRegistry, front: Activity?) {
    if (SlotContext.isMainSlot) return
    context.stopService(MeshService.createIntent(context))
    registry.clear()
    publishCardDevice(null)
    front?.openSlot(1)
    front?.finish()
    CardActivities.finishAll()
    Process.killProcess(Process.myPid())
}

/**
 * Asks card [slot] (2, 3 or 4) to close in its own process, from another card's bar, without bringing it to the front.
 */
internal fun Context.closeSlot(slot: Int) {
    val receiver = closeReceiverForSlot(slot) ?: return
    sendBroadcast(Intent(this, receiver).setAction(CloseCardReceiver.ACTION_CLOSE))
}

@Suppress("MagicNumber") // card numbers
private fun closeReceiverForSlot(slot: Int): Class<out CloseCardReceiver>? =
    when (slot) {
        2 -> CloseCardReceiverSlot2::class.java
        3 -> CloseCardReceiverSlot3::class.java
        4 -> CloseCardReceiverSlot4::class.java
        else -> null
    }

/**
 * The screens of this card process. A card closed from another card's bar has no screen of its own at hand, so it ends
 * the ones listed here. Registered in card 2+ processes only; touched on the main thread only.
 */
internal object CardActivities : Application.ActivityLifecycleCallbacks {
    private val live = mutableSetOf<Activity>()

    fun finishAll() = live.toList().forEach { it.finish() }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        live += activity
    }

    override fun onActivityDestroyed(activity: Activity) {
        live -= activity
    }

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}

/**
 * apk-plus137 multi-node cards: closes card 2, 3 or 4 when another card's bar asks for it (a long press on this card's
 * button). Each card has its own manifest entry in its own process, so the close runs where the card lives.
 */
open class CloseCardReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CLOSE || SlotContext.isMainSlot) {
            Logger.w { "CloseCardReceiver: ignoring ${intent.action}" }
            return
        }
        val app = context.applicationContext as? MeshUtilApplication ?: return
        // The process ends inside closeThisCard, so the pending result is finished only if the close fails.
        val pending = goAsync()
        val failed = CoroutineExceptionHandler { _, e -> Logger.w(e) { "Card ${SlotContext.slot}: close failed" } }
        CoroutineScope(SupervisorJob() + Dispatchers.Main + failed).launch {
            try {
                closeThisCard(app, app.slotRegistry, front = null)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_CLOSE = "org.meshtastic.app.CLOSE_CARD"
    }
}

/** [CloseCardReceiver] of card 2, in process `:slot2`. */
class CloseCardReceiverSlot2 : CloseCardReceiver()

/** [CloseCardReceiver] of card 3, in process `:slot3`. */
class CloseCardReceiverSlot3 : CloseCardReceiver()

/** [CloseCardReceiver] of card 4, in process `:slot4`. */
class CloseCardReceiverSlot4 : CloseCardReceiver()
