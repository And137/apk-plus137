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
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import org.meshtastic.ios.iosDataDir
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLock
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

/**
 * Appends background and reconnect events to Documents/background-refresh.txt, besides the console log.
 *
 * When iOS wakes the app on its own, nothing is attached to read the console, so this file is the only record of
 * whether and when the wakes happened. Documents is visible in the Files app (UIFileSharingEnabled). A test aid: drop
 * it (and its calls) before an official release.
 */
object IosLinkJournal {
    private const val FILE_NAME = "background-refresh.txt"

    /** Past this size the file starts over, so it never grows without bound. */
    private const val MAX_BYTES = 256L * 1024L

    private val path by lazy { "${iosDataDir()}/$FILE_NAME".toPath() }
    private val formatter by lazy { NSDateFormatter().apply { dateFormat = "yyyy-MM-dd HH:mm:ss" } }
    private val lock = NSLock()

    /** Debug builds only: a release build never writes the file, so it cannot ship by accident. */
    @OptIn(ExperimentalNativeApi::class)
    private val enabled = Platform.isDebugBinary

    fun log(message: String) {
        Logger.i { "IosLinkJournal: $message" }
        if (!enabled) return
        // Writers are the main queue and the refresh coroutine; keep their lines whole.
        lock.lock()
        try {
            val fs = FileSystem.SYSTEM
            if ((fs.metadataOrNull(path)?.size ?: 0L) > MAX_BYTES) fs.delete(path)
            fs.appendingSink(path).buffer().use { it.writeUtf8("${formatter.stringFromDate(NSDate())} $message\n") }
        } catch (e: Exception) {
            Logger.w(e) { "IosLinkJournal: could not write $FILE_NAME" }
        } finally {
            lock.unlock()
        }
    }
}
