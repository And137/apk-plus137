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

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import org.meshtastic.core.common.SlotContext

/** What the card bar shows for one multi-node card. */
data class SlotInfo(
    val slot: Int,
    /** The card's process is running. */
    val alive: Boolean,
    /** Short name of the connected node, or null before the first connection. */
    val nodeName: String?,
    /** Selected device address (BLE MAC, TCP host, USB), so one node is not opened in two cards. */
    val deviceAddress: String?,
    val state: SlotState,
)

enum class SlotState {
    Connected,
    Connecting,
    Disconnected,
}

/**
 * apk-plus137 multi-node cards: a small store shared by all card processes. Each card writes its own entry (process id,
 * node, connection state); the card bar of every card reads all entries. Liveness comes from the process list, so a
 * card killed by the system does not linger as alive.
 */
class SlotRegistry(private val context: Context, scope: CoroutineScope) {

    private val store: DataStore<Preferences> =
        MultiProcessDataStoreFactory.create(
            serializer = PreferencesFileSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler(produceNewData = { emptyPreferences() }),
            scope = CoroutineScope(scope.coroutineContext + SupervisorJob()),
            produceFile = { context.preferencesDataStoreFile(FILE_NAME) },
        )

    /**
     * Every card, 1..[SlotContext.MAX_SLOTS], with its liveness read from the running processes. Re-read every few
     * seconds too, so a card the system killed drops out without writing anything.
     */
    val slots: Flow<List<SlotInfo>> =
        combine(store.data, ticker()) { prefs, _ ->
            val running = runningSlotPids()
            (1..SlotContext.MAX_SLOTS).map { slot ->
                val pid = prefs[pidKey(slot)]
                SlotInfo(
                    slot = slot,
                    alive = slot == SlotContext.slot || (pid != null && running[slot] == pid),
                    nodeName = prefs[nameKey(slot)],
                    deviceAddress = prefs[addressKey(slot)],
                    state =
                    prefs[stateKey(slot)]?.let { runCatching { SlotState.valueOf(it) }.getOrNull() }
                        ?: SlotState.Disconnected,
                )
            }
        }

    /** Publishes this process's card. */
    suspend fun publish(nodeName: String?, deviceAddress: String?, state: SlotState) {
        val slot = SlotContext.slot
        store.edit { prefs ->
            prefs[pidKey(slot)] = Process.myPid()
            if (nodeName != null) prefs[nameKey(slot)] = nodeName else prefs.remove(nameKey(slot))
            if (deviceAddress != null) prefs[addressKey(slot)] = deviceAddress else prefs.remove(addressKey(slot))
            prefs[stateKey(slot)] = state.name
        }
    }

    /** Marks this process's card closed (called before a card ends its process). */
    suspend fun clear() {
        val slot = SlotContext.slot
        store.edit { prefs ->
            prefs.remove(pidKey(slot))
            prefs.remove(addressKey(slot))
            prefs[stateKey(slot)] = SlotState.Disconnected.name
        }
    }

    private fun ticker(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(LIVENESS_POLL_MS)
        }
    }

    /** Pids of this app's running card processes, by card. */
    private fun runningSlotPids(): Map<Int, Int> {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyMap()
        return manager.runningAppProcesses
            .orEmpty()
            .filter {
                it.processName == context.packageName || it.processName.startsWith(context.packageName + ":slot")
            }
            .associate { SlotContext.slotOfProcess(it.processName) to it.pid }
    }

    private companion object {
        const val FILE_NAME = "slots_ds"
        const val LIVENESS_POLL_MS = 5_000L

        fun pidKey(slot: Int) = intPreferencesKey("pid_$slot")

        fun nameKey(slot: Int) = stringPreferencesKey("name_$slot")

        fun addressKey(slot: Int) = stringPreferencesKey("address_$slot")

        fun stateKey(slot: Int) = stringPreferencesKey("state_$slot")
    }
}
