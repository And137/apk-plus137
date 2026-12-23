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
 * Writes PKCS#12 containers (RFC 7292) the way the Android build does with BouncyCastle's `PKCS12-3DES-3DES`:
 * pbeWithSHAAnd3-KeyTripleDES-CBC for the key bag and the certificate bags, an HMAC-SHA1 MAC. That legacy encoding is
 * what old Android ATAK builds can read, and what iOS's SecPKCS12Import reads too.
 */
@Suppress("MagicNumber", "TooManyFunctions")
internal object Pkcs12Writer {
    private const val OID_DATA = "1.2.840.113549.1.7.1"
    private const val OID_ENCRYPTED_DATA = "1.2.840.113549.1.7.6"
    private const val OID_PBE_SHA1_3DES = "1.2.840.113549.1.12.1.3"
    private const val OID_SHROUDED_KEY_BAG = "1.2.840.113549.1.12.10.1.2"
    private const val OID_CERT_BAG = "1.2.840.113549.1.12.10.1.3"
    private const val OID_X509_CERTIFICATE = "1.2.840.113549.1.9.22.1"
    private const val OID_FRIENDLY_NAME = "1.2.840.113549.1.9.20"
    private const val OID_LOCAL_KEY_ID = "1.2.840.113549.1.9.21"
    private const val OID_SHA1 = "1.3.14.3.2.26"
    private const val OID_RSA_ENCRYPTION = "1.2.840.113549.1.1.1"

    /** The JDK marks a certificate-only entry as a trust anchor with this attribute (value: any extended key usage). */
    private const val OID_ORACLE_TRUSTED_KEY_USAGE = "2.16.840.1.113894.746875.1.1"
    private const val OID_ANY_EXTENDED_KEY_USAGE = "2.5.29.37.0"

    private const val ITERATIONS = 2048
    private const val SALT_BYTES = 20
    private const val KEY_ID = 1
    private const val IV_ID = 2
    private const val MAC_ID = 3
    private const val DES_KEY_BYTES = 24
    private const val DES_IV_BYTES = 8
    private const val SHA1_BYTES = 20
    private const val SHA1_BLOCK = 64

    /** A key entry: [privatePkcs1] (RSA) with its certificate [chain], leaf first. */
    fun keyStore(alias: String, privatePkcs1: ByteArray, chain: List<ByteArray>, password: String): ByteArray {
        val localKeyId = IosCrypto.sha1(chain.first())
        val keyAttributes = attributes(alias, localKeyId)
        val keyBag = shroudedKeyBag(privatePkcs1, password, keyAttributes)
        val certBags = chain.mapIndexed { index, cert -> certBag(cert, if (index == 0) keyAttributes else null) }
        return pfx(listOf(encryptedSafe(certBags, password), plainSafe(listOf(keyBag))), password)
    }

    /** A trust store: [certificate] as a trusted certificate entry, no key. */
    fun trustStore(alias: String, certificate: ByteArray, password: String): ByteArray {
        val trusted =
            Der.sequence(
                Der.oid(OID_ORACLE_TRUSTED_KEY_USAGE),
                Der.set(Der.oid(OID_ANY_EXTENDED_KEY_USAGE)),
            )
        val attributes = Der.set(friendlyName(alias), trusted)
        return pfx(listOf(encryptedSafe(listOf(certBag(certificate, attributes)), password)), password)
    }

    private fun pfx(safes: List<ByteArray>, password: String): ByteArray {
        val authenticatedSafe = Der.sequenceOf(safes)
        val salt = IosCrypto.randomBytes(SALT_BYTES)
        val macKey = kdf(password, salt, MAC_ID, SHA1_BYTES)
        val mac = IosCrypto.hmacSha1(macKey, authenticatedSafe)
        val macData =
            Der.sequence(
                Der.sequence(Der.sequence(Der.oid(OID_SHA1), Der.nullValue()), Der.octetString(mac)),
                Der.octetString(salt),
                Der.integer(ITERATIONS.toLong()),
            )
        return Der.sequence(Der.integer(3), dataContent(authenticatedSafe), macData)
    }

    private fun dataContent(content: ByteArray): ByteArray =
        Der.sequence(Der.oid(OID_DATA), Der.explicit(0, Der.octetString(content)))

    private fun plainSafe(bags: List<ByteArray>): ByteArray = dataContent(Der.sequenceOf(bags))

