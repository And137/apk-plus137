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
@file:Suppress("MatchingDeclarationName")

package org.meshtastic.core.common.util

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDateFormatterStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.autoupdatingCurrentLocale
import platform.Foundation.countryCode
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.languageCode
import platform.Foundation.localTimeZone
import platform.Foundation.localeIdentifier
import platform.darwin.inet_pton
import platform.posix.AF_INET6
import kotlin.math.abs

/** iOS date formatting through NSDateFormatter, mirroring the styles of the JVM implementation. */
actual object DateFormatter {
    private val shortTimeFormatter = formatter(date = NSDateFormatterNoStyle, time = NSDateFormatterShortStyle)
    private val mediumTimeFormatter = formatter(date = NSDateFormatterNoStyle, time = NSDateFormatterMediumStyle)
    private val shortDateFormatter = formatter(date = NSDateFormatterShortStyle, time = NSDateFormatterNoStyle)
    private val shortDateTimeFormatter = formatter(date = NSDateFormatterShortStyle, time = NSDateFormatterMediumStyle)

    // Autoupdating locale and local time zone follow system changes without rebuilding the formatters.
    private fun formatter(date: NSDateFormatterStyle, time: NSDateFormatterStyle) = NSDateFormatter().apply {
        dateStyle = date
        timeStyle = time
        locale = NSLocale.autoupdatingCurrentLocale
        timeZone = NSTimeZone.localTimeZone
    }

    private fun NSDateFormatter.format(timestampMillis: Long): String =
        stringFromDate(NSDate.dateWithTimeIntervalSince1970(timestampMillis / MILLIS_PER_SECOND))

    actual fun formatRelativeTime(timestampMillis: Long): String {
        val deltaMillis = nowMillis - timestampMillis
        val absDeltaMillis = abs(deltaMillis)
        val suffix = if (deltaMillis >= 0) "ago" else "from now"

        return when {
            absDeltaMillis < MINUTE_MILLIS -> if (deltaMillis >= 0) "just now" else "in a moment"
            absDeltaMillis < HOUR_MILLIS -> "${absDeltaMillis / MINUTE_MILLIS}m $suffix"
            absDeltaMillis < DAY_MILLIS -> "${absDeltaMillis / HOUR_MILLIS}h $suffix"
            else -> "${absDeltaMillis / DAY_MILLIS}d $suffix"
        }
    }

    actual fun formatDateTime(timestampMillis: Long): String = shortDateTimeFormatter.format(timestampMillis)

    actual fun formatShortDate(timestampMillis: Long): String = if ((nowMillis - timestampMillis) <= DAY_MILLIS) {
        shortTimeFormatter.format(timestampMillis)
    } else {
        shortDateFormatter.format(timestampMillis)
    }

    actual fun formatTime(timestampMillis: Long): String = shortTimeFormatter.format(timestampMillis)

    actual fun formatTimeWithSeconds(timestampMillis: Long): String = mediumTimeFormatter.format(timestampMillis)

    actual fun formatDate(timestampMillis: Long): String = shortDateFormatter.format(timestampMillis)

    actual fun formatDateTimeShort(timestampMillis: Long): String = shortDateTimeFormatter.format(timestampMillis)
}

// Same source as the JVM: the region table in core:common, keyed by the system locale's region.
actual fun getSystemMeasurementSystem(): MeasurementSystem = measurementSystemForRegion(currentRegionCode())

// CLDR unitPreferenceData lists these regions as defaulting to Fahrenheit; everywhere else is Celsius.
actual fun getSystemTemperatureUnit(): TemperatureUnit = when (currentRegionCode().uppercase()) {
    "US",
    "BS",
    "BZ",
    "KY",
    "PR",
    "PW",
    -> TemperatureUnit.FAHRENHEIT

    else -> TemperatureUnit.CELSIUS
}

actual fun currentLocaleCode(): String = NSLocale.currentLocale.languageCode

actual fun currentRegionCode(): String = NSLocale.currentLocale.countryCode.orEmpty()

// NSLocale identifiers look like "pl_PL" or "en_US@calendar=gregorian"; BCP 47 wants "pl-PL".
actual fun currentLocaleTag(): String = NSLocale.currentLocale.localeIdentifier.substringBefore('@').replace('_', '-')

/** Same rules as the JVM version: any IPv4 (nodes may sit on routed subnets), localhost, IPv6, or a domain name. */
actual fun String?.isValidAddress(): Boolean {
    val value = this?.trim()
    return when {
        value.isNullOrEmpty() -> false
        value == LOCALHOST -> true
        IPV4_PATTERN.matches(value) -> value.split('.').all { segment -> segment.toIntOrNull() in 0..MAX_IPV4_SEGMENT }
        value.contains(':') -> isIpv6Address(value)
        else -> DOMAIN_PATTERN.matches(value)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun isIpv6Address(value: String): Boolean = memScoped {
    inet_pton(AF_INET6, value, allocArray<ByteVar>(IPV6_ADDRESS_BYTES)) == 1
}

private val IPV4_PATTERN = Regex("^(?:\\d{1,3}\\.){3}\\d{1,3}${'$'}")
private val DOMAIN_PATTERN = Regex("^(?=.{1,253}${'$'})(?:(?!-)[A-Za-z0-9-]{1,63}(?<!-)\\.)+[A-Za-z]{2,63}${'$'}")

private const val MILLIS_PER_SECOND = 1000.0
private const val MINUTE_MILLIS = 60_000L
private const val HOUR_MILLIS = 3_600_000L
private const val DAY_MILLIS = 86_400_000L
private const val MAX_IPV4_SEGMENT = 255
private const val IPV6_ADDRESS_BYTES = 16
private const val LOCALHOST = "localhost"
