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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/**
 * Runs on the iOS simulator only (iOS test tasks are off by default in this build). Checked by hand on 2026-12-23: the
 * containers also open in `openssl pkcs12` and the JDK keytool (PrivateKeyEntry / trustedCertEntry), the chains pass
 * `openssl verify -x509_strict`, and the server took an mTLS client from `openssl s_client`.
 */
class TakCertificateGeneratorIosTest {
    @Test
    fun generatedMaterialImportsWithSecPkcs12Import() {
        val material = TakCertificateGeneratorIos.generate()
        assertEquals(TAK_CERT_PASSWORD_LENGTH, material.password.length)
        val server = assertNotNull(TakIdentity.import(material.serverP12, material.password))
        assertNotNull(TakIdentity.import(material.clientP12, material.password))
        val notAfter = assertNotNull(TakCertificateGeneratorIos.notAfter(server.certificate))
        val expected = Clock.System.now() + TakCertificateGeneratorIos.SERVER_VALIDITY_DAYS.days
        assertTrue((notAfter - expected).absoluteValue < 1.days)
    }

    @Test
    fun wrongPasswordDoesNotImport() {
        // The MAC is keyed from the password through the PKCS#12 KDF, so a wrong one must fail the import.
        val material = TakCertificateGeneratorIos.generate()
        assertEquals(null, TakIdentity.import(material.clientP12, material.password + "x"))
    }
}
