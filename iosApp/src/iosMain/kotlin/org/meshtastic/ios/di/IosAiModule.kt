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
package org.meshtastic.ios.di

import okio.FileSystem
import okio.Path.Companion.toPath
import org.koin.core.annotation.Module
import org.koin.core.annotation.Single
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.feature.discovery.DiscoverySummaryGenerator
import org.meshtastic.feature.discovery.ai.DiscoverySummaryAiProvider
import org.meshtastic.feature.docs.ai.AIDocAssistant
import org.meshtastic.feature.docs.ai.KeywordFallbackAssistant
import org.meshtastic.feature.docs.data.DocBundleLoader
import org.meshtastic.feature.docs.data.KeywordSearchEngine
import org.meshtastic.feature.docs.translation.DocTranslationCache
import org.meshtastic.feature.docs.translation.DocTranslationService
import org.meshtastic.feature.messaging.translation.MessageTranslationService
import org.meshtastic.ios.ai.AppleDocAssistant
import org.meshtastic.ios.ai.AppleDocTranslator
import org.meshtastic.ios.ai.AppleMessageTranslator
import org.meshtastic.ios.ai.AppleSummaryProvider
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * On-device AI for iOS through Apple's frameworks (see AppleAiBridge): Foundation Models for the docs assistant and
 * discovery summaries, Translation for messages and docs. Each falls back to the keyword search, the computed summary
 * or "unavailable" where Apple Intelligence or iOS 26 is missing.
 */
@Module
class IosAiModule {

    @Single
    fun aiDocAssistant(
        searchEngine: KeywordSearchEngine,
        bundleLoader: DocBundleLoader,
        nodeRepository: NodeRepository,
        fallback: KeywordFallbackAssistant,
    ): AIDocAssistant = AppleDocAssistant(searchEngine, bundleLoader, nodeRepository, fallback)

    @Single
    fun discoverySummaryAiProvider(generator: DiscoverySummaryGenerator): DiscoverySummaryAiProvider =
        AppleSummaryProvider(generator)

    @Single
    fun docTranslationService(): DocTranslationService {
        val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
        return AppleDocTranslator(DocTranslationCache(cacheDir = caches.toPath(), fileSystem = FileSystem.SYSTEM))
    }

    @Single fun messageTranslationService(): MessageTranslationService = AppleMessageTranslator()
}
