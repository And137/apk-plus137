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
package org.meshtastic.ios.cards

import co.touchlab.kermit.Logger
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.plugin.module.dsl.koinApplication
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.database.DatabaseManager
import org.meshtastic.core.datastore.di.DataStoreScope
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.repository.MeshNotificationManager
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.core.service.MeshLogCleanup
import org.meshtastic.core.service.MeshServiceOrchestrator
import org.meshtastic.ios.di.IosKoinApp
import org.meshtastic.ios.platform.IosAppLifecycle
import org.meshtastic.ios.platform.IosLinkJournal
import platform.Foundation.NSUserDefaults

/** What a card button shows: the connected node's short name and the connection state, while the card is open. */
data class CardStatus(val nodeName: String?, val state: ConnectionState)

/**
 * apk-plus137 multi-node cards: one card, a complete copy of the app's services with one radio connection.
 *
 * Its own Koin application ([koinApplication], not the global `startKoin`) holds the stock iOS graph with
 * [cardModule] on top, so the shared code runs unchanged per card, as it does in Android's per-card processes. The UI
 * reaches it through `KoinIsolatedContext`.
 */
class IosCard internal constructor(val slot: Int) {
    val koinApp: KoinApplication = koinApplication<IosKoinApp>().also { it.modules(cardModule(slot)) }
    val koin: Koin
        get() = koinApp.koin

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val lifecycle = IosAppLifecycle(koin.get())

    /**
     * The card's own view models. Compose keeps view models in the nearest [ViewModelStoreOwner] by class, so with one
     * owner for the whole app a card would get the view models another card created, bound to that card's Koin (its
     * radio, its databases). Android has one per process.
     */
    val viewModelStoreOwner: ViewModelStoreOwner =
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }

    /** The card's node and connection, for its button. */
    val status: Flow<CardStatus> =
        combine(koin.get<ServiceRepository>().connectionState, koin.get<NodeRepository>().ourNodeInfo) { state, node ->
            CardStatus(node?.user?.short_name?.takeIf { it.isNotBlank() }, state)
        }
            .distinctUntilChanged()

    /** Starts the card's services: what the single-node app did once at launch. */
    internal fun start() {
        IosLinkJournal.log("card $slot started")
        // Nothing in the shared code asks for notification permission on iOS; this also installs the delegate that
        // shows banners while the app is in front.
        koin.get<MeshNotificationManager>().initChannels()
        lifecycle.install()
        koin.get<MeshServiceOrchestrator>().start()
        // No WorkManager on iOS, so the hourly mesh log cleanup runs as long as the card.
        scope.launch(ioDispatcher) { koin.get<MeshLogCleanup>().runHourly() }
    }

    /** Disconnects the node, clears the card's notifications and releases its files, so the card can open again. */
    internal suspend fun close() {
        IosLinkJournal.log("card $slot closed")
        // Its view models still observe the card's databases; clear them before those close.
        viewModelStoreOwner.viewModelStore.clear()
        koin.get<MeshServiceOrchestrator>().stop()
        lifecycle.uninstall()
        scope.cancel()
        koin.get<MeshNotificationManager>().clearNotifications()
        // The orchestrator says goodbye to the node on a detached coroutine (~150 ms); let it finish first.
        delay(CLOSE_DRAIN_MS)
        runCatching { koin.get<DatabaseManager>().close() }
            .onFailure { Logger.w(it) { "Card $slot: closing its databases failed" } }
        // Cancelling the stores' scope releases their files: a store opened again on the same file would throw while
        // the old one is still active.
        koin.get<DataStoreScope>().cancel()
        koinApp.close()
    }

    private companion object {
        const val CLOSE_DRAIN_MS = 500L
    }
}

/**
 * The open cards and which one is on screen, for the whole process. Card 1 is always open; cards 2 and 3 open from
 * their buttons and close with a long press, as on Android. The open cards are remembered, so they come back (and
 * reconnect) when iOS relaunches the app. Main thread only.
 */
object IosCardHost {
    const val MAX_CARDS = 3

    private const val OPEN_CARDS_KEY = "apkplus137.openCards"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cards = mutableMapOf<Int, IosCard>()

    /** Cards still shutting down, by slot: the same card must not open again on its files until that is done. */
    private val closing = mutableMapOf<Int, Job>()

    private val _openCards = MutableStateFlow<Map<Int, IosCard>>(emptyMap())

    /** The open cards by slot. */
    val openCards: StateFlow<Map<Int, IosCard>> = _openCards.asStateFlow()

    private val _activeSlot = MutableStateFlow(1)

    /** The card on screen. */
    val activeSlot: StateFlow<Int> = _activeSlot.asStateFlow()

    private var started = false

    /** Opens card 1 and the cards that were open last time. Safe to call more than once. */
    fun startUp() {
        if (started) return
        started = true
        openCard(1)
        restoredSlots().forEach(::openCard)
    }

    fun card(slot: Int): IosCard? = cards[slot]

    /** Brings card [slot] to the screen, opening it first if needed. */
    fun show(slot: Int) {
        if (slot !in 1..MAX_CARDS) return
        val pendingClose = closing[slot]
        if (pendingClose != null) {
            // Reopened right after a close: wait until the old card has let go of its files.
            scope.launch {
                pendingClose.join()
                show(slot)
            }
            return
        }
        openCard(slot)
        _activeSlot.value = slot
    }

    /** Closes card [slot] (2 or 3) and shows card 1. */
    fun close(slot: Int) {
        if (slot == 1) return
        val card = cards.remove(slot) ?: return
        publish()
        if (_activeSlot.value == slot) _activeSlot.value = 1
        val job = scope.launch { card.close() }
        closing[slot] = job
        job.invokeOnCompletion { scope.launch { closing.remove(slot) } }
    }

    private fun openCard(slot: Int) {
        if (slot in cards) return
        val card = IosCard(slot)
        cards[slot] = card
        card.start()
        publish()
    }

    private fun publish() {
        _openCards.value = cards.toMap()
        val extra = cards.keys.filter { it != 1 }.sorted().joinToString(",")
        NSUserDefaults.standardUserDefaults.setObject(extra, forKey = OPEN_CARDS_KEY)
    }

    private fun restoredSlots(): List<Int> =
        NSUserDefaults.standardUserDefaults.stringForKey(OPEN_CARDS_KEY)
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in 2..MAX_CARDS }
            .orEmpty()
}
