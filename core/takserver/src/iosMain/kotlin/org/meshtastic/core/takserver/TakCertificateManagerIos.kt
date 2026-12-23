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
@file:Suppress("TooGenericExceptionCaught")

package org.meshtastic.core.takserver

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.meshtastic.core.repository.TakCertificateMaterial
import org.meshtastic.core.repository.TakCertificateStore
import org.meshtastic.core.takserver.IosCrypto.bytes
import org.meshtastic.core.takserver.IosCrypto.toCFData
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFArrayRefVar
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Security.SecCertificateCopyData
import platform.Security.SecCertificateRefVar
import platform.Security.SecIdentityCopyCertificate
import platform.Security.SecIdentityRef
import platform.Security.SecPKCS12Import
import platform.Security.errSecSuccess
import platform.Security.kSecImportExportPassphrase
import platform.Security.kSecImportItemIdentity
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/** An identity read from one of our PKCS#12 containers: the SecIdentity for TLS and its leaf certificate (DER). */
@OptIn(ExperimentalForeignApi::class)
internal class TakIdentity private constructor(val identity: SecIdentityRef, val certificate: ByteArray) {
    companion object {
        /** Imports [p12] with SecPKCS12Import; null when it cannot be read. */
        fun import(p12: ByteArray, password: String): TakIdentity? = memScoped {
            val data = p12.toCFData()
            val passphrase = CFStringCreateWithCString(null, password, kCFStringEncodingUTF8)
            val options = IosCrypto.dictionary(kSecImportExportPassphrase to passphrase)
            val items = alloc<CFArrayRefVar>()
            val status = SecPKCS12Import(data, options, items.ptr)
            CFRelease(options)
            CFRelease(passphrase)
            CFRelease(data)
            val array = items.value
            try {
                if (status != errSecSuccess || array == null || CFArrayGetCount(array) < 1) {
                    Logger.w { "TAK: PKCS#12 import failed ($status)" }
                    return@memScoped null
                }
                val item: CFDictionaryRef = checkNotNull(CFArrayGetValueAtIndex(array, 0)).reinterpret()
                val identity: SecIdentityRef =
                    CFDictionaryGetValue(item, kSecImportItemIdentity)?.reinterpret() ?: return@memScoped null
                val certificate = alloc<SecCertificateRefVar>()
                if (SecIdentityCopyCertificate(identity, certificate.ptr) != errSecSuccess) return@memScoped null
                val leaf = checkNotNull(certificate.value)
                val der = checkNotNull(SecCertificateCopyData(leaf)).let { it.bytes().also { _ -> CFRelease(it) } }
                CFRelease(leaf)
                CFRetain(identity)
                TakIdentity(identity, der)
            } finally {
                array?.let { CFRelease(it) }
            }
        }
    }
}

/**
 * Owns the per-install TAK PKI on iOS, as TakCertificateManager does on Android: loads it from [store], issues and
 * saves a new set when there is none, it cannot be read, or the server certificate is about to expire, and pins the one
 * client certificate this install issued.
 */
internal class TakCertificateManagerIos(
    private val store: TakCertificateStore,
    private val generate: () -> TakCertificateMaterial = { TakCertificateGeneratorIos.generate() },
) {
    class Loaded(val material: TakCertificateMaterial, val server: TakIdentity, val clientCertificate: ByteArray)

    private val mutex = Mutex()

    @Volatile private var cached: Loaded? = null

    suspend fun getOrCreate(): Loaded {
        cached?.let {
            return it
        }
        return mutex.withLock {
            cached
                ?: run {
                    val stored =
                        try {
                            store.load()
                        } catch (e: Exception) {
                            Logger.w(e) { "TAK: could not read stored certificates, issuing a new set" }
                            null
                        }
                    val loaded = stored?.let { material ->
                        try {
                            load(material)
                        } catch (e: Exception) {
                            Logger.w(e) { "TAK: stored certificates are unusable, issuing a new set" }
                            null
                        }
                    }
                    (loaded ?: issue()).also { cached = it }
                }
        }
    }

    suspend fun regenerate(): Loaded = mutex.withLock { issue().also { cached = it } }

    /** Whether [peer] (DER) is exactly the client certificate this install issued. */
    fun isIssuedClient(peer: ByteArray?): Boolean {
        val expected = cached?.clientCertificate ?: return false
        return peer != null && expected.contentEquals(peer)
    }

    private fun issue(): Loaded {
        Logger.i { "TAK: generating per-install server, client and CA certificates" }
        val material = generate()
        val loaded = load(material)
        store.save(material)
        return loaded
    }

    private fun load(material: TakCertificateMaterial): Loaded {
        val server = checkNotNull(TakIdentity.import(material.serverP12, material.password)) { "server.p12 unreadable" }
        val client = checkNotNull(TakIdentity.import(material.clientP12, material.password)) { "client.p12 unreadable" }
        val notAfter = TakCertificateGeneratorIos.notAfter(server.certificate)
        check(notAfter != null && notAfter > Clock.System.now() + RENEW_BEFORE_DAYS.days) {
            "server certificate expires $notAfter"
        }
        return Loaded(material, server, client.certificate)
    }

    private companion object {
        /** A new set is issued this long before the server certificate runs out. */
        const val RENEW_BEFORE_DAYS = 30
    }
}
