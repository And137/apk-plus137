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

package org.meshtastic.ios.platform

import co.touchlab.kermit.Logger
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import org.meshtastic.core.network.repository.DiscoveredService
import org.meshtastic.core.network.repository.NetworkConstants
import org.meshtastic.core.network.repository.ServiceDiscovery
import platform.Foundation.NSData
import platform.Foundation.NSNetService
import platform.Foundation.NSNetServiceBrowser
import platform.Foundation.NSNetServiceBrowserDelegateProtocol
import platform.Foundation.NSNetServiceDelegateProtocol
import platform.darwin.NSObject
import platform.posix.AF_INET
import platform.posix.AF_INET6

/**
 * Bonjour discovery of `_meshtastic._tcp` nodes, the iOS counterpart of the desktop JmDNS discovery. The browser and
 * its services run on the main run loop. Info.plist declares the service type and the local-network purpose string,
 * which iOS requires before it shows the local-network prompt.
 */
class IosServiceDiscovery : ServiceDiscovery {

    override val resolvedServices: Flow<List<DiscoveredService>> = callbackFlow {
        trySend(emptyList()) // Downstream combine() must not wait for the first device.

        val resolved = mutableMapOf<String, DiscoveredService>()
        // NSNetService holds its delegate weakly and stops resolving once released, so both are kept here.
        val pending = mutableMapOf<String, NSNetService>()

        val serviceDelegate = ServiceResolveDelegate { service ->
            val discovered = service.toDiscoveredService()
            if (discovered != null) {
                resolved[service.name] = discovered
                trySend(resolved.values.toList())
            }
        }
        val browserDelegate =
            BrowserDelegate(
                onFound = { service ->
                    pending[service.name] = service
                    service.delegate = serviceDelegate
                    service.resolveWithTimeout(RESOLVE_TIMEOUT_SECONDS)
                },
                onRemoved = { service ->
                    pending.remove(service.name)?.stop()
                    if (resolved.remove(service.name) != null) trySend(resolved.values.toList())
                },
            )

        val browser = NSNetServiceBrowser()
        browser.delegate = browserDelegate
        browser.searchForServicesOfType("${NetworkConstants.SERVICE_TYPE}.", inDomain = "local.")

        awaitClose {
            browser.stop()
            pending.values.forEach { it.stop() }
            // Referenced here so the delegates live as long as the browser.
            Logger.d { "Bonjour browsing stopped (${browserDelegate.hashCode()}, ${serviceDelegate.hashCode()})" }
        }
    }
        .flowOn(Dispatchers.Main)

    private class BrowserDelegate(
        private val onFound: (NSNetService) -> Unit,
        private val onRemoved: (NSNetService) -> Unit,
    ) : NSObject(),
        NSNetServiceBrowserDelegateProtocol {

        @ObjCSignatureOverride
        override fun netServiceBrowser(
            browser: NSNetServiceBrowser,
            didFindService: NSNetService,
            moreComing: Boolean,
        ) {
            onFound(didFindService)
        }

        @ObjCSignatureOverride
        override fun netServiceBrowser(
            browser: NSNetServiceBrowser,
            didRemoveService: NSNetService,
            moreComing: Boolean,
        ) {
            onRemoved(didRemoveService)
        }

        override fun netServiceBrowser(browser: NSNetServiceBrowser, didNotSearch: Map<Any?, *>) {
            Logger.w { "Bonjour search failed: $didNotSearch" }
        }
    }

    private class ServiceResolveDelegate(private val onResolved: (NSNetService) -> Unit) :
        NSObject(),
        NSNetServiceDelegateProtocol {

        override fun netServiceDidResolveAddress(sender: NSNetService) {
            onResolved(sender)
        }

        override fun netService(sender: NSNetService, didNotResolve: Map<Any?, *>) {
            Logger.d { "Bonjour could not resolve ${sender.name}: $didNotResolve" }
        }
    }

    private companion object {
        const val RESOLVE_TIMEOUT_SECONDS = 10.0
    }
}

/** Prefers IPv4, as on desktop: the IPv6 candidates are usually link-local and need a scope id to be reachable. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun NSNetService.toDiscoveredService(): DiscoveredService? {
    val addresses = addresses.orEmpty().filterIsInstance<NSData>().mapNotNull { it.toIpAddress() }
    val host = addresses.firstOrNull { !it.contains(':') } ?: addresses.firstOrNull() ?: return null
    val txt =
        TXTRecordData()
            ?.let { NSNetService.dictionaryFromTXTRecordData(it) }
            .orEmpty()
            .mapNotNull { (key, value) ->
                (key as? String)?.let { k -> (value as? NSData)?.let { k to it.toByteArray() } }
            }
            .toMap()
    return DiscoveredService(name = name, hostAddress = host, port = port.toInt(), txt = txt)
}

/** Reads a `sockaddr_in` / `sockaddr_in6` blob: length, family, port, then the address bytes. */
@OptIn(ExperimentalForeignApi::class)
private fun NSData.toIpAddress(): String? {
    val bytes = toByteArray()
    if (bytes.size < SOCKADDR_FAMILY_OFFSET + 1) return null
    return when (bytes[SOCKADDR_FAMILY_OFFSET].toInt()) {
        AF_INET ->
            bytes
                .takeIf { it.size >= IPV4_OFFSET + IPV4_BYTES }
                ?.copyOfRange(IPV4_OFFSET, IPV4_OFFSET + IPV4_BYTES)
                ?.joinToString(".") { (it.toInt() and BYTE_MASK).toString() }

        AF_INET6 ->
            bytes
                .takeIf { it.size >= IPV6_OFFSET + IPV6_BYTES }
                ?.copyOfRange(IPV6_OFFSET, IPV6_OFFSET + IPV6_BYTES)
                ?.toList()
                ?.chunked(2) { pair ->
                    ((pair[0].toInt() and BYTE_MASK) shl 8 or (pair[1].toInt() and BYTE_MASK)).toString(16)
                }
                ?.joinToString(":")

        else -> null
    }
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

private const val SOCKADDR_FAMILY_OFFSET = 1
private const val IPV4_OFFSET = 4
private const val IPV4_BYTES = 4
private const val IPV6_OFFSET = 8
private const val IPV6_BYTES = 16
private const val BYTE_MASK = 0xFF
