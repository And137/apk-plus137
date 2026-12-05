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

import co.touchlab.kermit.Logger
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import okio.Path
import org.meshtastic.core.database.di.DatabaseDataStore
import org.meshtastic.core.di.CoroutineDispatchers

/**
 * apk-plus137 multi-node cards: one card's [DatabaseManager] on iOS.
 *
 * A node's database (named after the node) lives in [sharedDir], the folder all cards share, so a node keeps its
 * messages and node list whichever card it is opened in. Only the "no device" database
 * ([DatabaseConstants.DEFAULT_DB_NAME]) stays in the card's own [cardDir], so three cards without a device do not open
 * one file. Card 1's two folders are the same, the Documents folder it always used.
 *
 * All cards run in one process, so the platform functions the base class uses ([getDatabaseDirectory],
 * [getDatabaseFile], [getDatabaseBuilder], [deleteDatabase]) cannot tell the cards apart; this overrides the hooks the
 * base class offers for that (its tests place files in a temporary folder through them). Two cards never open one node
 * (the Connections screen refuses a node held by another card), and the base class's cache limit deletes the least
 * recently used node databases, so a database another card has open ([IosOpenCardDatabases]) is hidden from this card's
 * listing and never deleted by it.
 */
class IosCardDatabaseManager(
    private val slot: Int,
    private val cardDir: Path,
    private val sharedDir: Path,
    datastore: DatabaseDataStore,
    dispatchers: CoroutineDispatchers,
) : DatabaseManager(datastore, dispatchers) {

    init {
        if (cardDir != sharedDir) moveNodeDatabasesToShared()
    }

    private fun dirFor(dbName: String): Path = if (dbName == DatabaseConstants.DEFAULT_DB_NAME) cardDir else sharedDir

    override fun databaseFileFor(dbName: String): Path = databaseFileIn(dirFor(dbName), dbName)

    override fun buildDatabase(dbName: String): MeshtasticDatabase =
        getDatabaseBuilderIn(dirFor(dbName), dbName).build().also { IosOpenCardDatabases.opened(slot, dbName) }

    override suspend fun closeCachedDatabase(dbName: String) {
        super.closeCachedDatabase(dbName)
        IosOpenCardDatabases.closed(slot, dbName)
    }

    override fun applyPendingRestore(dbName: String) {
        applyStagedRestore(dbName, databaseFileIn(dirFor(dbName), dbName), getFileSystem())
    }

    override fun deleteDatabaseFiles(dbName: String) {
        if (IosOpenCardDatabases.isOpenElsewhere(slot, dbName)) {
            Logger.w { "Card $slot: not deleting a node database another card has open" }
            return
        }
        deleteDatabaseIn(dirFor(dbName), dbName)
    }

    override fun listExistingDbNames(): List<String> {
        val nodeDbs =
            dbNamesIn(sharedDir).filter {
                it != DatabaseConstants.DEFAULT_DB_NAME && !IosOpenCardDatabases.isOpenElsewhere(slot, it)
            }
        val ownDefault = dbNamesIn(cardDir).filter { it == DatabaseConstants.DEFAULT_DB_NAME }
        return (nodeDbs + ownDefault).distinct()
    }

    override fun hasDatabaseFor(address: String?): Boolean {
        if (address.isNullOrBlank() || address == "n") return false
        return getFileSystem().exists(databaseFileIn(sharedDir, buildDbName(address)))
    }

    private fun dbNamesIn(dir: Path): List<String> {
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

    /**
     * Node databases from before the shared folder sat in the card's own folder: moves each into [sharedDir] with its
     * sidecars, unless the node already has one there (card 1's copy wins; the card's stays where it was).
     */
    private fun moveNodeDatabasesToShared() {
        val fs = getFileSystem()
        dbNamesIn(cardDir)
            .filter { it != DatabaseConstants.DEFAULT_DB_NAME }
            .forEach { dbName ->
                runCatching {
                    if (fs.exists(databaseFileIn(sharedDir, dbName))) return@runCatching
                    fs.createDirectories(sharedDir)
                    for (suffix in listOf(".db", ".db-wal", ".db-shm", ".db-journal")) {
                        val from = cardDir.resolve("$dbName$suffix")
                        if (fs.exists(from)) fs.atomicMove(from, sharedDir.resolve("$dbName$suffix"))
                    }
                    Logger.i { "Card $slot: moved a node database to the shared folder" }
                }
                    .onFailure { Logger.w(it) { "Card $slot: could not move a node database to the shared folder" } }
            }
    }
}

/**
 * apk-plus137 multi-node cards on iOS: which node databases each card has open, so one card's cache cleanup never
 * deletes a database another card is using.
 */
object IosOpenCardDatabases {
    private val lock = SynchronizedObject()
    private val open = mutableMapOf<Int, MutableSet<String>>()

    fun opened(slot: Int, dbName: String) {
        synchronized(lock) { open.getOrPut(slot) { mutableSetOf() }.add(dbName) }
    }

    fun closed(slot: Int, dbName: String) {
        synchronized(lock) { open[slot]?.remove(dbName) }
    }

    /** Forgets card [slot]'s databases (it closed). */
    fun clear(slot: Int) {
        synchronized(lock) { open.remove(slot) }
    }

    fun isOpenElsewhere(slot: Int, dbName: String): Boolean =
        synchronized(lock) { open.any { (other, names) -> other != slot && dbName in names } }
}
