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
package org.meshtastic.core.database

import okio.Path
import org.meshtastic.core.database.di.DatabaseDataStore
import org.meshtastic.core.di.CoroutineDispatchers

/**
 * apk-plus137 multi-node cards: a [DatabaseManager] whose node databases live in one card's folder [dir] (see
 * [cardDataDirectory]).
 *
 * On iOS every card runs in the same process, so the platform functions the base class uses ([getDatabaseDirectory],
 * [getDatabaseFile], [getDatabaseBuilder], [deleteDatabase]) cannot tell the cards apart. This overrides the hooks the
 * base class offers for that (its tests use them to place files in a temporary folder), so each card opens, lists,
 * evicts and deletes only its own files, and two cards never write the same database.
 */
class IosCardDatabaseManager(private val dir: Path, datastore: DatabaseDataStore, dispatchers: CoroutineDispatchers) :
    DatabaseManager(datastore, dispatchers) {

    override fun databaseFileFor(dbName: String): Path = databaseFileIn(dir, dbName)

    override fun buildDatabase(dbName: String): MeshtasticDatabase = getDatabaseBuilderIn(dir, dbName).build()

    override fun applyPendingRestore(dbName: String) {
        applyStagedRestore(dbName, databaseFileIn(dir, dbName), getFileSystem())
    }

    override fun deleteDatabaseFiles(dbName: String) = deleteDatabaseIn(dir, dbName)

    override fun listExistingDbNames(): List<String> {
        val fs = getFileSystem()
        if (!fs.exists(dir)) return emptyList()
        return fs.list(dir)
            .asSequence()
            .map { it.name }
            .filter(::isDatabaseFileName)
            .map { it.removeSuffix(".db") }
            .distinct()
            .toList()
    }

    override fun hasDatabaseFor(address: String?): Boolean {
        if (address.isNullOrBlank() || address == "n") return false
        return getFileSystem().exists(databaseFileIn(dir, buildDbName(address)))
    }
}
