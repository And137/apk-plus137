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
package org.meshtastic.core.model

import org.meshtastic.core.common.util.currentLocaleCode
import org.meshtastic.proto.Config.LoRaConfig.ModemPreset

/** Languages whose users know the modem presets by their English (firmware) names and want them left untranslated. */
private val KEEP_ENGLISH_PRESET_LANGUAGES = setOf("pl")

/** The firmware's own English preset name, as radio users say it (e.g. "LongFast"). */
fun ModemPreset.englishName(): String = when (this) {
    ModemPreset.SHORT_TURBO -> "ShortTurbo"
    ModemPreset.SHORT_FAST -> "ShortFast"
    ModemPreset.SHORT_SLOW -> "ShortSlow"
    ModemPreset.MEDIUM_FAST -> "MediumFast"
    ModemPreset.MEDIUM_SLOW -> "MediumSlow"
    ModemPreset.MEDIUM_TURBO -> "MediumTurbo"
    ModemPreset.LONG_FAST -> "LongFast"
    ModemPreset.LONG_SLOW -> "LongSlow"
    ModemPreset.LONG_MODERATE -> "LongMod"
    ModemPreset.VERY_LONG_SLOW -> "VLongSlow"
    ModemPreset.LONG_TURBO -> "LongTurbo"
    ModemPreset.LITE_FAST -> "LiteFast"
    ModemPreset.LITE_SLOW -> "LiteSlow"
    ModemPreset.NARROW_FAST -> "NarrowFast"
    ModemPreset.NARROW_SLOW -> "NarrowSlow"
    ModemPreset.TINY_FAST -> "TinyFast"
    ModemPreset.TINY_SLOW -> "TinySlow"
}

/** The English name where the current language keeps presets untranslated, otherwise null. */
fun ModemPreset.untranslatedLabelOrNull(): String? =
    if (currentLocaleCode() in KEEP_ENGLISH_PRESET_LANGUAGES) englishName() else null
