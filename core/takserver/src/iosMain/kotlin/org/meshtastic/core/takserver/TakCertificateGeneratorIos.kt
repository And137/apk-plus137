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

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.meshtastic.core.repository.TakCertificateMaterial
import platform.CoreFoundation.CFRelease
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * The iOS twin of the Android TakCertificateGenerator: a private CA, a server identity for `localhost` / `127.0.0.1`
 * and one client identity, packed as PKCS#12 under a random password. Same names, extensions, key sizes and container
 * encoding, built with [Der] and [Pkcs12Writer] since iOS has no certificate builder. The CA key is dropped after
 * issuing, as on Android.
 *
 * One difference: the server certificate is valid for [SERVER_VALIDITY_DAYS], because iOS (and so iTAK) refuses TLS
 * server certificates valid for longer; [TakCertificateManagerIos] issues a new set before it runs out.
 */
@OptIn(ExperimentalForeignApi::class)
@Suppress("MagicNumber")
internal object TakCertificateGeneratorIos {
    const val SERVER_VALIDITY_DAYS = 825L
    private const val SERVER_ALIAS = "meshtastic-tak-server"
    private const val CLIENT_ALIAS = "meshtastic-tak-client"
    private const val CA_ALIAS = "meshtastic-tak-ca"
    private const val LOOPBACK_HOST = "localhost"
    private val LOOPBACK_IP = byteArrayOf(127, 0, 0, 1)
    private const val SERIAL_BYTES = 16
    private const val INSTALL_ID_BYTES = 4
    private const val NOT_BEFORE_SKEW_DAYS = 1
    private const val PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"

    private const val OID_SHA256_RSA = "1.2.840.113549.1.1.11"
    private const val OID_RSA_ENCRYPTION = "1.2.840.113549.1.1.1"
    private const val OID_CN = "2.5.4.3"
    private const val OID_OU = "2.5.4.11"
    private const val OID_O = "2.5.4.10"
    private const val OID_SUBJECT_KEY_ID = "2.5.29.14"
    private const val OID_KEY_USAGE = "2.5.29.15"
    private const val OID_SUBJECT_ALT_NAME = "2.5.29.17"
    private const val OID_BASIC_CONSTRAINTS = "2.5.29.19"
    private const val OID_AUTHORITY_KEY_ID = "2.5.29.35"
    private const val OID_EXT_KEY_USAGE = "2.5.29.37"
    private const val OID_SERVER_AUTH = "1.3.6.1.5.5.7.3.1"
    private const val OID_CLIENT_AUTH = "1.3.6.1.5.5.7.3.2"

    @Suppress("LongMethod")
    fun generate(): TakCertificateMaterial {
        val random = IosCrypto.randomBytes(INSTALL_ID_BYTES + TAK_CERT_PASSWORD_LENGTH)
        val installId = random.copyOf(INSTALL_ID_BYTES).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        val password =
            random
                .copyOfRange(INSTALL_ID_BYTES, random.size)
                .map { PASSWORD_ALPHABET[(it.toInt() and 0xFF) % PASSWORD_ALPHABET.length] }
                .joinToString("")

        val caKeys = IosCrypto.generateRsa(TAK_CERT_KEY_BITS)
        val serverKeys = IosCrypto.generateRsa(TAK_CERT_KEY_BITS)
        val clientKeys = IosCrypto.generateRsa(TAK_CERT_KEY_BITS)
        try {
            val caName = name("Meshtastic TAK CA $installId", null)
            val caKeyId = IosCrypto.sha1(caKeys.publicPkcs1)
            val now = Clock.System.now()
            val caCert =
                certificate(caName, caName, caKeys, caKeys, now, TAK_CERT_VALIDITY_DAYS) {
                    listOf(
                        extension(OID_BASIC_CONSTRAINTS, true, Der.sequence(Der.boolean(true), Der.integer(0))),
                        // keyCertSign | cRLSign
                        extension(OID_KEY_USAGE, true, Der.bitString(byteArrayOf(0x06), unusedBits = 1)),
                    )
                }
            val serverCert =
                certificate(caName, name(LOOPBACK_HOST, "TAK Server"), serverKeys, caKeys, now, SERVER_VALIDITY_DAYS) {
                    listOf(
                        extension(OID_BASIC_CONSTRAINTS, true, Der.sequence()),
                        // digitalSignature | keyEncipherment
                        extension(OID_KEY_USAGE, true, Der.bitString(byteArrayOf(0xA0.toByte()), unusedBits = 5)),
                        extension(OID_EXT_KEY_USAGE, false, Der.sequence(Der.oid(OID_SERVER_AUTH))),
                        extension(
                            OID_SUBJECT_ALT_NAME,
                            false,
                            Der.sequence(
                                Der.implicitPrimitive(2, LOOPBACK_HOST.encodeToByteArray()),
                                Der.implicitPrimitive(7, LOOPBACK_IP),
                            ),
                        ),
                        authorityKeyId(caKeyId),
                    )
                }
            val clientCert =
                certificate(
                    caName,
                    name("Meshtastic TAK Client $installId", "TAK Client"),
                    clientKeys,
                    caKeys,
                    now,
                    TAK_CERT_VALIDITY_DAYS,
                ) {
                    listOf(
                        extension(OID_BASIC_CONSTRAINTS, true, Der.sequence()),
                        // digitalSignature
                        extension(OID_KEY_USAGE, true, Der.bitString(byteArrayOf(0x80.toByte()), unusedBits = 7)),
                        extension(OID_EXT_KEY_USAGE, false, Der.sequence(Der.oid(OID_CLIENT_AUTH))),
                        authorityKeyId(caKeyId),
                    )
                }
            return TakCertificateMaterial(
                serverP12 =
                Pkcs12Writer.keyStore(SERVER_ALIAS, serverKeys.privatePkcs1, listOf(serverCert, caCert), password),
                clientP12 =
                Pkcs12Writer.keyStore(CLIENT_ALIAS, clientKeys.privatePkcs1, listOf(clientCert, caCert), password),
                truststoreP12 = Pkcs12Writer.trustStore(CA_ALIAS, caCert, password),
                password = password,
            )
        } finally {
            CFRelease(caKeys.privateKey)
            CFRelease(serverKeys.privateKey)
            CFRelease(clientKeys.privateKey)
        }
    }

