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
@file:Suppress("ReturnCount")

package org.meshtastic.ios.cards

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import co.touchlab.kermit.Logger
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.plugin.module.dsl.koinApplication
import org.meshtastic.core.common.IosCardRegistry
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.database.DatabaseManager
import org.meshtastic.core.database.IosOpenCardDatabases
import org.meshtastic.core.datastore.di.DataStoreScope
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.InterfaceId
import org.meshtastic.core.repository.FirmwareUpdateStatusRepository
import org.meshtastic.core.repository.MeshNotificationManager
import org.meshtastic.core.repository.MeshPrefs
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.repository.RadioPrefs
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.core.service.MeshLogCleanup
import org.meshtastic.core.service.MeshServiceOrchestrator
import org.meshtastic.feature.connections.NO_DEVICE_SELECTED
import org.meshtastic.ios.di.IosKoinApp
import org.meshtastic.ios.platform.IosAppLifecycle
import platform.Foundation.NSUserDefaults

/** What a card button shows: the connected node's short name and the connection state, while the card is open. */
data class CardStatus(val nodeName: String?, val state: ConnectionState)

/**
 * apk-plus137 multi-node cards: one card, a complete copy of the app's services with one radio connection.
 *
 * Its own Koin application ([koinApplication], not the global `startKoin`) holds the stock iOS graph with [cardModule]
 * on top, so the shared code runs unchanged per card, as it does in Android's per-card processes. The UI reaches it
 * through `KoinIsolatedContext`.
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
        Logger.i { "card $slot started" }
        // Nothing in the shared code asks for notification permission on iOS; this also installs the delegate that
        // shows banners while the app is in front.
        koin.get<MeshNotificationManager>().initChannels()
        lifecycle.install()
        koin.get<MeshServiceOrchestrator>().start()
        // No WorkManager on iOS, so the hourly mesh log cleanup runs as long as the card.
        scope.launch(ioDispatcher) { koin.get<MeshLogCleanup>().runHourly() }
        // Which node this card holds, so another card is not opened on it (they would fight over its one connection).
        scope.launch { koin.get<MeshPrefs>().deviceAddress.collect { IosCardRegistry.publishDevice(slot, it) } }
        // iOS lists no bonded devices: remember each Bluetooth radio this card connects to, for "show remembered".
        scope.launch {
            combine(koin.get<MeshPrefs>().deviceAddress, koin.get<ServiceRepository>().connectionState) {
                    address,
                    state,
                ->
                address.takeIf { state == ConnectionState.Connected }
            }
                .collect { address ->
                    if (address != null && address.firstOrNull() == InterfaceId.BLUETOOTH.id) {
                        koin.get<UiPrefs>().rememberConnectedBle(address.drop(1))
                    }
                }
        }
        // The radio's Bluetooth name as the firmware builds it (getDeviceName), since iOS can show only the start of
        // the advertised one: short name, "_" and the last 4 hex digits of the MAC (the low 16 bits of the node num).
        scope.launch {
            combine(
                koin.get<MeshPrefs>().deviceAddress,
                koin.get<ServiceRepository>().connectionState,
                koin.get<NodeRepository>().ourNodeInfo,
            ) { address, state, node ->
                val shortName = node?.user?.short_name?.takeIf { it.isNotBlank() }
                val connected = state == ConnectionState.Connected
                val bleAddress = address?.takeIf { connected && it.firstOrNull() == InterfaceId.BLUETOOTH.id }
                if (bleAddress != null && node != null && shortName != null) {
                    bleAddress.drop(1) to bleDeviceName(shortName, node.num)
                } else {
                    null
                }
            }
                .distinctUntilChanged()
                .collect { pair ->
                    pair?.let { (address, name) -> koin.get<UiPrefs>().rememberBleName(address, name) }
                }
        }
    }

    /** True while this card runs a firmware update. */
    val firmwareUpdating: Flow<Boolean> =
        koin
            .get<FirmwareUpdateStatusRepository>()
            .let { firmware ->
                combine(firmware.progress, firmware.status) { progress, status ->
                    progress != null || status.isOtaUpdateActive
                }
            }
            .distinctUntilChanged()

    /**
     * Whether this card's update may use Bluetooth: anything but a TCP or serial link. Read when the update starts; an
     * nRF52 DFU moves the card's address to the bootloader and back while it runs.
     */
    internal fun updateMayUseBluetooth(): Boolean {
        val kind = koin.get<MeshPrefs>().deviceAddress.value?.firstOrNull()
        return kind != InterfaceId.TCP.id && kind != InterfaceId.SERIAL.id
    }

    /** The Bluetooth node this card let go of for another card's firmware update, to reconnect to afterwards. */
    private var pausedAddress: String? = null

    /** Lets go of the card's Bluetooth node for another card's firmware update; a TCP or serial node stays. */
    internal suspend fun pauseBluetooth() {
        val address = koin.get<MeshPrefs>().deviceAddress.value
        if (pausedAddress != null || !address.isBluetooth()) return
        Logger.i { "card $slot: Bluetooth link paused for a firmware update on another card" }
        pausedAddress = address
        koin.get<RadioController>().setDeviceAddress(NO_DEVICE_SELECTED)
    }

    /** Reconnects the node [pauseBluetooth] let go of, unless the user picked another node meanwhile. */
    internal suspend fun resumeBluetooth() {
        val address = pausedAddress ?: return
        pausedAddress = null
        val current = koin.get<MeshPrefs>().deviceAddress.value
        if (current != null && current != NO_DEVICE_SELECTED) return
        Logger.i { "card $slot: reconnecting its Bluetooth node after the firmware update" }
        koin.get<RadioController>().setDeviceAddress(address)
    }

    /** Disconnects the card's node and forgets it, as "Disconnect" on the Connections screen does. */
    internal suspend fun disconnect() {
        Logger.i { "card $slot: disconnecting its node" }
        koin.get<RadioPrefs>().setDevName(null)
        koin.get<RadioController>().setDeviceAddress(NO_DEVICE_SELECTED)
    }

    /**
     * Disconnects and forgets the node, clears the card's notifications and releases its files, so the card can open
     * again, idle: a closed card that comes back does not reconnect to the node it held.
     */
    internal suspend fun close() {
        Logger.i { "card $slot closed" }
        runCatching { disconnect() }.onFailure { Logger.w(it) { "Card $slot: forgetting its node failed" } }
        // Its view models still observe the card's databases; clear them before those close.
        viewModelStoreOwner.viewModelStore.clear()
        koin.get<MeshServiceOrchestrator>().stop()
        lifecycle.uninstall()
        scope.cancel()
        IosCardRegistry.publishDevice(slot, null)
        koin.get<MeshNotificationManager>().clearNotifications()
        // The orchestrator says goodbye to the node on a detached coroutine (~150 ms); let it finish first.
        delay(CLOSE_DRAIN_MS)
        runCatching { koin.get<DatabaseManager>().close() }
            .onFailure { Logger.w(it) { "Card $slot: closing its databases failed" } }
        IosOpenCardDatabases.clear(slot)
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
 * The open cards and which one is on screen, for the whole process. Card 1 is always open; cards 2 to 4 open from their
 * buttons and close with a long press, as on Android. The open cards are remembered, so they come back (and reconnect)
 * when iOS relaunches the app. Main thread only.
 */
object IosCardHost {
    const val MAX_CARDS = 4

    /** Cards 2 and 3 open last time (from before card 1 could close; card 1 was then always open). */
    private const val OLD_OPEN_CARDS_KEY = "apkplus137.openCards"

    /** Every card open last time, card 1 included. */
    private const val OPEN_CARDS_KEY = "apkplus137.openCardsAll"

    /**
     * How long a firmware update must have been over before the cards it paused reconnect: past the success message
     * nothing is transferred any more, so this only rides out a step change that drops the progress for a moment.
     */
    private const val RESUME_AFTER_UPDATE_MS = 2_000L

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

    /** Opens the cards that were open last time (card 1 if none). Safe to call more than once. */
    fun startUp() {
        if (started) return
        started = true
        // The shared code's card questions (isMainAppInstance, cardHoldingDevice) are about the card on screen.
        IosCardRegistry.activeSlot = { _activeSlot.value }
        val slots = restoredSlots().ifEmpty { listOf(1) }
        slots.forEach(::openCard)
        _activeSlot.value = slots.first()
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

    /**
     * Closes card [slot] and shows another open card. The app needs one card, so the last open card is not closed: its
     * node is disconnected instead (as "Disconnect" on the Connections screen does), leaving an empty card.
     */
    fun close(slot: Int) {
        Logger.i { "close of card $slot requested (open: ${slot in cards}, closing: ${slot in closing})" }
        val open = cards[slot] ?: return
        if (cards.size == 1) {
            scope.launch { open.disconnect() }
            return
        }
        val card = cards.remove(slot) ?: return
        publish()
        if (_activeSlot.value == slot) _activeSlot.value = cards.keys.min()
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
        scope.launch { card.firmwareUpdating.collectLatest { updating -> onFirmwareUpdate(card, updating) } }
    }

    /** The cards each Bluetooth firmware update paused, by the updating card's slot. */
    private val pausedForUpdate = mutableMapOf<Int, List<IosCard>>()

    /**
     * A firmware transfer over Bluetooth on [card] shares the phone's radio with the other cards' Bluetooth links, and
     * a tester saw an nRF52 update break off with several nodes connected that way. The other Bluetooth cards let go of
     * their nodes for the whole update and reconnect once it has been over for [RESUME_AFTER_UPDATE_MS] (the update's
     * progress drops out briefly between its steps); TCP and serial cards stay connected. Runs under collectLatest, so
     * an update that resumes cancels the pending reconnect.
     */
    private suspend fun onFirmwareUpdate(card: IosCard, updating: Boolean) {
        val slot = card.slot
        if (updating) {
            if (slot in pausedForUpdate || !card.updateMayUseBluetooth()) return
            val others = cards.filterKeys { it != slot }.values.toList()
            pausedForUpdate[slot] = others
            others.forEach { other ->
                runCatching { other.pauseBluetooth() }.onFailure { Logger.w(it) { "card ${other.slot}: pause failed" } }
            }
        } else {
            if (slot !in pausedForUpdate) return
            delay(RESUME_AFTER_UPDATE_MS)
            pausedForUpdate.remove(slot)?.forEach { other ->
                if (cards[other.slot] === other) {
                    runCatching { other.resumeBluetooth() }
                        .onFailure { Logger.w(it) { "card ${other.slot}: reconnect failed" } }
                }
            }
        }
    }

    private fun publish() {
        _openCards.value = cards.toMap()
        NSUserDefaults.standardUserDefaults.setObject(cards.keys.sorted().joinToString(","), forKey = OPEN_CARDS_KEY)
    }

    private fun restoredSlots(): List<Int> {
        val defaults = NSUserDefaults.standardUserDefaults
        val saved = defaults.stringForKey(OPEN_CARDS_KEY) ?: defaults.stringForKey(OLD_OPEN_CARDS_KEY)?.let { "1,$it" }
        return saved
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in 1..MAX_CARDS }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }
}

private fun String?.isBluetooth(): Boolean = this?.firstOrNull() == InterfaceId.BLUETOOTH.id

private const val MAC_SUFFIX_MASK = 0xFFFF
private const val HEX = 16
private const val MAC_SUFFIX_DIGITS = 4

/** "Shortname_abcd", or "Meshtastic_abcd" while the short name is the default "abcd", as the firmware names it. */
private fun bleDeviceName(shortName: String, nodeNum: Int): String {
    val suffix = (nodeNum and MAC_SUFFIX_MASK).toString(HEX).padStart(MAC_SUFFIX_DIGITS, '0')
    return if (shortName == suffix) "Meshtastic_$suffix" else "${shortName}_$suffix"
}
