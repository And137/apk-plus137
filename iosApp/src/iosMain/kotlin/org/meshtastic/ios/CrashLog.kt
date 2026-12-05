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
package org.meshtastic.ios

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile
import kotlin.experimental.ExperimentalNativeApi

/**
 * Keeps the last uncaught Kotlin exception in Documents/last-crash.txt. The system crash report only says "Kotlin
 * exception"; this file has its message and stack. Documents is visible in the Files app (UIFileSharingEnabled).
 */
@OptIn(ExperimentalNativeApi::class, ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun installCrashLog() {
    previousHook = setUnhandledExceptionHook { throwable ->
        runCatching {
            val report = "${NSDate()}\n${throwable.stackTraceToString()}"
            NSString.create(string = report)
                .writeToFile(
                    "${iosDataDir()}/last-crash.txt",
                    atomically = true,
                    encoding = NSUTF8StringEncoding,
                    error = null,
                )
        }
        previousHook?.invoke(throwable)
    }
}

@OptIn(ExperimentalNativeApi::class)
private var previousHook: ReportUnhandledExceptionHook? = null
