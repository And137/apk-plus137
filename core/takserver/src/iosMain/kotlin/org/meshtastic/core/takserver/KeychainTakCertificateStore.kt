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

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import org.meshtastic.core.repository.TakCertificateMaterial
import org.meshtastic.core.repository.TakCertificateStore
import org.meshtastic.core.takserver.IosCrypto.bytes
import org.meshtastic.core.takserver.IosCrypto.toCFData
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * Keeps the TAK PKI in the iOS keychain, readable after the first unlock (so the server can start in the background)
 * and never synced or restored to another device: the exported data package belongs to this phone only.
 */
@OptIn(ExperimentalForeignApi::class)
class KeychainTakCertificateStore : TakCertificateStore {

    override fun load(): TakCertificateMaterial? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status =
            withQuery(kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne) {
                SecItemCopyMatching(it, result.ptr)
            }
        if (status == errSecItemNotFound) return@memScoped null
        check(status == errSecSuccess) { "keychain read failed ($status)" }
        val data: CFDataRef = checkNotNull(result.value).reinterpret()
        val bytes = data.bytes()
        CFRelease(data)
        decode(bytes)
    }

    override fun save(material: TakCertificateMaterial) {
        clear()
        val data = encode(material).toCFData()
        val status =
            withQuery(kSecValueData to data, kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly) {
                SecItemAdd(it, null)
            }
        CFRelease(data)
        check(status == errSecSuccess) { "keychain write failed ($status)" }
    }

    override fun clear() {
        val status = withQuery { SecItemDelete(it) }
        if (status != errSecSuccess && status != errSecItemNotFound) {
            Logger.w { "TAK: keychain delete failed ($status)" }
        }
    }

    /** Runs [block] with the item's query (class, service, account) plus [extra]. */
    private fun withQuery(
        vararg extra: Pair<platform.CoreFoundation.CFTypeRef?, platform.CoreFoundation.CFTypeRef?>,
        block: (platform.CoreFoundation.CFDictionaryRef) -> Int,
    ): Int {
        val service = CFStringCreateWithCString(null, SERVICE, kCFStringEncodingUTF8)
        val account = CFStringCreateWithCString(null, ACCOUNT, kCFStringEncodingUTF8)
        val query =
            IosCrypto.dictionary(
                kSecClass to kSecClassGenericPassword,
                kSecAttrService to service,
                kSecAttrAccount to account,
                *extra,
            )
        return try {
            block(query)
        } finally {
            CFRelease(query)
            CFRelease(service)
            CFRelease(account)
        }
    }

    private companion object {
        const val SERVICE = "org.meshtastic.tak"
        const val ACCOUNT = "server-pki"
        const val FORMAT_VERSION: Byte = 1
        const val LENGTH_BYTES = 4
        const val FIELD_COUNT = 4
        const val SERVER = 0
        const val CLIENT = 1
        const val TRUSTSTORE = 2
        const val PASSWORD = 3
        const val BYTE_MASK = 0xFF
        const val BITS_PER_BYTE = 8

        /** Version, then four length-prefixed fields: server, client, truststore, password. */
        fun encode(material: TakCertificateMaterial): ByteArray {
            val fields =
                listOf(
                    material.serverP12,
                    material.clientP12,
                    material.truststoreP12,
                    material.password.encodeToByteArray(),
                )
            return byteArrayOf(FORMAT_VERSION) + Der.concat(fields.flatMap { listOf(length(it.size), it) })
        }

        fun decode(bytes: ByteArray): TakCertificateMaterial? {
            if (bytes.isEmpty() || bytes[0] != FORMAT_VERSION) return null
            var at = 1
            val fields =
                List(FIELD_COUNT) {
                    var size = 0
                    repeat(LENGTH_BYTES) { size = (size shl BITS_PER_BYTE) or (bytes[at++].toInt() and BYTE_MASK) }
                    bytes.copyOfRange(at, at + size).also { at += size }
                }
            return TakCertificateMaterial(
                serverP12 = fields[SERVER],
                clientP12 = fields[CLIENT],
                truststoreP12 = fields[TRUSTSTORE],
                password = fields[PASSWORD].decodeToString(),
            )
        }

        fun length(size: Int) =
            ByteArray(LENGTH_BYTES) { (size shr (BITS_PER_BYTE * (LENGTH_BYTES - 1 - it))).toByte() }
    }
}
