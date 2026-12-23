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

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RtttlTest {
    @Test
    fun parsesDefaultsNotesPausesAndDots() {
        val notes = parseRtttl("tune:d=4,o=5,b=120:8a,p,4c#6.,a4")
        assertEquals(4, notes.size)
        // b=120: a whole note lasts 2000 ms.
        assertEquals(RtttlNote(440.0 * 2.0, 250), notes[0].copy(frequencyHz = round(notes[0].frequencyHz)))
        assertEquals(0.0, notes[1].frequencyHz)
        assertEquals(500, notes[1].durationMs)
        assertEquals(750, notes[2].durationMs)
        assertTrue(abs(notes[2].frequencyHz - 1108.73) < 0.01)
        assertEquals(440.0, round(notes[3].frequencyHz))
    }

    @Test
    fun rejectsTextWithoutSections() {
        assertEquals(emptyList(), parseRtttl("not a ringtone"))
    }

    private fun round(value: Double) = kotlin.math.round(value * 100) / 100
}
