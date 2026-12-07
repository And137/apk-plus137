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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FwPlusAirtimeLimitsTest {

    @Test
    fun `tx allowance stops where the region duty cycle reaches the whole hour`() {
        assertEquals(90, maxUsefulTxUtilAllowance(10f)) // EU 868
        assertEquals(98, maxUsefulTxUtilAllowance(2.5f)) // EU 866, rounded up so 100% stays reachable
    }

    @Test
    fun `regions without a duty cycle get no tx allowance`() {
        assertNull(maxUsefulTxUtilAllowance(100f))
    }

    @Test
    fun `an unreported region limit keeps the full range`() {
        assertEquals(100, maxUsefulTxUtilAllowance(0f))
    }
}
