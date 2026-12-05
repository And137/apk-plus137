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

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import co.touchlab.kermit.Logger
import org.meshtastic.core.common.ContextServices
import org.meshtastic.core.common.SlotContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * apk-plus137 multi-node cards: where a database lives, and which node databases each card process has open.
 *
 * A node's database (named after the node) lives in the app's usual databases folder for every card, so a node keeps
 * its messages and node list whichever card it is opened in. Only the "no device" database
 * ([DatabaseConstants.DEFAULT_DB_NAME]) stays in the card's own folder ([SlotContext.databaseFile]), so cards without a
 * device do not share one file. Card 1's paths are the ones it always had.
 *
 * Two cards never open one node (the Connections screen refuses a node held by another card), but each card's
 * DatabaseManager trims its cache by deleting the least recently used node databases it can list, and in the shared
 * folder it lists every card's. So each card records the databases it opens in [CARD_DATABASES_FILE] (`slot pid
 * dbName`, under a file lock the card processes share, as card_devices.txt does), and a database another running card
 * has opened is never deleted ([isOpenInAnotherCard]).
 */
internal object CardDatabases {
    private const val CARD_DATABASES_FILE = "card_databases.txt"

    private val app: Context
        get() = ContextServices.app

    /** The file of database [dbName] for this card. */
    fun fileFor(dbName: String): File = if (dbName == DatabaseConstants.DEFAULT_DB_NAME) {
        SlotContext.databaseFile(app, dbName)
    } else {
        moveCardNodeDatabasesOnce
        app.getDatabasePath(dbName)
    }

    /** The folder every card's node databases share. */
    fun sharedDir(): File = app.getDatabasePath(DatabaseConstants.DEFAULT_DB_NAME).parentFile!!

    /** Records that this card opened [dbName]. */
    fun opened(dbName: String) {
        if (dbName == DatabaseConstants.DEFAULT_DB_NAME) return
        val line = "${SlotContext.slot} ${Process.myPid()} $dbName"
        update { lines -> if (line in lines) lines else lines + line }
    }

    /** True when another running card has opened node database [dbName]. */
    fun isOpenInAnotherCard(dbName: String): Boolean {
        val running = runningCardPids()
        val lines = update { lines -> lines.filter { isLive(it, running) } } // also drops dead cards' lines
        return lines.any { line ->
            val parts = line.split(' ')
            parts.getOrNull(0)?.toIntOrNull() != SlotContext.slot && parts.getOrNull(2) == dbName
        }
    }

    private fun isLive(line: String, running: Map<Int, Int>): Boolean {
        val parts = line.split(' ')
        val slot = parts.getOrNull(0)?.toIntOrNull() ?: return false
        return running[slot] == parts.getOrNull(1)?.toIntOrNull()
    }

    /**
     * Node databases from before the shared folder sat in a card's own folder (card 2 or 3): moves each into
     * [sharedDir] with its sidecars, unless the node already has one there (card 1's copy wins; the card's stays). Once
     * per process, before the card opens a node database.
     */
    private val moveCardNodeDatabasesOnce: Unit by lazy {
        if (SlotContext.isMainSlot) return@lazy
        val cardDir = SlotContext.databaseFile(app, DatabaseConstants.DEFAULT_DB_NAME).parentFile ?: return@lazy
        val shared = sharedDir()
        cardDir
            .listFiles()
            .orEmpty()
            .map { it.name }
            .filter { DatabaseManager.isDatabaseFileName(it) && it != DatabaseConstants.DEFAULT_DB_NAME }
            .forEach { dbName ->
                if (File(shared, dbName).exists()) return@forEach
                shared.mkdirs()
                for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                    val from = File(cardDir, dbName + suffix)
                    if (from.exists() && !from.renameTo(File(shared, dbName + suffix))) {
                        Logger.w { "Card ${SlotContext.slot}: could not move a node database to the shared folder" }
                    }
                }
                Logger.i { "Card ${SlotContext.slot}: moved a node database to the shared folder" }
            }
    }

    /** Reads the lines, lets [transform] return the new ones and writes them back, all under the lock. */
    private fun update(transform: (List<String>) -> List<String>): List<String> = try {
        RandomAccessFile(File(app.filesDir, CARD_DATABASES_FILE), "rw").use { raf ->
            raf.channel.lock().use {
                val bytes = ByteArray(raf.length().toInt())
                raf.seek(0)
                raf.readFully(bytes)
                val lines = bytes.decodeToString().lines().filter { line -> line.isNotBlank() }
                val updated = transform(lines)
                if (updated != lines) {
                    raf.setLength(0)
                    raf.seek(0)
                    raf.write(updated.joinToString("\n").encodeToByteArray())
                }
                updated
            }
        }
    } catch (e: IOException) {
        Logger.w(e) { "Could not read or update the cards' open databases" }
        emptyList()
    }

    /** Pids of this app's running card processes, by card. */
    private fun runningCardPids(): Map<Int, Int> {
        val manager = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyMap()
        return manager.runningAppProcesses
            .orEmpty()
            .filter { it.processName == app.packageName || it.processName.startsWith(app.packageName + ":slot") }
            .associate { SlotContext.slotOfProcess(it.processName) to it.pid }
    }
}
