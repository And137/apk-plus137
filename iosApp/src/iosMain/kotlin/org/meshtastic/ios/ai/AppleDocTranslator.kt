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
import org.meshtastic.feature.docs.translation.DocTranslationCache
import org.meshtastic.feature.docs.translation.DocTranslationService
import org.meshtastic.feature.docs.translation.DownloadResult
import org.meshtastic.feature.docs.translation.MarkdownTranslationSegmenter
import org.meshtastic.feature.docs.translation.TranslationResult
import org.meshtastic.feature.docs.translation.md5Hash

private const val DOCS_SOURCE = "en"
private const val ESTIMATED_PAIR_SIZE_MB = 60

/**
 * Translates English documentation pages with Apple's Translation framework, keeping the markdown structure
 * ([MarkdownTranslationSegmenter]) and caching each page. Unlike ML Kit, Apple downloads only after the user agrees in
 * its own sheet, so a missing language is reported instead of fetched silently.
 */
internal class AppleDocTranslator(private val cache: DocTranslationCache) : DocTranslationService {

    @Suppress("ReturnCount")
    override suspend fun translatePage(pageId: String, markdown: String, targetLocale: String): TranslationResult {
        val bridge = AppleAi.bridge
        if (bridge == null || !bridge.translationSupported()) return TranslationResult.Unavailable
        val sourceHash = md5Hash(markdown)
        cache.get(pageId, targetLocale, sourceHash)?.let {
            return TranslationResult.Success(it)
        }

        var missing = false
        val translated =
            MarkdownTranslationSegmenter.translateMarkdown(markdown) { text ->
                if (missing) return@translateMarkdown text
                val result = bridge.translateText(text, DOCS_SOURCE, targetLocale)
                when (result.code) {
                    AppleAiBridge.TRANSLATED -> result.value ?: text

                    AppleAiBridge.NEEDS_DOWNLOAD -> {
                        missing = true
                        text
                    }

                    else -> text
                }
            }
        return if (missing) {
            TranslationResult.ModelDownloadRequired(targetLocale, ESTIMATED_PAIR_SIZE_MB)
        } else {
            cache.put(pageId, targetLocale, sourceHash, translated)
            TranslationResult.Success(translated)
        }
    }

    override suspend fun isLanguageAvailable(locale: String): Boolean = AppleAi.bridge?.translationSupported() == true

    override suspend fun downloadLanguageModel(locale: String): DownloadResult {
        val bridge = AppleAi.bridge ?: return DownloadResult.Failed("Translation is not available")
        val error = bridge.prepare(DOCS_SOURCE, locale)
        if (error != null) Logger.w { "Docs language download for $locale failed: $error" }
        return if (error == null) DownloadResult.Success else DownloadResult.Failed(error)
    }
}
