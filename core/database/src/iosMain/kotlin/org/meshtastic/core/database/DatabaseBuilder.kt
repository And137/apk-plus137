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
@file:Suppress("TooManyFunctions")

package org.meshtastic.core.database

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import org.meshtastic.core.database.MeshtasticDatabase.Companion.configureCommon
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** Returns a [RoomDatabase.Builder] configured for iOS with the given [dbName]. */
actual fun getDatabaseBuilder(dbName: String): RoomDatabase.Builder<MeshtasticDatabase> =
    getDatabaseBuilderIn(getDatabaseDirectory(), dbName)

/**
 * apk-plus137 multi-node cards: the folder where card [slot] keeps its node databases and per-connection stores. Card 1
 * keeps the Documents folder as always (no migration); card N uses `Documents/slots/slotN`, like Android's
 * `files/slots/slotN`. All cards run in one process on iOS, so the folder is passed around instead of read from the
 * process as Android does.
 */
@OptIn(ExperimentalForeignApi::class)
fun cardDataDirectory(slot: Int): Path {
    if (slot == 1) return getDatabaseDirectory()
    val dir = documentDirectory() + "/slots/slot$slot"
    NSFileManager.defaultManager.createDirectoryAtPath(dir, true, null, null)
    return dir.toPath()
}

/** A [RoomDatabase.Builder] for [dbName] in [dir] (see [cardDataDirectory]). */
fun getDatabaseBuilderIn(dir: Path, dbName: String): RoomDatabase.Builder<MeshtasticDatabase> =
    Room.databaseBuilder<MeshtasticDatabase>(
        name = databaseFileIn(dir, dbName).toString(),
        factory = { MeshtasticDatabaseConstructor.initialize() },
    )
        .configureCommon()
        .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))

/** The main file of database [dbName] in [dir]. */
fun databaseFileIn(dir: Path, dbName: String): Path = dir.resolve("$dbName.db")

/** Deletes database [dbName] and its Room-associated files from [dir]. */
@OptIn(ExperimentalForeignApi::class)
fun deleteDatabaseIn(dir: Path, dbName: String) {
    for (suffix in listOf(".db", ".db-wal", ".db-shm")) {
        NSFileManager.defaultManager.removeItemAtPath(dir.resolve("$dbName$suffix").toString(), null)
    }
}

/** Returns a [RoomDatabase.Builder] configured for an in-memory iOS database. */
actual fun getInMemoryDatabaseBuilder(): RoomDatabase.Builder<MeshtasticDatabase> =
    Room.inMemoryDatabaseBuilder<MeshtasticDatabase>(factory = { MeshtasticDatabaseConstructor.initialize() })
        .configureCommon()
        .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))

/** Returns the iOS directory where database files are stored. */
actual fun getDatabaseDirectory(): Path = documentDirectory().toPath()

/** Returns the iOS path of the main database file for [dbName]. */
actual fun getDatabaseFile(dbName: String): Path = databaseFileIn(getDatabaseDirectory(), dbName)

/** Deletes the database and its Room-associated files on iOS. */
actual fun deleteDatabase(dbName: String) = deleteDatabaseIn(getDatabaseDirectory(), dbName)

/** Returns the system FileSystem for iOS. */
actual fun getFileSystem(): FileSystem = FileSystem.SYSTEM

private object PreferencesSerializer : OkioSerializer<Preferences> {
    override val defaultValue: Preferences
        get() = emptyPreferences()

    override suspend fun readFrom(source: BufferedSource): Preferences {
        // iOS stub: return an empty Preferences instance instead of crashing.
        return emptyPreferences()
    }

    override suspend fun writeTo(t: Preferences, sink: BufferedSink) {
        // iOS stub: no-op to avoid crashing on write.
    }
}

/** Creates an iOS DataStore for database preferences. */
@OptIn(ExperimentalForeignApi::class)
actual fun createDatabaseDataStore(name: String): DataStore<Preferences> {
    val dir = documentDirectory() + "/datastore"
    NSFileManager.defaultManager.createDirectoryAtPath(dir, true, null, null)
    return DataStoreFactory.create(
        storage =
        OkioStorage(
            fileSystem = FileSystem.SYSTEM,
            serializer = PreferencesSerializer,
            producePath = { (dir + "/$name.preferences_pb").toPath() },
        ),
    )
}

/**
 * apk-plus137 multi-node cards: the DatabaseManager store [name] of a card whose folder is [dir], kept in a real
 * preferences file. Unlike [createDatabaseDataStore] (a stub that keeps nothing) it remembers which database was used
 * last, so a card reopens its node's database.
 */
fun createDatabaseDataStoreIn(dir: Path, name: String, scope: CoroutineScope): DataStore<Preferences> {
    val storeDir = dir.resolve("datastore")
    FileSystem.SYSTEM.createDirectories(storeDir)
    return PreferenceDataStoreFactory.createWithPath(
        corruptionHandler = ReplaceFileCorruptionHandler(produceNewData = { emptyPreferences() }),
        scope = scope,
        produceFile = { storeDir.resolve("$name.preferences_pb") },
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun documentDirectory(): String {
    val documentDirectory =
        NSFileManager.defaultManager.URLForDirectory(
            directory = NSDocumentDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = false,
            error = null,
        )
    return requireNotNull(documentDirectory?.path)
}
