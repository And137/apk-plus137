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
package org.meshtastic.ios.ai

import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.first
import org.meshtastic.core.database.entity.DiscoveryPresetResultEntity
import org.meshtastic.core.database.entity.DiscoverySessionEntity
import org.meshtastic.feature.discovery.DiscoverySummaryGenerator
import org.meshtastic.feature.discovery.ai.DiscoverySummaryAiProvider

private const val TEMPERATURE = 0.3
private const val MAX_OUTPUT_TOKENS = 200
private const val INSTRUCTIONS =
    "You summarise LoRa mesh radio scan results for the user in plain, short sentences. Use only the numbers given."

/**
 * Discovery summaries written by Apple's on-device model from the same prompts the Android Gemini Nano provider uses,
 * falling back to [DiscoverySummaryGenerator]'s own text when the model is off or fails.
 */
internal class AppleSummaryProvider(private val generator: DiscoverySummaryGenerator) : DiscoverySummaryAiProvider {

    override val isAvailable: Boolean = true

    override suspend fun generateSessionSummary(
        session: DiscoverySessionEntity,
        presetResults: List<DiscoveryPresetResultEntity>,
    ): String = generate(generator.buildSessionPrompt(session, presetResults)) {
        generator.generateSessionSummary(session, presetResults)
    }

    override suspend fun generatePresetSummary(result: DiscoveryPresetResultEntity): String =
        generate(generator.buildPresetPrompt(result)) { generator.generatePresetSummary(result) }

    private suspend fun generate(prompt: String, fallback: () -> String): String {
        val bridge =
            AppleAi.bridge?.takeIf { it.modelAvailability() == AppleAiBridge.MODEL_AVAILABLE } ?: return fallback()
        val outcome =
            bridge.generateFlow(INSTRUCTIONS, prompt, TEMPERATURE, MAX_OUTPUT_TOKENS).first {
                it !is AppleGeneration.Partial
            }
        return when (outcome) {
            is AppleGeneration.Done -> outcome.text.trim().ifBlank { fallback() }

            else -> {
                Logger.w { "Apple model summary failed, using the computed one: $outcome" }
                fallback()
            }
        }
    }
}
