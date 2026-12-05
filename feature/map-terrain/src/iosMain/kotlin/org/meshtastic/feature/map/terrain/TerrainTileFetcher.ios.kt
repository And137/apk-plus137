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
@file:Suppress("ReturnCount", "ThrowsCount")

package org.meshtastic.feature.map.terrain

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import okio.IOException
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import platform.zlib.MAX_WBITS
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

/**
 * Opens the remote PMTiles archive with HTTP range requests, as the JVM fetcher does. A 404 on the first read means the
 * host has no archive there, which is reported as null. Runs blocking, on the caller's IO dispatcher.
 */
actual fun openTerrainTileFetcher(pmtilesUrl: String): TerrainTileFetcher? {
    val channel = RangeHttpChannel(pmtilesUrl)
    val archive =
        try {
            PmtilesArchive(read = channel::read, decompress = ::decompressPmtiles)
        } catch (_: ArchiveNotFoundException) {
            return null
        }
    return object : TerrainTileFetcher {
        override val version: String?
            get() = channel.etag

        override fun fetchTile(zoom: Int, x: Int, y: Int): ByteArray? {
            val raw = archive.getTile(zoom, x, y) ?: return null
            return decompressPmtiles(raw, archive.tileCompression)
        }

        override fun close() = Unit
    }
}

private class ArchiveNotFoundException : IOException("No PMTiles archive at this URL")

/**
 * Range reads that accept only the bytes they asked for, with the JVM channel's checks: a 206 whose Content-Range
 * matches, an ETag that never changes, 404 as "no archive" and 416 as "the archive changed".
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class RangeHttpChannel(pmtilesUrl: String) {
    private val url = NSURL.URLWithString(pmtilesUrl) ?: throw IOException("Invalid archive URL: $pmtilesUrl")

    var etag: String? = null
        private set

    fun read(offset: Long, length: Long): ByteArray {
        val last = offset + length - 1
        val request = NSMutableURLRequest.requestWithURL(url)
        request.setValue("bytes=$offset-$last", forHTTPHeaderField = "Range")
        request.setTimeoutInterval(READ_TIMEOUT_SECONDS)

        var body: NSData? = null
        var response: NSHTTPURLResponse? = null
        var failure: String? = null
        val done = dispatch_semaphore_create(0)
        NSURLSession.sharedSession
            .dataTaskWithRequest(request) { data, urlResponse, error ->
                body = data
                response = urlResponse as? NSHTTPURLResponse
                failure = error?.localizedDescription
                dispatch_semaphore_signal(done)
            }
            .resume()
        val timeout = dispatch_time(DISPATCH_TIME_NOW, (READ_TIMEOUT_SECONDS * NANOS_PER_SECOND).toLong())
        if (dispatch_semaphore_wait(done, timeout) != 0L) throw IOException("Range request timed out")

        failure?.let { throw IOException(it) }
        val http = response ?: throw IOException("No HTTP response")
        when (http.statusCode.toInt()) {
            HTTP_PARTIAL -> Unit
            HTTP_NOT_FOUND -> throw ArchiveNotFoundException()
            HTTP_RANGE_NOT_SATISFIABLE -> throw ArchiveChangedException()
            else -> throw IOException("Expected 206 for a range request, got ${http.statusCode}")
        }
        if (!contentRangeMatches(http.valueForHTTPHeaderField("Content-Range"), offset, last)) {
            throw IOException("Content-Range does not match the requested bytes")
        }
        val received = http.valueForHTTPHeaderField("ETag")
        val expected = etag
        if (expected == null) {
            etag = received
        } else if (expected != received) {
            throw ArchiveChangedException()
        }
        return body?.toByteArray() ?: ByteArray(0)
    }

    private companion object {
        const val HTTP_PARTIAL = 206
        const val HTTP_NOT_FOUND = 404
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val READ_TIMEOUT_SECONDS = 30.0
        const val NANOS_PER_SECOND = 1_000_000_000.0
    }
}

private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+|\*)""")

/** Same rule as the JVM channel: exactly [first]..[last], or [first] to the end of a file that ends before [last]. */
private fun contentRangeMatches(header: String?, first: Long, last: Long): Boolean {
    val (start, end, total) = header?.trim()?.let(CONTENT_RANGE::matchEntire)?.destructured ?: return false
    val endByte = end.toLongOrNull()
    val totalBytes = total.toLongOrNull()
    return start.toLongOrNull() == first &&
        endByte != null &&
        (endByte == last || (totalBytes != null && endByte == totalBytes - 1 && endByte < last))
}

private fun decompressPmtiles(bytes: ByteArray, compression: Int): ByteArray = when (compression) {
    PmtilesArchive.COMPRESSION_GZIP -> gunzip(bytes, MAX_DECOMPRESSED_BYTES)

    // "Unknown" (0) is how some writers mark uncompressed data; anything else (brotli, zstd) has no decoder here.
    PmtilesArchive.COMPRESSION_NONE,
    0,
    -> bytes

    else -> throw IOException("Unsupported PMTiles compression $compression")
}

/** Inflates a gzip stream with the system zlib, refusing output past [limit] bytes. */
@OptIn(ExperimentalForeignApi::class)
private fun gunzip(input: ByteArray, limit: Int): ByteArray = memScoped {
    if (input.isEmpty()) return ByteArray(0)
    val stream = alloc<z_stream>()
    // 16 + MAX_WBITS selects gzip framing rather than raw zlib.
    val initResult =
        inflateInit2_(stream.ptr, GZIP_WINDOW_FLAG + MAX_WBITS, zlibVersion(), sizeOf<z_stream>().convert())
    if (initResult != Z_OK) throw IOException("zlib init failed: $initResult")
    val output = okio.Buffer()
    val chunk = ByteArray(INFLATE_CHUNK)
    try {
        input.usePinned { pinnedInput ->
            stream.next_in = pinnedInput.addressOf(0).reinterpret<UByteVar>()
            stream.avail_in = input.size.convert()
            while (true) {
                val status = chunk.usePinned { pinnedChunk ->
                    stream.next_out = pinnedChunk.addressOf(0).reinterpret<UByteVar>()
                    stream.avail_out = chunk.size.convert()
                    inflate(stream.ptr, Z_NO_FLUSH)
                }
                val produced = chunk.size - stream.avail_out.toInt()
                output.write(chunk, 0, produced)
                if (output.size > limit) throw IOException("Decompressed PMTiles data exceeds $limit bytes")
                when (status) {
                    Z_STREAM_END -> break
                    Z_OK -> Unit
                    Z_BUF_ERROR -> if (stream.avail_in.toInt() == 0) throw IOException("Truncated gzip data")
                    else -> throw IOException("zlib inflate failed: $status")
                }
            }
        }
    } finally {
        inflateEnd(stream.ptr)
    }
    output.readByteArray()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val result = ByteArray(size)
    if (size == 0) return result
    val source = bytes?.reinterpret<ByteVar>() ?: return result
    for (i in 0 until size) result[i] = source[i]
    return result
}

private const val GZIP_WINDOW_FLAG = 16
private const val INFLATE_CHUNK = 64 * 1024

/** A Terrarium tile decodes to at most 256×256×4 bytes and directories are far smaller; this is a generous cap. */
private const val MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024
