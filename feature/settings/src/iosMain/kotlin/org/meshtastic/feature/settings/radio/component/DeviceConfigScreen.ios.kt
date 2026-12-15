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
@file:Suppress("MagicNumber", "ReturnCount") // calendar and time zone arithmetic with its own constants

package org.meshtastic.feature.settings.radio.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.resetSystemTimeZone
import platform.Foundation.systemTimeZone
import platform.Foundation.timeIntervalSince1970
import kotlin.math.abs

/**
 * The phone's time zone as the POSIX string the radio wants (`CET-1CEST,M3.5.0,M10.5.0/3`). It used to be a fixed
 * "GMT0", so "use phone time zone" set the radio to UTC whatever the phone showed.
 */
@Composable actual fun rememberSystemTimeZonePosixString(): String = remember { systemTimeZonePosixString() }

private fun systemTimeZonePosixString(): String {
    // The system zone is cached by the process; reset it so a zone changed since launch is seen.
    NSTimeZone.resetSystemTimeZone()
    val zone = NSTimeZone.systemTimeZone
    val now = NSDate.dateWithTimeIntervalSince1970(NSDate().timeIntervalSince1970)
    val rules = findDaylightRules(zone, now)
    return if (rules == null) {
        formatAbbreviation(zone.abbreviationForDate(now), zone.secondsFromGMTForDate(now).toInt()) +
            formatPosixOffset(zone.secondsFromGMTForDate(now).toInt())
    } else {
        buildString {
            append(formatAbbreviation(rules.standardAbbreviation, rules.standardOffset))
            append(formatPosixOffset(rules.standardOffset))
            append(formatAbbreviation(rules.daylightAbbreviation, rules.daylightOffset))
            if (rules.daylightOffset - rules.standardOffset != SECONDS_PER_HOUR) {
                append(formatPosixOffset(rules.daylightOffset))
            }
            append(",").append(rules.start).append(",").append(rules.end)
        }
    }
}

private class DaylightRules(
    val standardOffset: Int,
    val daylightOffset: Int,
    val standardAbbreviation: String?,
    val daylightAbbreviation: String?,
    val start: String,
    val end: String,
)

/** The zone's next two clock changes, as POSIX `Mm.w.d/time` rules, or null when it has no daylight saving time. */
private fun findDaylightRules(zone: NSTimeZone, now: NSDate): DaylightRules? {
    val first = zone.nextDaylightSavingTimeTransitionAfterDate(now) ?: return null
    val second = zone.nextDaylightSavingTimeTransitionAfterDate(first) ?: return null
    var start: String? = null
    var end: String? = null
    var standardOffset = 0
    var daylightOffset = 0
    var standardAbbreviation: String? = null
    var daylightAbbreviation: String? = null
    for (transition in listOf(first, second)) {
        val before = NSDate.dateWithTimeIntervalSince1970(transition.timeIntervalSince1970 - 1.0)
        val offsetBefore = zone.secondsFromGMTForDate(before).toInt()
        val offsetAfter = zone.secondsFromGMTForDate(transition).toInt()
        // POSIX gives the time of the change as the wall clock just before it.
        val rule = formatRule(transition.timeIntervalSince1970.toLong() + offsetBefore)
        if (offsetAfter > offsetBefore) {
            start = rule
            standardOffset = offsetBefore
            daylightOffset = offsetAfter
            daylightAbbreviation = zone.abbreviationForDate(transition)
        } else {
            end = rule
            standardAbbreviation = zone.abbreviationForDate(transition)
        }
    }
    if (start == null || end == null) return null
    return DaylightRules(standardOffset, daylightOffset, standardAbbreviation, daylightAbbreviation, start, end)
}

/** `Mmonth.week.weekday[/hour[:minute]]` for a wall-clock time given as seconds since 1970 in local time. */
private fun formatRule(localSeconds: Long): String {
    val days = localSeconds.floorDiv(SECONDS_PER_DAY)
    val secondOfDay = (localSeconds - days * SECONDS_PER_DAY).toInt()
    val (month, day, daysInMonth) = civilFromDays(days)
    // 1970-01-01 was a Thursday; POSIX counts Sunday as 0.
    val weekday = (days + THURSDAY).mod(DAYS_PER_WEEK).toInt()
    val occurrence = if (day + DAYS_PER_WEEK > daysInMonth) LAST_WEEK else (day - 1) / DAYS_PER_WEEK.toInt() + 1
    val hour = secondOfDay / SECONDS_PER_HOUR
    val minute = secondOfDay % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    return buildString {
        append("M$month.$occurrence.$weekday")
        if (hour != DEFAULT_RULE_HOUR || minute != 0) {
            append("/$hour")
            if (minute != 0) append(":${minute.toString().padStart(2, '0')}")
        }
    }
}

