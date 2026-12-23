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
@file:Suppress("TooGenericExceptionCaught")

package org.meshtastic.ios.platform

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import org.meshtastic.ios.IosBuildConfig
import org.meshtastic.ios.iosDataDir
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLock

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

    /**
     * Debug builds only: a release build never writes the file, so it cannot ship by accident. Keyed on the Xcode
     * configuration (IS_DEBUG), not on how the Kotlin framework was compiled: an App Store archive links a
     * debug-compiled framework (see compile-kotlin-framework.sh) and must still keep the journal off.
     */
    private val enabled = IosBuildConfig.IS_DEBUG

    fun log(message: String) {
        Logger.i { "IosLinkJournal: $message" }
        if (!enabled) return
        append(path, MAX_BYTES, message)
    }

    private val linkLogPath by lazy { "${iosDataDir()}/$LINK_LOG_NAME".toPath() }

    /**
     * Also copies the app's connection log lines (transports, connection state, sockets) to Documents/link-log.txt,
     * since a sideloaded app's console can only be read with Xcode attached. Every line names its radio's address, so
     * the multi-node cards can be told apart. Debug builds only.
     */
    fun installLinkLog() {
        if (!enabled) return
        Logger.addLogWriter(
            object : LogWriter() {
                override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                    if ("IosLinkJournal" in message || message.endsWith("Received response: ACK")) return
                    // Firmware updates log each protocol step at debug; everything else from Info up.
                    val wanted =
                        if (FIRMWARE_PATTERN.containsMatchIn(message)) {
                            severity >= Severity.Debug
                        } else {
                            severity >= Severity.Info && LINK_PATTERN.containsMatchIn(message)
                        }
                    if (!wanted) return
                    val error = throwable?.let { " ($it)" }.orEmpty()
                    append(linkLogPath, LINK_LOG_MAX_BYTES, "${severity.name.first()} $message$error")
                }
            },
        )
    }

    private fun append(file: Path, maxBytes: Long, line: String) {
        // Writers are the main queue and background coroutines; keep their lines whole.
        lock.lock()
        try {
            val fs = FileSystem.SYSTEM
            if ((fs.metadataOrNull(file)?.size ?: 0L) > maxBytes) fs.delete(file)
            fs.appendingSink(file).buffer().use { it.writeUtf8("${formatter.stringFromDate(NSDate())} $line\n") }
        } catch (e: Exception) {
            Logger.w(e) { "IosLinkJournal: could not write ${file.name}" }
        } finally {
            lock.unlock()
        }
    }

    private const val LINK_LOG_NAME = "link-log.txt"
    private const val LINK_LOG_MAX_BYTES = 1024L * 1024L
    private val FIRMWARE_PATTERN = Regex("OTA|DFU|Dfu|[Ff]irmware|TextMenu|BackTap")
    private val LINK_PATTERN =
        Regex("Tcp|TCP|onConnectionChanged|transport|Socket|socket|Disconnect|liveness|Liveness|EOF|Connecting to|BLE")
}