    private fun encryptedSafe(bags: List<ByteArray>, password: String): ByteArray {
        val (algorithm, encrypted) = encrypt(Der.sequenceOf(bags), password)
        val encryptedData =
            Der.sequence(
                Der.integer(0),
                Der.sequence(Der.oid(OID_DATA), algorithm, Der.implicitPrimitive(0, encrypted)),
            )
        return Der.sequence(Der.oid(OID_ENCRYPTED_DATA), Der.explicit(0, encryptedData))
    }

    private fun shroudedKeyBag(privatePkcs1: ByteArray, password: String, attributes: ByteArray): ByteArray {
        val privateKeyInfo =
            Der.sequence(
                Der.integer(0),
                Der.sequence(Der.oid(OID_RSA_ENCRYPTION), Der.nullValue()),
                Der.octetString(privatePkcs1),
            )
        val (algorithm, encrypted) = encrypt(privateKeyInfo, password)
        val encryptedPrivateKeyInfo = Der.sequence(algorithm, Der.octetString(encrypted))
        return Der.sequence(Der.oid(OID_SHROUDED_KEY_BAG), Der.explicit(0, encryptedPrivateKeyInfo), attributes)
    }

    private fun certBag(certificate: ByteArray, attributes: ByteArray?): ByteArray {
        val value = Der.sequence(Der.oid(OID_X509_CERTIFICATE), Der.explicit(0, Der.octetString(certificate)))
        val parts = listOfNotNull(Der.oid(OID_CERT_BAG), Der.explicit(0, value), attributes)
        return Der.sequenceOf(parts)
    }

    private fun attributes(alias: String, localKeyId: ByteArray): ByteArray =
        Der.set(friendlyName(alias), Der.sequence(Der.oid(OID_LOCAL_KEY_ID), Der.set(Der.octetString(localKeyId))))

    private fun friendlyName(alias: String): ByteArray =
        Der.sequence(Der.oid(OID_FRIENDLY_NAME), Der.set(Der.bmpString(alias)))

    /** pbeWithSHAAnd3-KeyTripleDES-CBC: the algorithm identifier and [data] encrypted under [password]. */
    private fun encrypt(data: ByteArray, password: String): Pair<ByteArray, ByteArray> {
        val salt = IosCrypto.randomBytes(SALT_BYTES)
        val key = kdf(password, salt, KEY_ID, DES_KEY_BYTES)
        val iv = kdf(password, salt, IV_ID, DES_IV_BYTES)
        val algorithm =
            Der.sequence(
                Der.oid(OID_PBE_SHA1_3DES),
                Der.sequence(Der.octetString(salt), Der.integer(ITERATIONS.toLong())),
            )
        return algorithm to IosCrypto.tripleDesCbcEncrypt(key, iv, data)
    }

    /** The PKCS#12 key derivation (RFC 7292 appendix B.2) with SHA-1. */
    internal fun kdf(password: String, salt: ByteArray, id: Int, length: Int): ByteArray {
        val v = SHA1_BLOCK
        // The password as a BMPString with a two-byte terminator.
        val passwordBytes = Der.utf16be(password) + byteArrayOf(0, 0)
        val diversifier = ByteArray(v) { id.toByte() }
        val i = repeatToBlocks(salt, v) + repeatToBlocks(passwordBytes, v)
        val out = ByteArray(length)
        var produced = 0
        while (produced < length) {
            var a = IosCrypto.sha1(diversifier + i)
            repeat(ITERATIONS - 1) { a = IosCrypto.sha1(a) }
            val take = minOf(a.size, length - produced)
            a.copyInto(out, produced, 0, take)
            produced += take
            if (produced >= length) break
            // I_j = (I_j + B + 1) mod 2^(8v) for every v-byte block of I, B being A repeated to v bytes.
            val b = ByteArray(v) { a[it % a.size] }
            for (block in 0 until i.size / v) {
                var carry = 1
                for (k in v - 1 downTo 0) {
                    val index = block * v + k
                    val sum = (i[index].toInt() and 0xFF) + (b[k].toInt() and 0xFF) + carry
                    i[index] = sum.toByte()
                    carry = sum shr 8
                }
            }
        }
        return out
    }

    private fun repeatToBlocks(data: ByteArray, v: Int): ByteArray {
        if (data.isEmpty()) return ByteArray(0)
        val size = v * ((data.size + v - 1) / v)
        return ByteArray(size) { data[it % data.size] }
    }
}
