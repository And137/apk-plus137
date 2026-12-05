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
package org.meshtastic.ios.cards

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.database.DatabaseManager
import org.meshtastic.core.database.DatabaseProvider
import org.meshtastic.core.database.IosCardDatabaseManager
import org.meshtastic.core.database.cardDataDirectory
import org.meshtastic.core.database.createDatabaseDataStoreIn
import org.meshtastic.core.database.di.DatabaseDataStore
import org.meshtastic.core.database.di.asDatabaseDataStore
import org.meshtastic.core.datastore.di.CoreLocalConfigDataStore
import org.meshtastic.core.datastore.di.CoreLocalStatsDataStore
import org.meshtastic.core.datastore.di.CoreModuleConfigDataStore
import org.meshtastic.core.datastore.di.CorePreferencesDataStore
import org.meshtastic.core.datastore.di.DataStoreScope
import org.meshtastic.core.datastore.di.asCoreLocalConfigDataStore
import org.meshtastic.core.datastore.di.asCoreLocalStatsDataStore
import org.meshtastic.core.datastore.di.asCoreModuleConfigDataStore
import org.meshtastic.core.datastore.di.asCorePreferencesDataStore
import org.meshtastic.core.datastore.serializer.LocalConfigSerializer
import org.meshtastic.core.datastore.serializer.LocalStatsSerializer
import org.meshtastic.core.datastore.serializer.ModuleConfigSerializer
import org.meshtastic.core.prefs.di.AnalyticsDataStore
import org.meshtastic.core.prefs.di.AppDataStore
import org.meshtastic.core.prefs.di.CustomEmojiDataStore
import org.meshtastic.core.prefs.di.FilterDataStore
import org.meshtastic.core.prefs.di.HomoglyphEncodingDataStore
import org.meshtastic.core.prefs.di.MapConsentDataStore
import org.meshtastic.core.prefs.di.MapDataStore
import org.meshtastic.core.prefs.di.MapTileProviderDataStore
import org.meshtastic.core.prefs.di.MeshDataStore
import org.meshtastic.core.prefs.di.MeshLogDataStore
import org.meshtastic.core.prefs.di.RadioDataStore
import org.meshtastic.core.prefs.di.UiDataStore
import org.meshtastic.core.prefs.di.asAnalyticsDataStore
import org.meshtastic.core.prefs.di.asAppDataStore
import org.meshtastic.core.prefs.di.asCustomEmojiDataStore
import org.meshtastic.core.prefs.di.asFilterDataStore
import org.meshtastic.core.prefs.di.asHomoglyphEncodingDataStore
import org.meshtastic.core.prefs.di.asMapConsentDataStore
import org.meshtastic.core.prefs.di.asMapDataStore
import org.meshtastic.core.prefs.di.asMapTileProviderDataStore
import org.meshtastic.core.prefs.di.asMeshDataStore
import org.meshtastic.core.prefs.di.asMeshLogDataStore
import org.meshtastic.core.prefs.di.asRadioDataStore
import org.meshtastic.core.prefs.di.asUiDataStore
import org.meshtastic.core.repository.MeshNotificationManager
import org.meshtastic.ios.di.prefsStoreIn
import org.meshtastic.ios.di.protoStoreIn
import org.meshtastic.ios.iosDataDir
import org.meshtastic.ios.notification.IosMeshNotificationManager
import org.meshtastic.proto.LocalConfig
import org.meshtastic.proto.LocalModuleConfig
import org.meshtastic.proto.LocalStats
import org.meshtastic.core.common.database.DatabaseManager as SharedDatabaseManager

/**
 * apk-plus137 multi-node cards: what one card's Koin graph replaces in the stock iOS graph.
 *
 * Android runs each card in its own process, so the stock graph runs unchanged there and only file paths differ. On iOS
 * the three cards share one process, so each gets its own Koin application and this module, loaded after the stock
 * modules, points it at its own files. Like Android's per-slot stores: the node databases, the DatabaseManager store,
 * the `mesh` and `radio` preferences (the selected device) and the node config caches belong to the card; card 1 keeps
 * the paths it always had. Every other store holds app-wide settings and is ONE instance for all cards
 * ([IosSharedStores]): a second DataStore on the same file in the same process would throw.
 */
