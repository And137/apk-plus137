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
@file:Suppress("MagicNumber")

package org.meshtastic.ios.platform

import co.touchlab.kermit.Logger
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import org.meshtastic.core.repository.LockdownPassphraseStore
import org.meshtastic.core.repository.SecurityKeyBackupStore
import org.meshtastic.core.repository.StoredPassphrase
import org.meshtastic.core.repository.StoredSecurityKeys
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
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
import kotlin.io.encoding.Base64

/** Lockdown passphrases per device address, in the Keychain. */
class IosLockdownPassphraseStore : LockdownPassphraseStore {
    private val keychain = Keychain("org.meshtastic.ios.lockdown")

    override fun getPassphrase(deviceAddress: String): StoredPassphrase? =
        keychain.get(deviceAddress)?.let(::decodeFields)?.let { fields ->
            runCatching {
                StoredPassphrase(
                    passphrase = fields[0],
                    boots = fields[1].toInt(),
                    hours = fields[2].toInt(),
                    maxSessionSeconds = fields.getOrNull(3)?.toInt() ?: 0,
                )
            }
                .getOrNull()
        }

    override fun savePassphrase(
        deviceAddress: String,
        passphrase: String,
        boots: Int,
        hours: Int,
        maxSessionSeconds: Int,
    ) {
        keychain.set(
            deviceAddress,
            encodeFields(passphrase, boots.toString(), hours.toString(), maxSessionSeconds.toString()),
        )
    }

    override fun clearPassphrase(deviceAddress: String) {
        keychain.delete(deviceAddress)
    }
}

/**
 * Security key backups per node, in the Keychain. The Keychain cannot be listed cheaply by service, so an index item
 * keeps the node numbers that have a backup.
 */
class IosSecurityKeyBackupStore : SecurityKeyBackupStore {
    private val keychain = Keychain("org.meshtastic.ios.security-keys")

    override fun get(nodeNum: Int): StoredSecurityKeys? =
        keychain.get(nodeNum.toString())?.let(::decodeFields)?.let { fields ->
            runCatching {
                StoredSecurityKeys(
                    publicKeyBase64 = fields[0],
                    privateKeyBase64 = fields[1],
                    timestamp = fields[2].toLong(),
                    longName = fields.getOrNull(3)?.ifEmpty { null },
                )
            }
                .getOrNull()
        }

    override fun all(): Map<Int, StoredSecurityKeys> =
        index().mapNotNull { nodeNum -> get(nodeNum)?.let { nodeNum to it } }.toMap()

    override fun save(
        nodeNum: Int,
        publicKeyBase64: String,
        privateKeyBase64: String,
        timestamp: Long,
        longName: String?,
    ) {
        keychain.set(
            nodeNum.toString(),
            encodeFields(publicKeyBase64, privateKeyBase64, timestamp.toString(), longName.orEmpty()),
        )
        writeIndex(index() + nodeNum)
    }

    override fun delete(nodeNum: Int) {
        keychain.delete(nodeNum.toString())
        writeIndex(index() - nodeNum)
    }

    private fun index(): Set<Int> =
        keychain.get(INDEX_ACCOUNT)?.split(',')?.mapNotNull { it.toIntOrNull() }?.toSet().orEmpty()

    private fun writeIndex(nodes: Set<Int>) {
        if (nodes.isEmpty()) keychain.delete(INDEX_ACCOUNT) else keychain.set(INDEX_ACCOUNT, nodes.joinToString(","))
    }

    private companion object {
        const val INDEX_ACCOUNT = "index"
    }
}

// Each field is Base64-encoded so a passphrase or name may hold any character, including the separator.
private fun encodeFields(vararg fields: String): String =
    fields.joinToString(":") { Base64.encode(it.encodeToByteArray()) }

private fun decodeFields(value: String): List<String>? = runCatching {
    value.split(':').map { Base64.decode(it).decodeToString() }
}
    .getOrNull()

/**
 * Generic-password items under one service. Readable after the first unlock and never synced or migrated to another
 * device, since these secrets belong to radios paired with this phone.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class Keychain(private val service: String) {

    fun get(account: String): String? = memScoped {
        val query = query(account, kSecReturnData to kCFBooleanTrue, kSecMatchLimit to kSecMatchLimitOne)
        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, result.ptr)
        CFRelease(query)
        when (status) {
            errSecSuccess ->
                (CFBridgingRelease(result.value) as? NSData)?.let {
                    NSString.create(it, NSUTF8StringEncoding) as String?
                }

            errSecItemNotFound -> null

            else -> null.also { Logger.w { "Keychain read failed for $service: $status" } }
        }
    }

    fun set(account: String, value: String) {
        delete(account)
        val data = (value as NSString).dataUsingEncoding(NSUTF8StringEncoding) ?: return
        val dataRef = CFBridgingRetain(data)
        val query =
            query(
                account,
                kSecValueData to dataRef,
                kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            )
        val status = SecItemAdd(query, null)
        CFRelease(query)
        CFRelease(dataRef)
        if (status != errSecSuccess) Logger.w { "Keychain write failed for $service: $status" }
    }

    fun delete(account: String) {
        val query = query(account)
        SecItemDelete(query)
        CFRelease(query)
    }

    /** The base query for [account], plus [extra] entries. The caller releases the returned dictionary. */
    private fun query(account: String, vararg extra: Pair<CFStringRef?, CFTypeRef?>): CFMutableDictionaryRef? {
        val dictionary =
            CFDictionaryCreateMutable(
                null,
                0.convert(),
                kCFTypeDictionaryKeyCallBacks.ptr,
                kCFTypeDictionaryValueCallBacks.ptr,
            )
        val serviceRef = CFBridgingRetain(service as NSString)
        val accountRef = CFBridgingRetain(account as NSString)
        CFDictionarySetValue(dictionary, kSecClass, kSecClassGenericPassword)
        CFDictionarySetValue(dictionary, kSecAttrService, serviceRef)
        CFDictionarySetValue(dictionary, kSecAttrAccount, accountRef)
        extra.forEach { (key, value) -> CFDictionarySetValue(dictionary, key, value) }
        // The dictionary retained both strings.
        CFRelease(serviceRef)
        CFRelease(accountRef)
        return dictionary
    }
}
