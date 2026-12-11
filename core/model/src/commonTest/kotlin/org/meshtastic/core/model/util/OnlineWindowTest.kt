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

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OnlineWindowTest {
    @AfterTest fun reset() = OnlineWindow.setHours(OnlineWindow.DEFAULT_HOURS)

    @Test
    fun windowFollowsTheSetting() {
        OnlineWindow.setHours(6)
        assertEquals(6L * 3600, ONLINE_WINDOW_SECONDS)
        val sixHours = onlineTimeThreshold()
        OnlineWindow.setHours(1)
        assertTrue(onlineTimeThreshold() > sixHours)
    }

    @Test
    fun invalidValueFallsBackToTheDefault() {
        OnlineWindow.setHours(0)
        assertEquals(OnlineWindow.DEFAULT_HOURS, OnlineWindow.hours.value)
    }
}
