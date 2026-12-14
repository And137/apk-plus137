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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.core.annotation.KoinViewModel
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.repository.CommandSender

/** Progress of a backup next hop check: which destination is being traced and how long its reply is awaited. */
data class BackupCheckProgress(val index: Int, val total: Int, val dest: Int, val secondsLeft: Int)

/**
 * Sends one traceroute per chosen destination, [WAIT_SECONDS] apart, so that the connected node learns the backup next
 * hop of each from the reply (FW+ 13719 sets it from the forward path). Can be stopped at any time. A reply that comes
 * after its wait still counts: the node handles it whenever it arrives.
 */
@KoinViewModel
class BackupCheckViewModel(private val commandSender: CommandSender) : ViewModel() {

    private val _progress = MutableStateFlow<BackupCheckProgress?>(null)

    /** Null while nothing runs. */
    val progress: StateFlow<BackupCheckProgress?> = _progress.asStateFlow()

    private val _finished = MutableStateFlow(false)

    /** True after a run reached its last destination; cleared by [dismissFinished]. */
    val finished: StateFlow<Boolean> = _finished.asStateFlow()

    private var job: Job? = null

    fun start(destinations: List<Int>) {
        if (job?.isActive == true || destinations.isEmpty()) return
        _finished.value = false
        job = viewModelScope.launch {
            try {
                destinations.forEachIndexed { index, dest ->
                    safeCatching { commandSender.requestTraceroute(commandSender.generatePacketId(), dest) }
                        .onFailure { Logger.w(it) { "Backup check traceroute to $dest failed" } }
                    // The node accepts one traceroute from the app per 10 s; the half second covers clock skew.
                    for (left in WAIT_SECONDS downTo 1) {
                        _progress.value = BackupCheckProgress(index + 1, destinations.size, dest, left)
                        delay(SECOND_MS)
                    }
                    delay(MARGIN_MS)
                }
                _finished.value = true
            } finally {
                _progress.value = null
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun dismissFinished() {
        _finished.value = false
    }

    private companion object {
        const val WAIT_SECONDS = 10
        const val SECOND_MS = 1_000L
        const val MARGIN_MS = 500L
    }
}