    /** "CN=…[, OU=…], O=Meshtastic", in that order, as the Android X500Name strings. */
    private fun name(commonName: String, unit: String?): ByteArray {
        fun rdn(oid: String, value: String) = Der.set(Der.sequence(Der.oid(oid), Der.utf8String(value)))
        return Der.sequenceOf(
            listOfNotNull(rdn(OID_CN, commonName), unit?.let { rdn(OID_OU, it) }, rdn(OID_O, "Meshtastic")),
        )
    }

    private fun extension(oid: String, critical: Boolean, value: ByteArray): ByteArray =
        Der.sequenceOf(listOfNotNull(Der.oid(oid), if (critical) Der.boolean(true) else null, Der.octetString(value)))

    private fun authorityKeyId(caKeyId: ByteArray): ByteArray =
        extension(OID_AUTHORITY_KEY_ID, false, Der.sequence(Der.implicitPrimitive(0, caKeyId)))

    @Suppress("LongParameterList")
    private fun certificate(
        issuer: ByteArray,
        subject: ByteArray,
        subjectKeys: IosCrypto.RsaKeyPair,
        issuerKeys: IosCrypto.RsaKeyPair,
        now: Instant,
        validityDays: Long,
        extensions: () -> List<ByteArray>,
    ): ByteArray {
        val signatureAlgorithm = Der.sequence(Der.oid(OID_SHA256_RSA), Der.nullValue())
        // A positive serial: the top bit cleared, the lowest set (as BigInteger(bits).setBit(0) on Android).
        val serial = IosCrypto.randomBytes(SERIAL_BYTES)
        serial[0] = (serial[0].toInt() and 0x7F).toByte()
        serial[serial.lastIndex] = (serial[serial.lastIndex].toInt() or 1).toByte()
        val publicKeyInfo =
            Der.sequence(
                Der.sequence(Der.oid(OID_RSA_ENCRYPTION), Der.nullValue()),
                Der.bitString(subjectKeys.publicPkcs1),
            )
        val allExtensions =
            listOf(extension(OID_SUBJECT_KEY_ID, false, Der.octetString(IosCrypto.sha1(subjectKeys.publicPkcs1)))) +
                extensions()
        val tbs =
            Der.sequence(
                Der.explicit(0, Der.integer(2)),
                Der.positiveInteger(serial),
                signatureAlgorithm,
                issuer,
                Der.sequence(time(now - NOT_BEFORE_SKEW_DAYS.days), time(now + validityDays.days)),
                subject,
                publicKeyInfo,
                Der.explicit(3, Der.sequenceOf(allExtensions)),
            )
        val signature = IosCrypto.signSha256Rsa(issuerKeys.privateKey, tbs)
        return Der.sequence(tbs, signatureAlgorithm, Der.bitString(signature))
    }

    /** UTCTime up to 2049, GeneralizedTime after, as RFC 5280 asks. */
    private fun time(instant: Instant): ByteArray {
        val t = instant.toLocalDateTime(TimeZone.UTC)
        fun two(n: Int) = n.toString().padStart(2, '0')
        val rest = "${two(t.month.ordinal + 1)}${two(t.day)}${two(t.hour)}${two(t.minute)}${two(t.second)}Z"
        return if (t.year < 2050) {
            Der.utcTime(two(t.year % 100) + rest)
        } else {
            Der.generalizedTime(t.year.toString() + rest)
        }
    }

    /** When [certificate] (DER) stops being valid, read back from its validity field. */
    fun notAfter(certificate: ByteArray): Instant? = runCatching {
        val tbs = DerReader(DerReader(certificate).next().content).next().content
        val reader = DerReader(tbs)
        // serial, signature, issuer, validity, … after the optional [0] version.
        val fields = buildList { while (reader.hasNext()) add(reader.next()) }.filter { it.tag != 0xA0 }
        val validity = DerReader(fields[3].content)
        validity.next()
        val notAfter = validity.next()
        val text = notAfter.content.decodeToString()
        val full = if (notAfter.tag == 0x17) "20$text" else text
        Instant.parse(
            "${full.substring(0, 4)}-${full.substring(4, 6)}-${full.substring(6, 8)}T" +
                "${full.substring(8, 10)}:${full.substring(10, 12)}:${full.substring(12, 14)}Z",
        )
    }
        .getOrNull()
}
