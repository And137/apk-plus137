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
package org.meshtastic.core.common.log

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import co.touchlab.kermit.platformLogWriter
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLock
import platform.Foundation.NSUserDefaults
import kotlin.concurrent.Volatile

/**
 * The app's recent Kermit lines, kept in memory for the Debug screen's log viewer and export, since an installed app's
 * console can only be read with a Mac attached. A release build keeps lines only while the user has switched capture on
 * (Settings > Debug); a debug build always does. Nothing leaves the phone unless the user exports it. Lines take the
 * shape of Android's `logcat -v time` (`MM-dd HH:mm:ss.SSS L/tag: message`), so the same viewer and filters work. The
 * buffer lives as long as the process, a suspension included.
 */
object IosLogBuffer : LogWriter() {
    private const val MAX_LINES = 10_000

    private val lines = ArrayDeque<String>()
    private val lock = NSLock()
    private val formatter = NSDateFormatter().apply { dateFormat = "MM-dd HH:mm:ss.SSS" }
    private const val CAPTURE_KEY = "ios_app_log_capture"

    /** Set for a debug build, whose buffer always captures and whose switch cannot turn it off. */
    var alwaysOn: Boolean = false
        private set

    @Volatile private var capturing = false

    /** Whether lines are being kept now. */
    val isCapturing: Boolean
        get() = capturing

    /**
     * Sends Kermit's output to the system log, as before, and to this buffer, which keeps lines while capture is on.
     * Call once at launch; [alwaysOn] for a debug build.
     */
    fun install(alwaysOn: Boolean) {
        this.alwaysOn = alwaysOn
        capturing = alwaysOn || NSUserDefaults.standardUserDefaults.boolForKey(CAPTURE_KEY)
        Logger.setLogWriters(platformLogWriter(), this)
    }

    /** The user's switch: remembered across launches. Turning it off drops what was kept. */
    fun setCapture(on: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(on, CAPTURE_KEY)
        capturing = alwaysOn || on
        if (!capturing) {
            lock.lock()
            try {
                lines.clear()
            } finally {
                lock.unlock()
            }
        }
    }

    override fun isLoggable(tag: String, severity: Severity): Boolean = capturing && severity >= Severity.Debug

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        val line = buildString {
            append(formatter.stringFromDate(NSDate()))
            append(' ')
            append(severity.name.first()) // V/D/I/W/E/A, the viewer's level filter
            append('/')
            append(tag.ifEmpty { "MeshPlus" })
            append(": ")
            append(message)
            if (throwable != null) {
                append('\n')
                append(throwable.stackTraceToString())
            }
        }
        lock.lock()
        try {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
        } finally {
            lock.unlock()
        }
    }

    fun snapshot(): String {
        lock.lock()
        try {
            return lines.joinToString("\n")
        } finally {
            lock.unlock()
        }
    }
}
