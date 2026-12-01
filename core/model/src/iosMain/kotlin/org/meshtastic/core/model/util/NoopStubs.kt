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
package org.meshtastic.core.model.util

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import org.meshtastic.core.common.util.nowMillis
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.autoupdatingCurrentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

private val shortTimeFormatter = shortFormatter(withDate = false)
private val shortDateTimeFormatter = shortFormatter(withDate = true)

private fun shortFormatter(withDate: Boolean) = NSDateFormatter().apply {
    dateStyle = if (withDate) NSDateFormatterShortStyle else NSDateFormatterNoStyle
    timeStyle = NSDateFormatterShortStyle
    locale = NSLocale.autoupdatingCurrentLocale
    timeZone = NSTimeZone.localTimeZone
}

/** Time only within the last 24 hours, otherwise short date and time, as on JVM/Android. */
actual fun getShortDateTime(time: Long): String {
    val formatter = if (nowMillis - time <= DAY_MILLIS) shortTimeFormatter else shortDateTimeFormatter
    return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(time / MILLIS_PER_SECOND))
}

// Backs channel PSK and private-key generation, so it must come from the system CSPRNG and fail loudly otherwise.
@OptIn(ExperimentalForeignApi::class)
actual fun platformRandomBytes(size: Int): ByteArray {
    val bytes = ByteArray(size)
    if (size == 0) return bytes
    val status = bytes.usePinned { SecRandomCopyBytes(kSecRandomDefault, size.convert(), it.addressOf(0)) }
    check(status == errSecSuccess) { "SecRandomCopyBytes failed with status $status" }
    return bytes
}

private const val DAY_MILLIS = 86_400_000L
private const val MILLIS_PER_SECOND = 1000.0
