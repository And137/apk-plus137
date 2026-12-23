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
package org.meshtastic.core.takserver

/**
 * Writes a flat zip (entries stored, not compressed) with each name at the root, as java.util.zip does on Android.
 * NSFileCoordinator's zip, used here before, put every file under a `tak_data_package/` folder, where ATAK and iTAK do
 * not look for `manifest.xml`. A data package is a few kilobytes, so storing costs nothing.
 */
@Suppress("MagicNumber")
internal actual object ZipArchiver {
    private const val LOCAL_HEADER = 0x04034b50
    private const val CENTRAL_HEADER = 0x02014b50
    private const val END_OF_CENTRAL = 0x06054b50
    private const val VERSION = 20

    /** Bit 11: names are UTF-8. */
    private const val FLAG_UTF8 = 0x0800

    /** 1980-01-01 00:00 in DOS date/time, the zip format's epoch; the package carries no meaningful dates. */
    private const val DOS_DATE = (0 shl 9) or (1 shl 5) or 1

    actual fun createZip(entries: Map<String, ByteArray>): ByteArray {
        val out = Writer()
        val central = Writer()
        for ((name, data) in entries) {
            val nameBytes = name.encodeToByteArray()
            val crc = crc32(data)
            val offset = out.size
            out.int(LOCAL_HEADER)
            out.short(VERSION)
            out.short(FLAG_UTF8)
            out.short(0) // stored
            out.short(0) // time
            out.short(DOS_DATE)
            out.int(crc)
            out.int(data.size)
            out.int(data.size)
            out.short(nameBytes.size)
            out.short(0)
            out.bytes(nameBytes)
            out.bytes(data)

            central.int(CENTRAL_HEADER)
            central.short(VERSION)
            central.short(VERSION)
            central.short(FLAG_UTF8)
            central.short(0)
            central.short(0)
            central.short(DOS_DATE)
            central.int(crc)
            central.int(data.size)
            central.int(data.size)
            central.short(nameBytes.size)
            central.short(0) // extra
            central.short(0) // comment
            central.short(0) // disk
            central.short(0) // internal attributes
            central.int(0) // external attributes
            central.int(offset)
            central.bytes(nameBytes)
        }
        val centralOffset = out.size
        val centralBytes = central.toByteArray()
        out.bytes(centralBytes)
        out.int(END_OF_CENTRAL)
        out.short(0)
        out.short(0)
        out.short(entries.size)
        out.short(entries.size)
        out.int(centralBytes.size)
        out.int(centralOffset)
        out.short(0)
        return out.toByteArray()
    }

    private val crcTable =
        IntArray(256) { n ->
            var c = n
            repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
            c
        }

    private fun crc32(data: ByteArray): Int {
        var crc = -1
        for (b in data) crc = crcTable[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        return crc.inv()
    }

    /** Little-endian byte sink. */
    private class Writer {
        private val parts = mutableListOf<ByteArray>()
        var size = 0
            private set

        fun bytes(value: ByteArray) {
            parts += value
            size += value.size
        }

        fun short(value: Int) = bytes(byteArrayOf(value.toByte(), (value shr 8).toByte()))

        fun int(value: Int) =
            bytes(byteArrayOf(value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte()))

        fun toByteArray(): ByteArray = Der.concat(parts)
    }
}
