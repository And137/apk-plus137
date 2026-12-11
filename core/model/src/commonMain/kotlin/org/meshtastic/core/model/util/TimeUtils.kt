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

package org.meshtastic.core.model.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.meshtastic.core.common.util.nowInstant
import kotlin.time.Duration.Companion.hours

/**
 * How long a node may stay silent and still count as online, in hours. The user sets it in the app settings (the
 * preferences module feeds [setHours]); every online check (node list, map, counters, widgets) reads it from here.
 */
object OnlineWindow {
    const val DEFAULT_HOURS = 2

    /** The choices offered in the settings. */
    val CHOICES_HOURS: List<Int> = listOf(1, 2, 4, 6, 8, 12, 24, 48, 72)

    private val hoursState = MutableStateFlow(DEFAULT_HOURS)

    val hours: StateFlow<Int>
        get() = hoursState

    /** Values below 1 fall back to the default, so a damaged preference cannot make every node look inactive. */
    fun setHours(value: Int) {
        hoursState.value = if (value >= 1) value else DEFAULT_HOURS
    }
}

/**
 * How recently a node must have been heard to count as online, in seconds.
 *
 * Exposed as well as applied by [onlineTimeThreshold] because not every caller has the wall clock to hand: the map's
 * filter rules are pure functions given a `now`, so they compare against this window rather than re-reading the clock.
 */
val ONLINE_WINDOW_SECONDS: Long
    get() = OnlineWindow.hours.value.hours.inWholeSeconds

fun onlineTimeThreshold(): Int = (nowInstant - OnlineWindow.hours.value.hours).epochSeconds.toInt()
