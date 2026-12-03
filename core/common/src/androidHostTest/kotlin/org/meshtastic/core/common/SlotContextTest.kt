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
package org.meshtastic.core.common

import org.junit.Test
import kotlin.test.assertEquals

class SlotContextTest {

    @Test
    fun `main process and unknown names are card 1`() {
        assertEquals(1, SlotContext.slotOfProcess("io.github.and137.meshplus137"))
        assertEquals(1, SlotContext.slotOfProcess(null))
        assertEquals(1, SlotContext.slotOfProcess("io.github.and137.meshplus137:remote"))
    }

    @Test
    fun `slot processes map to their card`() {
        assertEquals(2, SlotContext.slotOfProcess("io.github.and137.meshplus137:slot2"))
        assertEquals(3, SlotContext.slotOfProcess("io.github.and137.meshplus137:slot3"))
    }

    @Test
    fun `out of range slots fall back to card 1`() {
        assertEquals(1, SlotContext.slotOfProcess("io.github.and137.meshplus137:slot1"))
        assertEquals(1, SlotContext.slotOfProcess("io.github.and137.meshplus137:slot${SlotContext.MAX_SLOTS + 1}"))
    }
}
