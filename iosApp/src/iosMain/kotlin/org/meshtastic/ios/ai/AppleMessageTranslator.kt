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
import org.meshtastic.feature.messaging.translation.DownloadResult
import org.meshtastic.feature.messaging.translation.MessageTranslationService
import org.meshtastic.feature.messaging.translation.TranslationResult

/** Apple publishes no size; a language pair is in the tens of megabytes, like ML Kit's. */
private const val ESTIMATED_PAIR_SIZE_MB = 60

/**
 * Chat translation with Apple's Translation framework, on the phone. The source language is detected; languages that
 * are not installed are reported so the app can ask first, then Apple's own sheet downloads them.
 */
internal class AppleMessageTranslator : MessageTranslationService {

    override suspend fun translate(text: String, targetLocale: String): TranslationResult {
        val bridge = AppleAi.bridge
        if (text.isBlank() || bridge == null || !bridge.translationSupported()) return TranslationResult.Unavailable
        val result = bridge.translateText(text, sourceTag = null, targetTag = targetLocale)
        return when (result.code) {
            AppleAiBridge.TRANSLATED -> result.value?.let { TranslationResult.Success(it) }

            AppleAiBridge.SAME_LANGUAGE -> TranslationResult.NotRequired

            // Apple downloads a pair, so both tags travel to the download step: source first, then target.
            AppleAiBridge.NEEDS_DOWNLOAD ->
                result.value?.let {
                    TranslationResult.ModelDownloadRequired(listOf(it, targetLocale), ESTIMATED_PAIR_SIZE_MB)
                }

            else -> {
                Logger.w { "Message translation to $targetLocale unavailable: ${result.value}" }
                null
            }
        } ?: TranslationResult.Unavailable
    }

    override suspend fun isLanguageAvailable(locale: String): Boolean = AppleAi.bridge?.translationSupported() == true

    override suspend fun downloadLanguageModels(languageTags: List<String>): DownloadResult {
        val bridge = AppleAi.bridge
        val source = languageTags.firstOrNull()
        val error =
            if (bridge == null || source == null) {
                "Translation is not available"
            } else {
                bridge.prepare(source, languageTags.last())
            }
        return if (error == null) DownloadResult.Success else DownloadResult.Failed(error)
    }
}
