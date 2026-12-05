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
@file:Suppress("MagicNumber", "ReturnCount")

package org.meshtastic.feature.map.terrain

import okio.IOException

/**
 * A read-only PMTiles v3 archive (https://github.com/protomaps/PMTiles/blob/main/spec/v3/spec.md), the iOS stand-in for
 * the `ch.poole.geo.pmtiles` reader the JVM and Android builds use. [read] fetches `length` bytes at `offset`, and may
 * return fewer at the end of the archive. [decompress] inflates a buffer in the archive's own compression.
 */
internal class PmtilesArchive(
    private val read: (offset: Long, length: Long) -> ByteArray,
    private val decompress: (bytes: ByteArray, compression: Int) -> ByteArray,
) {
    private val header: Header
    private val rootDirectory: List<Entry>

    // Leaf directories are shared by many neighbouring tiles, so a region download reuses each one many times.
    private val leafCache = LinkedHashMap<Long, List<Entry>>()

    /** The compression of the tile payloads themselves, one of the COMPRESSION_* constants. */
    val tileCompression: Int
        get() = header.tileCompression

    init {
        // The spec keeps the header and root directory within the first 16 KiB, so one request covers both.
        val start = read(0, INITIAL_FETCH_BYTES)
        header = Header.parse(start)
        val rootEnd = header.rootDirectoryOffset + header.rootDirectoryLength
        val rootBytes =
            if (rootEnd <= start.size) {
                start.copyOfRange(header.rootDirectoryOffset.toInt(), rootEnd.toInt())
            } else {
                read(header.rootDirectoryOffset, header.rootDirectoryLength)
            }
        rootDirectory = parseDirectory(decompress(rootBytes, header.internalCompression))
    }

    /** The raw (possibly compressed) tile at [zoom]/[x]/[y], or null when the archive has none there. */
    fun getTile(zoom: Int, x: Int, y: Int): ByteArray? {
        if (zoom < header.minZoom || zoom > header.maxZoom) return null
        val tileId = zxyToTileId(zoom, x, y)
        var directory = rootDirectory
        repeat(MAX_DIRECTORY_DEPTH) {
            val entry = findTile(directory, tileId) ?: return null
            if (entry.runLength > 0) return read(header.tileDataOffset + entry.offset, entry.length.toLong())
            directory = leafDirectory(header.leafDirectoryOffset + entry.offset, entry.length.toLong())
        }
        return null
    }

    private fun leafDirectory(offset: Long, length: Long): List<Entry> {
        leafCache[offset]?.let {
            return it
        }
        val directory = parseDirectory(decompress(read(offset, length), header.internalCompression))
        if (leafCache.size >= LEAF_CACHE_SIZE) leafCache.remove(leafCache.keys.first())
        leafCache[offset] = directory
        return directory
    }

    internal class Entry(val tileId: Long, val offset: Long, val length: Int, val runLength: Int)

    private class Header(
        val rootDirectoryOffset: Long,
        val rootDirectoryLength: Long,
        val leafDirectoryOffset: Long,
        val tileDataOffset: Long,
        val internalCompression: Int,
        val tileCompression: Int,
        val minZoom: Int,
        val maxZoom: Int,
    ) {
        companion object {
            fun parse(bytes: ByteArray): Header {
                if (bytes.size < HEADER_BYTES || bytes.decodeToString(0, MAGIC.length) != MAGIC) {
                    throw IOException("Not a PMTiles archive")
                }
                if (bytes[VERSION_OFFSET].toInt() != SUPPORTED_VERSION) {
                    throw IOException("Unsupported PMTiles version ${bytes[VERSION_OFFSET]}")
                }
                return Header(
                    rootDirectoryOffset = bytes.uint64(ROOT_OFFSET),
                    rootDirectoryLength = bytes.uint64(ROOT_OFFSET + LONG_BYTES),
                    leafDirectoryOffset = bytes.uint64(LEAF_OFFSET),
                    tileDataOffset = bytes.uint64(TILE_DATA_OFFSET),
                    internalCompression = bytes[INTERNAL_COMPRESSION_OFFSET].toInt() and BYTE_MASK,
                    tileCompression = bytes[TILE_COMPRESSION_OFFSET].toInt() and BYTE_MASK,
                    minZoom = bytes[MIN_ZOOM_OFFSET].toInt() and BYTE_MASK,
                    maxZoom = bytes[MAX_ZOOM_OFFSET].toInt() and BYTE_MASK,
                )
            }
        }
    }

    internal companion object {
        const val COMPRESSION_NONE = 1
        const val COMPRESSION_GZIP = 2

        private const val INITIAL_FETCH_BYTES = 16_384L
        private const val MAX_DIRECTORY_DEPTH = 4
        private const val LEAF_CACHE_SIZE = 64
        private const val MAGIC = "PMTiles"
        private const val SUPPORTED_VERSION = 3
        private const val HEADER_BYTES = 127
        private const val VERSION_OFFSET = 7
        private const val ROOT_OFFSET = 8
        private const val LEAF_OFFSET = 40
        private const val TILE_DATA_OFFSET = 56
        private const val INTERNAL_COMPRESSION_OFFSET = 97
        private const val TILE_COMPRESSION_OFFSET = 98
        private const val MIN_ZOOM_OFFSET = 100
        private const val MAX_ZOOM_OFFSET = 101
        private const val LONG_BYTES = 8
        private const val BYTE_MASK = 0xFF

        /** Tile id along the PMTiles Hilbert curve: all tiles of lower zooms first, then the Hilbert index. */
        fun zxyToTileId(zoom: Int, x: Int, y: Int): Long {
            var accumulated = 0L
            for (z in 0 until zoom) accumulated += 1L shl (2 * z)
            var tx = x.toLong()
            var ty = y.toLong()
            var distance = 0L
            var s = (1L shl zoom) / 2
            while (s > 0) {
                val rx = if (tx and s > 0) 1L else 0L
                val ry = if (ty and s > 0) 1L else 0L
                distance += s * s * ((3 * rx) xor ry)
                if (ry == 0L) {
                    if (rx == 1L) {
                        tx = s - 1 - tx
                        ty = s - 1 - ty
                    }
                    val swap = tx
                    tx = ty
                    ty = swap
                }
                s /= 2
            }
            return accumulated + distance
        }

        /** Varint columns: count, delta tile ids, run lengths, lengths, then offsets (0 means "follows the last"). */
        fun parseDirectory(bytes: ByteArray): List<Entry> {
            val reader = VarintReader(bytes)
            val count = reader.next().toInt()
            val tileIds = LongArray(count)
            var lastId = 0L
            for (i in 0 until count) {
                lastId += reader.next()
                tileIds[i] = lastId
            }
            val runLengths = IntArray(count) { reader.next().toInt() }
            val lengths = IntArray(count) { reader.next().toInt() }
            val offsets = LongArray(count)
            for (i in 0 until count) {
                val value = reader.next()
                offsets[i] = if (value == 0L && i > 0) offsets[i - 1] + lengths[i - 1] else value - 1
            }
            return List(count) { Entry(tileIds[it], offsets[it], lengths[it], runLengths[it]) }
        }

        /**
         * The entry holding [tileId]: an exact match, else the last entry before it when that entry is a leaf pointer
         * (run length 0) or a run that covers it.
         */
        fun findTile(entries: List<Entry>, tileId: Long): Entry? {
            var low = 0
            var high = entries.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val diff = tileId - entries[mid].tileId
                when {
                    diff > 0 -> low = mid + 1
                    diff < 0 -> high = mid - 1
                    else -> return entries[mid]
                }
            }
            if (high < 0) return null
            val candidate = entries[high]
            return candidate.takeIf { it.runLength == 0 || tileId - it.tileId < it.runLength }
        }

        private fun ByteArray.uint64(offset: Int): Long {
            var value = 0L
            for (i in LONG_BYTES - 1 downTo 0) value = (value shl 8) or (this[offset + i].toLong() and 0xFF)
            return value
        }
    }

    private class VarintReader(private val bytes: ByteArray) {
        private var position = 0

        fun next(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (position >= bytes.size) throw IOException("Truncated PMTiles directory")
                val byte = bytes[position++].toInt()
                result = result or ((byte and VARINT_PAYLOAD).toLong() shl shift)
                if (byte and VARINT_CONTINUE == 0) return result
                shift += VARINT_SHIFT
                if (shift >= Long.SIZE_BITS) throw IOException("Malformed varint in PMTiles directory")
            }
        }

        private companion object {
            const val VARINT_PAYLOAD = 0x7F
            const val VARINT_CONTINUE = 0x80
            const val VARINT_SHIFT = 7
        }
    }
}