internal fun cardModule(slot: Int): Module = module {
    val dir = cardDataDirectory(slot)
    val root = dir.toString()

    single<DatabaseDataStore> {
        createDatabaseDataStoreIn(dir, "db-manager-prefs", get<DataStoreScope>()).asDatabaseDataStore()
    }
    // Node databases in the folder all cards share (card 1's), so a node keeps its history in any card.
    single { IosCardDatabaseManager(slot, cardDir = dir, sharedDir = cardDataDirectory(1), get(), get()) } binds
        arrayOf(DatabaseManager::class, DatabaseProvider::class, SharedDatabaseManager::class)

    single<MeshDataStore> { prefsStoreIn(root, "mesh", get<DataStoreScope>()).asMeshDataStore() }
    single<RadioDataStore> { prefsStoreIn(root, "radio", get<DataStoreScope>()).asRadioDataStore() }
    single<CoreLocalConfigDataStore> {
        protoStoreIn(
            root,
            LocalConfigSerializer,
            "local_config.pb",
            { LocalConfig.Builder().build() },
            get<DataStoreScope>(),
        )
            .asCoreLocalConfigDataStore()
    }
    single<CoreModuleConfigDataStore> {
        protoStoreIn(
            root,
            ModuleConfigSerializer,
            "module_config.pb",
            { LocalModuleConfig.Builder().build() },
            get<DataStoreScope>(),
        )
            .asCoreModuleConfigDataStore()
    }
    single<CoreLocalStatsDataStore> {
        protoStoreIn(
            root,
            LocalStatsSerializer,
            "local_stats.pb",
            { LocalStats.Builder().build() },
            get<DataStoreScope>(),
        )
            .asCoreLocalStatsDataStore()
    }

    single<AnalyticsDataStore> { IosSharedStores.analytics }
    single<HomoglyphEncodingDataStore> { IosSharedStores.homoglyphEncoding }
    single<AppDataStore> { IosSharedStores.app }
    single<CustomEmojiDataStore> { IosSharedStores.customEmoji }
    single<MapDataStore> { IosSharedStores.map }
    single<MapConsentDataStore> { IosSharedStores.mapConsent }
    single<MapTileProviderDataStore> { IosSharedStores.mapTileProvider }
    single<UiDataStore> { IosSharedStores.ui }
    single<MeshLogDataStore> { IosSharedStores.meshLog }
    single<FilterDataStore> { IosSharedStores.filter }
    single<CorePreferencesDataStore> { IosSharedStores.corePreferences }

    single<MeshNotificationManager> { IosMeshNotificationManager(slot) }
}

/**
 * The app-wide preference stores, one instance per process for all cards, in the files the single-node app always used
 * (so the theme, map and filter settings carry over). Their scope is the process's: they outlive any card.
 */
internal object IosSharedStores {
    private val scope = CoroutineScope(ioDispatcher + SupervisorJob())
    private val root by lazy { iosDataDir() }

    val analytics by lazy { prefsStoreIn(root, "analytics", scope).asAnalyticsDataStore() }
    val homoglyphEncoding by lazy { prefsStoreIn(root, "homoglyph_encoding", scope).asHomoglyphEncodingDataStore() }
    val app by lazy { prefsStoreIn(root, "app", scope).asAppDataStore() }
    val customEmoji by lazy { prefsStoreIn(root, "custom_emoji", scope).asCustomEmojiDataStore() }
    val map by lazy { prefsStoreIn(root, "map", scope).asMapDataStore() }
    val mapConsent by lazy { prefsStoreIn(root, "map_consent", scope).asMapConsentDataStore() }
    val mapTileProvider by lazy { prefsStoreIn(root, "map_tile_provider", scope).asMapTileProviderDataStore() }
    val ui by lazy { prefsStoreIn(root, "ui", scope).asUiDataStore() }
    val meshLog by lazy { prefsStoreIn(root, "meshlog", scope).asMeshLogDataStore() }
    val filter by lazy { prefsStoreIn(root, "filter", scope).asFilterDataStore() }
    val corePreferences by lazy { prefsStoreIn(root, "core_preferences", scope).asCorePreferencesDataStore() }
}
