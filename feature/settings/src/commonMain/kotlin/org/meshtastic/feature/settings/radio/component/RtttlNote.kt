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

import kotlin.math.pow

/** One RTTTL note: [frequencyHz] is 0 for a pause. */
internal data class RtttlNote(val frequencyHz: Double, val durationMs: Int)

/** Name, defaults and notes. */
private const val SECTIONS = 3
private const val DEFAULT_DURATION = 4
private const val DEFAULT_OCTAVE = 6
private const val DEFAULT_BPM = 63
private const val A4_HZ = 440.0
private const val A_INDEX = 9
private const val SEMITONES = 12.0
private const val REFERENCE_OCTAVE = 4
private const val MS_PER_MINUTE = 60_000
private const val BEATS_PER_WHOLE = 4
private const val DOTTED = 1.5
private val NOTE_INDEX = mapOf('c' to 0, 'd' to 2, 'e' to 4, 'f' to 5, 'g' to 7, 'a' to 9, 'b' to 11, 'h' to 11)
private const val GROUP_DURATION = 1
private const val GROUP_NOTE = 2
private const val GROUP_SHARP = 3
private const val GROUP_DOT = 4
private const val GROUP_OCTAVE = 5
private const val GROUP_DOT_AFTER_OCTAVE = 6
private val NOTE = Regex("""^(\d*)([a-hp])(#?)(\.?)(\d?)(\.?)$""")

/**
 * Parses a Nokia RTTTL ringtone, "name:d=4,o=5,b=100:8e6,8d6,p,4c#6.", the format the external notification module
 * plays. Unknown or malformed notes are skipped, so a partly broken tune still plays what it can.
 */
internal fun parseRtttl(text: String): List<RtttlNote> {
    val parts = text.trim().split(':')
    if (parts.size < SECTIONS) return emptyList()
    val defaults =
        parts[1]
            .split(',')
            .mapNotNull { entry ->
                val (key, value) = entry.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
                value.trim().toIntOrNull()?.let { key.trim().lowercase() to it }
            }
            .toMap()
    val defaultDuration = defaults["d"]?.takeIf { it > 0 } ?: DEFAULT_DURATION
    val defaultOctave = defaults["o"] ?: DEFAULT_OCTAVE
    val bpm = defaults["b"]?.takeIf { it > 0 } ?: DEFAULT_BPM
    val wholeNoteMs = MS_PER_MINUTE * BEATS_PER_WHOLE / bpm
    return parts.drop(2).joinToString(":").split(',').mapNotNull { raw ->
        val match = NOTE.find(raw.trim().lowercase()) ?: return@mapNotNull null
        val group = match.groupValues
        val duration = group[GROUP_DURATION]
        val letter = group[GROUP_NOTE]
        val sharp = group[GROUP_SHARP]
        val octave = group[GROUP_OCTAVE]
        val dotted = group[GROUP_DOT].isNotEmpty() || group[GROUP_DOT_AFTER_OCTAVE].isNotEmpty()
        val divisor = duration.toIntOrNull()?.takeIf { it > 0 } ?: defaultDuration
        var ms = wholeNoteMs.toDouble() / divisor
        if (dotted) ms *= DOTTED
        val frequency =
            if (letter == "p") {
                0.0
            } else {
                val semitone = (NOTE_INDEX.getValue(letter[0]) + if (sharp.isNotEmpty()) 1 else 0) - A_INDEX
                val octaveNumber = octave.toIntOrNull() ?: defaultOctave
                A4_HZ * 2.0.pow(semitone / SEMITONES + (octaveNumber - REFERENCE_OCTAVE))
            }
        RtttlNote(frequency, ms.toInt())
    }
}
