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
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreCrypto.CCCrypt
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CC_SHA1
import platform.CoreCrypto.CC_SHA1_DIGEST_LENGTH
import platform.CoreCrypto.kCCAlgorithm3DES
import platform.CoreCrypto.kCCBlockSize3DES
import platform.CoreCrypto.kCCEncrypt
import platform.CoreCrypto.kCCHmacAlgSHA1
import platform.CoreCrypto.kCCOptionPKCS7Padding
import platform.CoreCrypto.kCCSuccess
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFErrorRefVar
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecKeyCopyPublicKey
import platform.Security.SecKeyCreateRandomKey
import platform.Security.SecKeyCreateSignature
import platform.Security.SecKeyRef
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecAttrKeySizeInBits
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeRSA
import platform.Security.kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA256
import platform.Security.kSecRandomDefault

/** The primitives the TAK PKI needs, from Security and CommonCrypto. */
@OptIn(ExperimentalForeignApi::class)
internal object IosCrypto {
    fun randomBytes(count: Int): ByteArray {
        val out = ByteArray(count)
        out.usePinned {
            check(SecRandomCopyBytes(kSecRandomDefault, count.convert(), it.addressOf(0)) == errSecSuccess)
        }
        return out
    }

    fun sha1(data: ByteArray): ByteArray = memScoped {
        val digest = allocArray<UByteVar>(CC_SHA1_DIGEST_LENGTH)
        data.usePinned { CC_SHA1(if (data.isEmpty()) null else it.addressOf(0), data.size.convert(), digest) }
        digest.readBytes(CC_SHA1_DIGEST_LENGTH)
    }

    fun hmacSha1(key: ByteArray, data: ByteArray): ByteArray = memScoped {
        val mac = allocArray<UByteVar>(CC_SHA1_DIGEST_LENGTH)
        key.usePinned { k ->
            data.usePinned { d ->
                CCHmac(kCCHmacAlgSHA1, k.addressOf(0), key.size.convert(), d.addressOf(0), data.size.convert(), mac)
            }
        }
        mac.readBytes(CC_SHA1_DIGEST_LENGTH)
    }

    /** Triple DES in CBC mode with PKCS#7 padding. */
    fun tripleDesCbcEncrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray = memScoped {
        val out = ByteArray(data.size + kCCBlockSize3DES.toInt())
        val moved = alloc<ULongVar>()
        val status = key.usePinned { k ->
            iv.usePinned { v ->
                data.usePinned { d ->
                    out.usePinned { o ->
                        CCCrypt(
                            kCCEncrypt,
                            kCCAlgorithm3DES,
                            kCCOptionPKCS7Padding,
                            k.addressOf(0),
                            key.size.convert(),
                            v.addressOf(0),
                            d.addressOf(0),
                            data.size.convert(),
                            o.addressOf(0),
                            out.size.convert(),
                            moved.ptr,
                        )
                    }
                }
            }
        }
        check(status == kCCSuccess) { "3DES encryption failed ($status)" }
        out.copyOf(moved.value.toInt())
    }

    /** A new RSA key pair; the private key stays a SecKey for signing, both halves are also exported as PKCS#1. */
    class RsaKeyPair(val privateKey: SecKeyRef, val publicPkcs1: ByteArray, val privatePkcs1: ByteArray)

    fun generateRsa(bits: Int): RsaKeyPair = memScoped {
        val size = alloc<IntVar>().apply { value = bits }
        val sizeNumber = CFNumberCreate(null, kCFNumberIntType, size.ptr)
        val attributes = dictionary(kSecAttrKeyType to kSecAttrKeyTypeRSA, kSecAttrKeySizeInBits to sizeNumber)
        val error = alloc<CFErrorRefVar>()
        val key = SecKeyCreateRandomKey(attributes, error.ptr)
        CFRelease(attributes)
        CFRelease(sizeNumber)
        checkNotNull(key) { "RSA key generation failed" }
        val publicKey = checkNotNull(SecKeyCopyPublicKey(key)) { "RSA key has no public half" }
        val publicBytes = SecKeyCopyExternalRepresentation(publicKey, error.ptr).consumeBytes()
        CFRelease(publicKey)
        val privateBytes = SecKeyCopyExternalRepresentation(key, error.ptr).consumeBytes()
        RsaKeyPair(key, publicBytes, privateBytes)
    }

    /** RSASSA-PKCS1-v1_5 with SHA-256 over [data]. */
    fun signSha256Rsa(key: SecKeyRef, data: ByteArray): ByteArray = memScoped {
        val input = data.toCFData()
        val error = alloc<CFErrorRefVar>()
        val signature = SecKeyCreateSignature(key, kSecKeyAlgorithmRSASignatureMessagePKCS1v15SHA256, input, error.ptr)
        CFRelease(input)
        signature.consumeBytes()
    }

    fun dictionary(vararg pairs: Pair<CFTypeRef?, CFTypeRef?>): CFMutableDictionaryRef {
        val dictionary =
            checkNotNull(
                CFDictionaryCreateMutable(
                    null,
                    pairs.size.convert(),
                    kCFTypeDictionaryKeyCallBacks.ptr,
                    kCFTypeDictionaryValueCallBacks.ptr,
                ),
            )
        pairs.forEach { (key, value) -> CFDictionarySetValue(dictionary, key, value) }
        return dictionary
    }

    fun ByteArray.toCFData(): CFDataRef = usePinned {
        checkNotNull(CFDataCreate(null, if (isEmpty()) null else it.addressOf(0).reinterpret(), size.convert()))
    }

    fun CFDataRef.bytes(): ByteArray {
        val length = CFDataGetLength(this).toInt()
        return if (length == 0) ByteArray(0) else checkNotNull(CFDataGetBytePtr(this)).readBytes(length)
    }

    /** The bytes of a +1 CFData, which is released. */
    fun CFDataRef?.consumeBytes(): ByteArray {
        val data = checkNotNull(this) { "Security returned no data" }
        return data.bytes().also { CFRelease(data) }
    }
}
