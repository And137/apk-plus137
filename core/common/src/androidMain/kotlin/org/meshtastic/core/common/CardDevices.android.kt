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

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import co.touchlab.kermit.Logger
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

private const val CARD_DEVICES_FILE = "card_devices.txt"

/** One line per card: `slot pid address`, under an exclusive file lock shared by the card processes. */
actual fun publishCardDevice(address: String?) {
    if (!ContextServices.isAppSet) return
    val slot = SlotContext.slot
    val line = address?.takeIf { it.isNotBlank() && ' ' !in it }?.let { "$slot ${Process.myPid()} $it" }
    try {
        withCardDevicesFile { lines ->
            lines.filterNot { it.substringBefore(' ') == slot.toString() } + listOfNotNull(line)
        }
    } catch (e: IOException) {
        Logger.w(e) { "Could not publish this card's device" }
    }
}

actual fun cardHoldingDevice(address: String): Int? {
    if (!ContextServices.isAppSet || address.isBlank()) return null
    val lines =
        try {
            withCardDevicesFile { it }
        } catch (e: IOException) {
            Logger.w(e) { "Could not read the cards' devices" }
            emptyList()
        }
    val running = runningCardPids(ContextServices.app)
    return lines.firstNotNullOfOrNull { line ->
        val parts = line.split(' ')
        val slot = parts.getOrNull(0)?.toIntOrNull()
        val pid = parts.getOrNull(1)?.toIntOrNull()
        slot?.takeIf { it != SlotContext.slot && parts.getOrNull(2) == address && pid != null && running[it] == pid }
    }
}

/** Reads the lines, lets [update] return the new ones, writes them back, all under the lock; returns the new lines. */
private fun withCardDevicesFile(update: (List<String>) -> List<String>): List<String> =
    RandomAccessFile(File(ContextServices.app.filesDir, CARD_DEVICES_FILE), "rw").use { raf ->
        raf.channel.lock().use { _ ->
            val bytes = ByteArray(raf.length().toInt())
            raf.seek(0)
            raf.readFully(bytes)
            val lines = bytes.decodeToString().lines().filter { it.isNotBlank() }
            val updated = update(lines)
            if (updated != lines) {
                raf.setLength(0)
                raf.seek(0)
                raf.write(updated.joinToString("\n").encodeToByteArray())
            }
            updated
        }
    }

/** Pids of this app's running card processes, by card. */
private fun runningCardPids(context: Context): Map<Int, Int> {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return emptyMap()
    return manager.runningAppProcesses
        .orEmpty()
        .filter { it.processName == context.packageName || it.processName.startsWith(context.packageName + ":slot") }
        .associate { SlotContext.slotOfProcess(it.processName) to it.pid }
}
