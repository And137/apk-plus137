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
package org.meshtastic.feature.settings.radio.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.meshtastic.core.common.util.nowMillis

private const val COOLDOWN_MS = 10L * 60 * 1000
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L

/**
 * When each trace-based check of the manual next hops may be started again, kept for the life of the app (leaving the
 * screen does not shorten it): a check sends a traceroute per destination, and the mesh should not be loaded by
 * repeats.
 */
internal object ManualRouteCooldown {
    private val until = mutableMapOf<String, Long>()

    fun key(kind: String, node: Int) = "$kind-$node"

    fun untilMillis(key: String): Long = until[key] ?: 0L

    fun start(key: String) {
        until[key] = nowMillis + COOLDOWN_MS
    }
}

/** Seconds left of the cooldown that ends at [untilMillis] (epoch millis), ticking once a second; 0 when over. */
@Composable
internal fun rememberCooldownSecondsLeft(untilMillis: Long): Long {
    var left by remember(untilMillis) { mutableLongStateOf(secondsUntil(untilMillis)) }
    LaunchedEffect(untilMillis) {
        while (left > 0) {
            delay(MILLIS_PER_SECOND)
            left = secondsUntil(untilMillis)
        }
    }
    return left
}

private fun secondsUntil(untilMillis: Long): Long =
    ((untilMillis - nowMillis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).coerceAtLeast(0L)

/** [seconds] as m:ss. */
internal fun formatCooldown(seconds: Long): String =
    "${seconds / SECONDS_PER_MINUTE}:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"