/** Month (1-12), day of month and the month's length for a day count since 1970-01-01 (proleptic Gregorian). */
private fun civilFromDays(daysSinceEpoch: Long): Triple<Int, Int, Int> {
    val z = daysSinceEpoch + DAYS_TO_YEAR_ZERO
    val era = z.floorDiv(DAYS_PER_ERA)
    val dayOfEra = z - era * DAYS_PER_ERA
    val yearOfEra =
        (dayOfEra - dayOfEra / DAYS_PER_4_YEARS + dayOfEra / DAYS_PER_100_YEARS - dayOfEra / DAYS_PER_ERA_END) /
            DAYS_PER_YEAR
    val year = yearOfEra + era * YEARS_PER_ERA
    val dayOfYear = dayOfEra - (DAYS_PER_YEAR * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthIndex = (5 * dayOfYear + 2) / DAYS_PER_5_MONTHS
    val day = (dayOfYear - (DAYS_PER_5_MONTHS * monthIndex + 2) / 5 + 1).toInt()
    val month = (if (monthIndex < MONTH_INDEX_YEAR_END) monthIndex + 3 else monthIndex - 9).toInt()
    val resultYear = if (month <= 2) year + 1 else year
    return Triple(month, day, daysInMonth(resultYear, month))
}

private fun daysInMonth(year: Long, month: Int): Int = when (month) {
    2 -> if (year % 4 == 0L && (year % 100 != 0L || year % 400 == 0L)) 29 else 28

    4,
    6,
    9,
    11,
    -> 30

    else -> 31
}

/** A letters-only abbreviation as is; "GMT+1" style names (all iOS gives most zones) become POSIX `<+01>`. */
private fun formatAbbreviation(abbreviation: String?, offsetSeconds: Int): String {
    if (!abbreviation.isNullOrEmpty() && abbreviation.all { it.isLetter() } && !abbreviation.startsWith("GMT")) {
        return abbreviation
    }
    if (abbreviation == "GMT" || abbreviation == "UTC") return abbreviation
    val total = abs(offsetSeconds)
    val hours = total / SECONDS_PER_HOUR
    val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val sign = if (offsetSeconds < 0) "-" else "+"
    val name = sign + hours.toString().padStart(2, '0') + if (minutes != 0) minutes.toString().padStart(2, '0') else ""
    return "<$name>"
}

/** POSIX offsets count west of Greenwich: UTC+1 is `-1`; minutes and seconds only when not zero. */
private fun formatPosixOffset(offsetSeconds: Int): String {
    val posix = -offsetSeconds
    val total = abs(posix)
    val hours = total / SECONDS_PER_HOUR
    val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val seconds = total % SECONDS_PER_MINUTE
    return buildString {
        if (posix < 0) append("-")
        append(hours)
        if (minutes != 0 || seconds != 0) {
            append(":").append(minutes.toString().padStart(2, '0'))
            if (seconds != 0) append(":").append(seconds.toString().padStart(2, '0'))
        }
    }
}

private const val SECONDS_PER_MINUTE = 60
private const val SECONDS_PER_HOUR = 3600
private const val SECONDS_PER_DAY = 86_400L
private const val DAYS_PER_WEEK = 7L
private const val THURSDAY = 4L
private const val LAST_WEEK = 5
private const val DEFAULT_RULE_HOUR = 2
private const val DAYS_TO_YEAR_ZERO = 719_468L
private const val DAYS_PER_ERA = 146_097L
private const val DAYS_PER_4_YEARS = 1_460L
private const val DAYS_PER_100_YEARS = 36_524L
private const val DAYS_PER_ERA_END = 146_096L
private const val DAYS_PER_YEAR = 365L
private const val YEARS_PER_ERA = 400L
private const val DAYS_PER_5_MONTHS = 153L
private const val MONTH_INDEX_YEAR_END = 10L
