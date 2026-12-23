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
 * A minimal ASN.1 DER writer, enough for X.509 certificates and PKCS#12 containers. Each function returns one complete
 * TLV. iOS has no public API that builds either, so the TAK PKI is encoded by hand here (Android uses BouncyCastle).
 */
@Suppress("MagicNumber", "TooManyFunctions")
internal object Der {
    fun tlv(tag: Int, content: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + length(content.size) + content

    private fun length(size: Int): ByteArray = when {
        size < 0x80 -> byteArrayOf(size.toByte())
        size < 0x100 -> byteArrayOf(0x81.toByte(), size.toByte())
        size < 0x10000 -> byteArrayOf(0x82.toByte(), (size shr 8).toByte(), size.toByte())
        else -> byteArrayOf(0x83.toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte())
    }

    fun sequence(vararg items: ByteArray): ByteArray = tlv(0x30, concat(items.toList()))

    fun sequenceOf(items: List<ByteArray>): ByteArray = tlv(0x30, concat(items))

    /** A SET; DER orders its elements by their encodings. */
    fun set(vararg items: ByteArray): ByteArray = tlv(0x31, concat(items.sortedWith(::compareEncodings)))

    fun integer(value: Long): ByteArray {
        var bytes = ByteArray(8) { (value shr (56 - it * 8)).toByte() }
        while (bytes.size > 1 && bytes[0] == 0.toByte() && bytes[1] >= 0) bytes = bytes.copyOfRange(1, bytes.size)
        return tlv(0x02, bytes)
    }

    /** A non-negative INTEGER from big-endian magnitude bytes. */
    fun positiveInteger(magnitude: ByteArray): ByteArray {
        var bytes = magnitude
        while (bytes.size > 1 && bytes[0] == 0.toByte() && bytes[1] >= 0) bytes = bytes.copyOfRange(1, bytes.size)
        if (bytes[0] < 0) bytes = byteArrayOf(0) + bytes
        return tlv(0x02, bytes)
    }

    fun boolean(value: Boolean): ByteArray = tlv(0x01, byteArrayOf(if (value) 0xFF.toByte() else 0))

    fun nullValue(): ByteArray = byteArrayOf(0x05, 0x00)

    fun octetString(content: ByteArray): ByteArray = tlv(0x04, content)

    fun bitString(content: ByteArray, unusedBits: Int = 0): ByteArray =
        tlv(0x03, byteArrayOf(unusedBits.toByte()) + content)

    fun utf8String(value: String): ByteArray = tlv(0x0C, value.encodeToByteArray())

    fun ia5String(value: String): ByteArray = tlv(0x16, value.encodeToByteArray())

    /** BMPString: UTF-16 big-endian, as PKCS#12 friendly names are written. */
    fun bmpString(value: String): ByteArray = tlv(0x1E, utf16be(value))

    fun utcTime(value: String): ByteArray = tlv(0x17, value.encodeToByteArray())

    fun generalizedTime(value: String): ByteArray = tlv(0x18, value.encodeToByteArray())

    /** Context-specific constructed [n] wrapping [content] (EXPLICIT tagging). */
    fun explicit(n: Int, content: ByteArray): ByteArray = tlv(0xA0 or n, content)

    /** Context-specific primitive [n] carrying [content] (IMPLICIT tagging of a primitive type). */
    fun implicitPrimitive(n: Int, content: ByteArray): ByteArray = tlv(0x80 or n, content)

    fun oid(dotted: String): ByteArray {
        val arcs = dotted.split('.').map { it.toLong() }
        val body = mutableListOf<Byte>()
        body += (arcs[0] * 40 + arcs[1]).toByte()
        for (arc in arcs.drop(2)) {
            val chunk = mutableListOf<Byte>()
            var rest = arc
            chunk += (rest and 0x7F).toByte()
            rest = rest shr 7
            while (rest > 0) {
                chunk += ((rest and 0x7F) or 0x80).toByte()
                rest = rest shr 7
            }
            body += chunk.reversed()
        }
        return tlv(0x06, body.toByteArray())
    }

    fun utf16be(value: String): ByteArray {
        val out = ByteArray(value.length * 2)
        value.forEachIndexed { i, c ->
            out[i * 2] = (c.code shr 8).toByte()
            out[i * 2 + 1] = c.code.toByte()
        }
        return out
    }

    fun concat(parts: List<ByteArray>): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var at = 0
        for (part in parts) {
            part.copyInto(out, at)
            at += part.size
        }
        return out
    }

    private fun compareEncodings(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val diff = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return a.size - b.size
    }
}

/** Reads the TLVs of one DER level; enough to find a certificate's validity again. */
@Suppress("MagicNumber")
internal class DerReader(private val data: ByteArray, private var at: Int = 0, private val end: Int = data.size) {
    class Element(val tag: Int, val content: ByteArray)

    fun hasNext(): Boolean = at < end

    fun next(): Element {
        val tag = data[at++].toInt() and 0xFF
        var length = data[at++].toInt() and 0xFF
        if (length and 0x80 != 0) {
            val count = length and 0x7F
            length = 0
            repeat(count) { length = (length shl 8) or (data[at++].toInt() and 0xFF) }
        }
        val content = data.copyOfRange(at, at + length)
        at += length
        return Element(tag, content)
    }
}
