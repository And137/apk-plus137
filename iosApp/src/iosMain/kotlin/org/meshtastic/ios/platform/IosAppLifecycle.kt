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

package org.meshtastic.ios.platform

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.InterfaceId
import org.meshtastic.core.model.MeshActivity
import org.meshtastic.core.repository.RadioInterfaceService
import org.meshtastic.proto.Heartbeat
import org.meshtastic.proto.ToRadio
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid
import platform.posix.F_GETFD
import platform.posix.SIGPIPE
import platform.posix.SIG_IGN
import platform.posix.fcntl
import platform.posix.signal

/**
 * Keeps a TCP radio usable across the app going to the background.
 *
 * iOS suspends the app a few seconds after the screen locks, and a suspended app's sockets die: there is no background
 * mode for a plain TCP client (Bluetooth has bluetooth-central). So this asks for the short background grace period iOS
 * grants, which covers a quick screen lock. On return after a longer absence it probes the link with a heartbeat and
 * restarts the TCP transport only when the radio stays silent, instead of waiting out the reconnect backoff a dead
 * socket leaves behind. While suspended, [IosBackgroundRefresh] wakes the app now and then to run [refresh], so queued
 * messages still arrive and notify, late but without the user opening the app.
 */
class IosAppLifecycle(private val radio: RadioInterfaceService) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var backgroundTask: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid
    private var backgroundedAt = 0L

    /** The notification observer tokens, kept so [uninstall] can remove them when a card closes. */
    private val observers = mutableListOf<Any>()

    @OptIn(ExperimentalForeignApi::class)
    fun install() {
        // A write into a socket the peer closed while the app was suspended raises SIGPIPE, which kills the process
        // without a Kotlin exception. Ignored, the write fails with EPIPE instead, and the transport reconnects.
        signal(SIGPIPE, SIG_IGN)

        val center = NSNotificationCenter.defaultCenter
        observers +=
            center.addObserverForName(
                UIApplicationDidEnterBackgroundNotification,
                null,
                NSOperationQueue.mainQueue,
            ) { _ ->
                onBackground()
            }
        observers +=
            center.addObserverForName(
                UIApplicationWillEnterForegroundNotification,
                null,
                NSOperationQueue.mainQueue,
            ) { _ ->
                onForeground()
            }
    }

    /** Stops following the app's state (a multi-node card is closing) and gives back any background time held. */
    fun uninstall() {
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        endBackgroundTask()
        scope.cancel()
    }

    private fun onBackground() {
        backgroundedAt = nowMillis
        if (!isTcp()) return
        Logger.i { "to background, TCP ${radio.connectionState.value}" }
        IosBackgroundRefresh.schedule()
        endBackgroundTask()
        backgroundTask =
            UIApplication.sharedApplication.beginBackgroundTaskWithName("tcp-radio") {
                // Out of grace time: the socket goes down with the suspension, onForeground brings it back.
                Logger.i { "grace time over, iOS suspends the app" }
                endBackgroundTask()
            }
    }

    private fun onForeground() {
        endBackgroundTask()
        if (!isTcp()) return
        val away = nowMillis - backgroundedAt
        val state = radio.connectionState.value
        Logger.i { "to foreground, ${openFileDescriptors()} open file descriptors" }
        if (state != ConnectionState.Connected) {
            Logger.i { "back after ${away / MILLIS_PER_SECOND}s in $state, restarting the TCP transport" }
            scope.launch { radio.restartTransport() }
            return
        }
        if (away <= BACKGROUND_GRACE_MS) return
        scope.launch { reviveLink("back after ${away / MILLIS_PER_SECOND}s") }
    }

    /**
     * One background refresh, run when iOS wakes the suspended app: bring the TCP link back, then stay up while the
     * radio delivers what it queued during the suspension, so the messages land in the database and notify. Returns
     * well inside the ~30 s iOS gives a refresh.
     */
    suspend fun refresh() {
        val started = nowMillis
        if (!isTcp()) {
            Logger.i { "refresh: not on TCP, nothing to do" }
            return
        }
        Logger.i { "refresh: ${openFileDescriptors()} open file descriptors" }
        when (val state = radio.connectionState.value) {
            ConnectionState.Connected -> reviveLink("refresh")

            // A cold launch is already connecting; restarting would only throw that attempt away.
            ConnectionState.Connecting -> Logger.i { "refresh: already connecting" }

            else -> {
                Logger.i { "refresh: in $state, restarting the TCP transport" }
                radio.restartTransport()
            }
        }
        val connected =
            withTimeoutOrNull(REFRESH_CONNECT_TIMEOUT_MS) {
                radio.connectionState.first { it == ConnectionState.Connected }
            }
        if (connected == null) {
            Logger.i { "refresh: could not reach the radio (${radio.connectionState.value})" }
            return
        }
        // The config download, the queued packets and the history replay arrive in bursts; leave once the radio has
        // been quiet for a moment.
        var frames = 0
        withTimeoutOrNull(REFRESH_DRAIN_MAX_MS) {
            while (true) {
                withTimeoutOrNull(REFRESH_QUIET_MS) { radio.meshActivity.first { it is MeshActivity.Receive } } ?: break
                frames++
            }
        }
        Logger.i {
            "refresh: done in ${(nowMillis - started) / MILLIS_PER_SECOND}s, $frames bursts of radio data"
        }
    }

    /**
     * Probes a link that still reads Connected after a suspension and restarts the TCP transport if it is dead.
     *
     * The read loop was frozen with the rest of the app, so nothing has noticed yet whether the socket died. It may
     * just as well have survived, and a needless restart flashes the connecting state and re-downloads the config.
     */
    private suspend fun reviveLink(reason: String) {
        val generation = radio.sessionGeneration.value
        if (isRadioAnswering()) {
            Logger.i { "$reason: the TCP link is still alive" }
            return
        }
        // A new session that is already up (the transport's own reconnect, the user) needs no help. One still
        // connecting may be waiting out a backoff, so restart it anyway.
        val replaced = radio.sessionGeneration.value != generation
        if (replaced && radio.connectionState.value == ConnectionState.Connected) {
            Logger.i { "$reason: no answer, but the transport already reconnected" }
            return
        }
        Logger.i { "$reason: no answer from the radio, restarting the TCP transport" }
        radio.restartTransport()
    }

    /**
     * Sends a heartbeat and waits for any frame from the radio. The firmware answers a heartbeat with a queueStatus
     * packet, so a live link replies well within [PROBE_TIMEOUT_MS].
     */
    private suspend fun isRadioAnswering(): Boolean = coroutineScope {
        // Subscribed before sending, so a fast reply is not missed.
        val reply =
            async(start = CoroutineStart.UNDISPATCHED) {
                withTimeoutOrNull(PROBE_TIMEOUT_MS) { radio.meshActivity.first { it is MeshActivity.Receive } }
            }
        if (!radio.trySendToRadio(heartbeat())) {
            reply.cancel()
            return@coroutineScope false
        }
        reply.await() != null
    }

    /**
     * A heartbeat with its own nonce. The firmware drops a write identical to the previous one, and nonce 1 triggers a
     * mesh-wide NodeInfo ping, so the nonce comes from the clock and stays clear of both.
     */
    private fun heartbeat(): ByteArray {
        val nonce = (nowMillis / MILLIS_PER_SECOND % Int.MAX_VALUE).toInt().coerceAtLeast(2)
        return ToRadio.Builder()
            .also { it.heartbeat = Heartbeat.Builder().also { hb -> hb.nonce = nonce }.build() }
            .build()
            .encode()
    }

    private fun endBackgroundTask() {
        val task = backgroundTask
        if (task == UIBackgroundTaskInvalid) return
        backgroundTask = UIBackgroundTaskInvalid
        UIApplication.sharedApplication.endBackgroundTask(task)
    }

    /**
     * How many file descriptors the process has open. Ktor's socket selector fails, and takes the app down, once a
     * socket gets a descriptor past FD_SETSIZE (1024); this shows whether the count creeps up towards it.
     */
    @OptIn(ExperimentalForeignApi::class)
    private fun openFileDescriptors(): Int = (0 until FD_SCAN_LIMIT).count { fcntl(it, F_GETFD) != -1 }

    private fun isTcp(): Boolean = radio.getDeviceAddress()?.firstOrNull() == InterfaceId.TCP.id

    private companion object {
        /** iOS grants about 30 s of background time; anything longer means the app was suspended. */
        const val BACKGROUND_GRACE_MS = 25_000L

        /** How long a live link gets to answer the heartbeat. */
        const val PROBE_TIMEOUT_MS = 3_000L

        /** Budget for a refresh, which gets about 30 s: probe 3 s + connect 10 s + drain 12 s. */
        const val REFRESH_CONNECT_TIMEOUT_MS = 10_000L
        const val REFRESH_DRAIN_MAX_MS = 12_000L

        /** Silence that ends the drain; the history replay starts ~2.5 s after connecting. */
        const val REFRESH_QUIET_MS = 4_000L

        const val MILLIS_PER_SECOND = 1_000L

        /** Past FD_SETSIZE, so a leak that already crossed it still shows. */
        const val FD_SCAN_LIMIT = 4_096
    }
}
