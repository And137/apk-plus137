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
package org.meshtastic.ios.platform

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTask
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSinceNow

/**
 * Background app refresh for a TCP radio.
 *
 * A suspended app's TCP socket is gone and iOS has no background mode that keeps one alive, so messages sent while the
 * phone is locked wait in the radio's queue (and its history). This asks iOS to wake the app now and then; each wake
 * runs [IosAppLifecycle.refresh], which reconnects and takes in what is waiting, so notifications show up late instead
 * of only when the app is opened. iOS alone decides when a refresh runs: from about [INTERVAL_SECONDS] to hours apart,
 * never in Low Power Mode, and never after the user swipes the app away. It needs no network beyond the radio's LAN.
 */
object IosBackgroundRefresh {
    /** Must match `BGTaskSchedulerPermittedIdentifiers` in Info.plist. */
    private const val TASK_ID = "io.github.and137.meshplus137.refresh"

    /** The earliest iOS may run the next refresh; a hint, iOS usually waits longer. */
    private const val INTERVAL_SECONDS = 15.0 * 60

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Registers the refresh handler. iOS accepts this only before the app finishes launching, so the Swift shell calls
     * it from its initializer. [lifecycles] starts the app's services if the wake launched the process cold and returns
     * one lifecycle per open multi-node card.
     */
    fun register(lifecycles: () -> List<IosAppLifecycle>) {
        val registered =
            BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(TASK_ID, usingQueue = null) { task ->
                if (task != null) run(task, lifecycles)
            }
        if (!registered) Logger.w { "IosBackgroundRefresh: registration refused, check Info.plist" }
    }

    /** Asks for the next refresh. A new request replaces a pending one, so calling this often is harmless. */
    @OptIn(ExperimentalForeignApi::class)
    fun schedule() {
        val request = BGAppRefreshTaskRequest(identifier = TASK_ID)
        request.earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(INTERVAL_SECONDS)
        if (!BGTaskScheduler.sharedScheduler.submitTaskRequest(request, error = null)) {
            IosLinkJournal.log("could not schedule a refresh (Background App Refresh off or Low Power Mode?)")
        }
    }

    private fun run(task: BGTask, lifecycles: () -> List<IosAppLifecycle>) {
        IosLinkJournal.log("woken by iOS for a refresh")
        // The chain only continues if every wake asks for the next one.
        schedule()
        val job =
            scope.launch {
                try {
                    // iOS calls this handler on a background queue. On a cold launch the UI may start Koin on the
                    // main thread at the same moment; starting it here as well left the main thread blocked on the
                    // lazy init while that init waited on the main thread, until iOS ran out of time for the refresh.
                    val cards = withContext(Dispatchers.Main) { lifecycles() }
                    if (cards.isEmpty()) IosLinkJournal.log("refresh: the app did not start")
                    // The cards' radios are independent, so they refresh side by side within the one wake.
                    coroutineScope { cards.forEach { launch { it.refresh() } } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.w(e) { "IosBackgroundRefresh: refresh failed" }
                    IosLinkJournal.log("refresh failed: $e")
                }
            }
        // Out of time: stop; the completion below then reports the refresh as unfinished.
        task.expirationHandler = {
            IosLinkJournal.log("refresh: iOS ran out of time for it")
            job.cancel()
        }
        job.invokeOnCompletion { cause -> task.setTaskCompletedWithSuccess(cause == null) }
    }
}
