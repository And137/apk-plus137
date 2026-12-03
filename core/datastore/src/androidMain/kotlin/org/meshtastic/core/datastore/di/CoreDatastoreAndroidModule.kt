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
package org.meshtastic.core.datastore.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import org.koin.core.annotation.Module
import org.koin.core.annotation.Single
import org.meshtastic.core.common.SlotContext
import org.meshtastic.core.datastore.serializer.LocalConfigSerializer
import org.meshtastic.core.datastore.serializer.LocalStatsSerializer
import org.meshtastic.core.datastore.serializer.ModuleConfigSerializer
import org.meshtastic.proto.LocalConfig
import org.meshtastic.proto.LocalModuleConfig
import org.meshtastic.proto.LocalStats

private const val USER_PREFERENCES_NAME = "user_preferences"

@Module
class PreferencesDataStoreModule {
    @Single
    fun providePreferencesDataStore(context: Context, scope: DataStoreScope): CorePreferencesDataStore =
        // apk-plus137: shared by every multi-node card (separate processes), so opened multi-process.
        MultiProcessDataStoreFactory.create(
            serializer = PreferencesFileSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler(produceNewData = { emptyPreferences() }),
            migrations =
            if (SlotContext.isMainSlot) {
                listOf(
                    SharedPreferencesMigration(context = context, sharedPreferencesName = USER_PREFERENCES_NAME),
                )
            } else {
                emptyList()
            },
            scope = scope,
            produceFile = { context.preferencesDataStoreFile(USER_PREFERENCES_NAME) },
        )
            .asCorePreferencesDataStore()
}

@Module
class LocalConfigDataStoreModule {
    @Single
    fun provideLocalConfigDataStore(context: Context, scope: DataStoreScope): CoreLocalConfigDataStore = protoStore(
        serializer = LocalConfigSerializer,
        producePath = { SlotContext.dataStoreFile(context, "local_config.pb").toOkioPath() },
        produceNewData = { LocalConfig.Builder().build() },
        scope = scope,
    )
        .asCoreLocalConfigDataStore()
}

@Module
class ModuleConfigDataStoreModule {
    @Single
    fun provideModuleConfigDataStore(context: Context, scope: DataStoreScope): CoreModuleConfigDataStore = protoStore(
        serializer = ModuleConfigSerializer,
        producePath = { SlotContext.dataStoreFile(context, "module_config.pb").toOkioPath() },
        produceNewData = { LocalModuleConfig.Builder().build() },
        scope = scope,
    )
        .asCoreModuleConfigDataStore()
}

@Module
class LocalStatsDataStoreModule {
    @Single
    fun provideLocalStatsDataStore(context: Context, scope: DataStoreScope): CoreLocalStatsDataStore = protoStore(
        serializer = LocalStatsSerializer,
        producePath = { SlotContext.dataStoreFile(context, "local_stats.pb").toOkioPath() },
        produceNewData = { LocalStats.Builder().build() },
        scope = scope,
    )
        .asCoreLocalStatsDataStore()
}

/**
 * [producePath] is an on-disk identity — changing it orphans existing user data. These stores cache the connected
 * node's config, so each multi-node card keeps its own copy ([SlotContext.dataStoreFile]; card 1 keeps the old path).
 */
private fun <T> protoStore(
    serializer: OkioSerializer<T>,
    producePath: () -> Path,
    produceNewData: () -> T,
    scope: DataStoreScope,
): DataStore<T> = DataStoreFactory.create(
    storage = OkioStorage(fileSystem = FileSystem.SYSTEM, serializer = serializer, producePath = producePath),
    corruptionHandler = ReplaceFileCorruptionHandler(produceNewData = { produceNewData() }),
    scope = scope,
)

@Module(
    includes =
    [
        PreferencesDataStoreModule::class,
        LocalConfigDataStoreModule::class,
        ModuleConfigDataStoreModule::class,
        LocalStatsDataStoreModule::class,
    ],
)
class CoreDatastoreAndroidModule
