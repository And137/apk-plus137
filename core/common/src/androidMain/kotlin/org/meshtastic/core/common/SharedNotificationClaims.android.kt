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
package org.meshtastic.core.common

import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

private const val CLAIMS_FILE = "shared_notification_claims.txt"
private const val CLAIM_TTL_MS = 15L * 60L * 1000L
private const val MAX_CLAIMS = 500

/**
 * Card processes share one small text file of recent claims (`key timestamp` per line) under an exclusive file lock, so
 * the check and the write are one step across processes. Old lines expire after [CLAIM_TTL_MS]; at most [MAX_CLAIMS]
 * stay. A single-card app never has a competitor and always wins; on any file error the card notifies as before.
 */
@Suppress("InjectDispatcher") // the shared lock is plain file I/O, called from a coroutine
actual suspend fun claimSharedNotification(key: String): Boolean {
    if (!ContextServices.isAppSet || key.isBlank()) return true
    return withContext(Dispatchers.IO) {
        try {
            val file = File(ContextServices.app.filesDir, CLAIMS_FILE)
            RandomAccessFile(file, "rw").use { raf ->
                raf.channel.lock().use { _ ->
                    val now = System.currentTimeMillis()
                    val bytes = ByteArray(raf.length().toInt())
                    raf.seek(0)
                    raf.readFully(bytes)
                    val live =
                        bytes
                            .decodeToString()
                            .lineSequence()
                            .mapNotNull { line ->
                                val parts = line.split(' ')
                                val time = parts.getOrNull(1)?.toLongOrNull()
                                if (parts.size == 2 && time != null && now - time < CLAIM_TTL_MS) {
                                    parts[0] to time
                                } else {
                                    null
                                }
                            }
                            .toList()
                    val claimedBefore = live.any { it.first == key }
                    val kept = (if (claimedBefore) live else live + (key to now)).takeLast(MAX_CLAIMS)
                    val text = kept.joinToString("\n") { "${it.first} ${it.second}" }.encodeToByteArray()
                    raf.setLength(0)
                    raf.seek(0)
                    raf.write(text)
                    !claimedBefore
                }
            }
        } catch (e: IOException) {
            Logger.w(e) { "Shared notification claim failed, notifying anyway" }
            true
        }
    }
}
