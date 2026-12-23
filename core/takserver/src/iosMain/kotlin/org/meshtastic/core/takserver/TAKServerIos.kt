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
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.meshtastic.core.di.CoroutineDispatchers
import org.meshtastic.core.repository.TakCertificateStore
import org.meshtastic.core.takserver.IosCrypto.consumeBytes
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFRelease
import platform.Network.nw_connection_set_queue
import platform.Network.nw_connection_set_state_changed_handler
import platform.Network.nw_connection_start
import platform.Network.nw_connection_state_cancelled
import platform.Network.nw_connection_state_failed
import platform.Network.nw_connection_state_ready
import platform.Network.nw_connection_t
import platform.Network.nw_endpoint_create_host
import platform.Network.nw_listener_cancel
import platform.Network.nw_listener_create
import platform.Network.nw_listener_set_new_connection_handler
import platform.Network.nw_listener_set_queue
import platform.Network.nw_listener_set_state_changed_handler
import platform.Network.nw_listener_start
import platform.Network.nw_listener_state_failed
import platform.Network.nw_listener_state_ready
import platform.Network.nw_listener_t
import platform.Network.nw_parameters_create_secure_tcp
import platform.Network.nw_parameters_set_local_endpoint
import platform.Network.nw_parameters_set_reuse_local_address
import platform.Network.nw_tls_copy_sec_protocol_options
import platform.Security.SecCertificateCopyData
import platform.Security.SecTrustCopyCertificateChain
import platform.Security.sec_identity_create
import platform.Security.sec_protocol_options_set_local_identity
import platform.Security.sec_protocol_options_set_min_tls_protocol_version
import platform.Security.sec_protocol_options_set_peer_authentication_required
import platform.Security.sec_protocol_options_set_verify_block
import platform.Security.sec_trust_copy_ref
import platform.Security.sec_trust_t
import platform.Security.tls_protocol_version_TLSv12
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_time
import kotlin.random.Random

/** Upper bound on the TLS handshake, as on Android: a silent local client must not hold a connection open. */
private const val TLS_HANDSHAKE_TIMEOUT_MS = 10_000L
private const val LISTENER_START_TIMEOUT_MS = 5_000L
private const val NANOS_PER_MILLI = 1_000_000L
private const val LOOPBACK_IP = "127.0.0.1"

/**
 * The local TAK server on iOS, the twin of the Android TAKServerJvm on Network.framework:
 * - listens on `127.0.0.1:8089` only, so nothing off the phone can reach it;
 * - TLS 1.2+ with this install's server identity from [TakCertificateManagerIos];
 * - mutual TLS: the client must present the one client certificate this install issued (exported in the data package
 *   for iTAK); anything else fails the handshake and counts in [rejectedConnectionCount].
 *
 * iOS keeps the listener only while the app runs; in the background it stops with the app, as any iOS socket does.
 */
@OptIn(ExperimentalForeignApi::class)
internal class TAKServerIos(
    private val dispatchers: CoroutineDispatchers,
    private val certificateManager: TakCertificateManagerIos,
    private val port: Int = DEFAULT_TAK_PORT,
) : TAKServer {
    private val queue = dispatch_queue_create("org.meshtastic.tak.server", null)
    private val lock = SynchronizedObject()
    private val restartMutex = Mutex()
    private var listener: nw_listener_t? = null
    private var serverScope: CoroutineScope? = null
    private val connections = mutableMapOf<String, TAKClientConnectionIos>()

    private val _connectionCount = MutableStateFlow(0)
    override val connectionCount: StateFlow<Int> = _connectionCount.asStateFlow()

    private val _rejectedConnectionCount = MutableStateFlow(0)
    override val rejectedConnectionCount: StateFlow<Int> = _rejectedConnectionCount.asStateFlow()

    override var onMessage: ((CoTMessage, TAKClientInfo?) -> Unit)? = null
    override var onClientConnected: (() -> Unit)? = null

    override suspend fun start(scope: CoroutineScope): Result<Unit> {
        if (listener != null) {
            Logger.w { "TAK Server already running on port $port" }
            return Result.success(Unit)
        }
        return try {
            // Three RSA-2048 keys on first start take a moment; keep them off Main.
            val loaded = withContext(dispatchers.io) { certificateManager.getOrCreate() }
            serverScope = scope
            val ready = CompletableDeferred<Boolean>()
            val newListener = createListener(loaded, ready)
            listener = newListener
            nw_listener_start(newListener)
            val started = withTimeoutOrNull(LISTENER_START_TIMEOUT_MS) { ready.await() } == true
            check(started) { "the listener on $LOOPBACK_IP:$port did not start" }
            _rejectedConnectionCount.value = 0
            Logger.i { "TAK Server listening on $LOOPBACK_IP:$port (TLS, mTLS enforced)" }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(e) { "Failed to start TAK Server on $LOOPBACK_IP:$port" }
            listener?.let { nw_listener_cancel(it) }
            listener = null
            Result.failure(e)
        }
    }

    private fun createListener(
        loaded: TakCertificateManagerIos.Loaded,
        ready: CompletableDeferred<Boolean>,
    ): nw_listener_t {
        val identity = sec_identity_create(loaded.server.identity)
        val parameters =
            nw_parameters_create_secure_tcp(
                { tlsOptions ->
                    val security = nw_tls_copy_sec_protocol_options(tlsOptions)
                    sec_protocol_options_set_local_identity(security, identity)
                    sec_protocol_options_set_min_tls_protocol_version(security, tls_protocol_version_TLSv12)
                    sec_protocol_options_set_peer_authentication_required(security, true)
                    sec_protocol_options_set_verify_block(
                        security,
                        { _, trust, complete -> complete?.invoke(isIssuedClient(trust)) },
                        queue,
                    )
                },
                // TCP as it comes (NW_PARAMETERS_DEFAULT_CONFIGURATION cannot be read from Kotlin).
                {},
            )
        nw_parameters_set_reuse_local_address(parameters, true)
        nw_parameters_set_local_endpoint(parameters, nw_endpoint_create_host(LOOPBACK_IP, port.toString()))
        val newListener = checkNotNull(nw_listener_create(parameters)) { "nw_listener_create failed" }
        nw_listener_set_queue(newListener, queue)
        nw_listener_set_state_changed_handler(newListener) { state, _ ->
            when (state) {
                nw_listener_state_ready -> ready.complete(true)

                nw_listener_state_failed -> {
                    Logger.w { "TAK listener failed" }
                    ready.complete(false)
                }

                else -> Unit
            }
        }
        nw_listener_set_new_connection_handler(newListener) { connection ->
            connection?.let(::handleConnection)
        }
        return newListener
    }

    /** The verify block: the peer's leaf must be the client certificate this install issued. */
    private fun isIssuedClient(trust: sec_trust_t?): Boolean {
        val trustRef = sec_trust_copy_ref(trust) ?: return false
        val chain = SecTrustCopyCertificateChain(trustRef)
        val leaf =
            chain
                ?.takeIf { CFArrayGetCount(it) > 0 }
                ?.let { array ->
                    SecCertificateCopyData(CFArrayGetValueAtIndex(array, 0)?.reinterpret()).consumeBytes()
                }
        chain?.let { CFRelease(it) }
        CFRelease(trustRef)
        val issued = certificateManager.isIssuedClient(leaf)
        if (!issued) Logger.w { "TAK server: client certificate is not the one issued by this install" }
        return issued
    }

    private fun handleConnection(connection: nw_connection_t) {
        val scope = serverScope ?: return
        val connectionId = Random.nextInt().toString(TAK_HEX_RADIX)
        val clientInfo = TAKClientInfo(id = connectionId, endpoint = LOOPBACK_IP)
        Logger.i { "TAK client connecting: id=$connectionId" }
        val client = TAKClientConnectionIos(connection, clientInfo, { handleEvent(connectionId, it) }, scope)
        var accepted = false
        nw_connection_set_queue(connection, queue)
        nw_connection_set_state_changed_handler(connection) { state, _ ->
            when (state) {
                nw_connection_state_ready -> {
                    accepted = true
                    synchronized(lock) {
                        connections[connectionId] = client
                        _connectionCount.value = connections.size
                    }
                    // An issued client getting in means the current package is in use.
                    _rejectedConnectionCount.value = 0
                    Logger.i { "TAK client accepted: id=$connectionId" }
                    client.start()
                }

                nw_connection_state_failed -> {
                    if (!accepted && listener != null) _rejectedConnectionCount.update { it + 1 }
                    client.emitDisconnected(TAKConnectionEvent.Disconnected)
                }

                nw_connection_state_cancelled -> client.emitDisconnected(TAKConnectionEvent.Disconnected)

                else -> Unit
            }
        }
        nw_connection_start(connection)
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, TLS_HANDSHAKE_TIMEOUT_MS * NANOS_PER_MILLI), queue) {
            if (!accepted) {
                Logger.w { "TAK client $connectionId did not finish the TLS handshake in time" }
                client.emitDisconnected(TAKConnectionEvent.Disconnected)
            }
        }
    }

    private fun handleEvent(connectionId: String, event: TAKConnectionEvent) {
        when (event) {
            is TAKConnectionEvent.Message -> onMessage?.invoke(event.cotMessage, event.clientInfo)

            is TAKConnectionEvent.Connected -> onClientConnected?.invoke()

            is TAKConnectionEvent.Disconnected,
            is TAKConnectionEvent.Error,
            -> {
                if (event is TAKConnectionEvent.Error) {
                    Logger.w(event.error) { "TAK client connection error: $connectionId" }
                }
                synchronized(lock) {
                    connections.remove(connectionId)
                    _connectionCount.value = connections.size
                }
            }

            is TAKConnectionEvent.ClientInfoUpdated -> Unit
        }
    }

    override val certificates: TakCertificateProvider =
        object : TakCertificateProvider {
            override suspend fun dataPackageCredentials(): TakDataPackageCredentials? = try {
                withContext(dispatchers.io) {
                    val material = certificateManager.getOrCreate().material
                    TakDataPackageCredentials(material.clientP12, material.truststoreP12, material.password)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "TAK: could not load certificates for the data package" }
                null
            }

            override suspend fun regenerate(): Result<Unit> = restartMutex.withLock {
                try {
                    withContext(dispatchers.io) { certificateManager.regenerate() }
                    // A running listener still holds the old identity: restart it on the same scope.
                    val scope = serverScope
                    if (listener != null && scope != null) {
                        stop()
                        start(scope).getOrThrow()
                    }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.e(e) { "TAK: certificate regeneration failed" }
                    Result.failure(e)
                }
            }
        }

    override fun stop() {
        val toClose =
            synchronized(lock) {
                connections.values.toList().also {
                    connections.clear()
                    _connectionCount.value = 0
                }
            }
        listener?.let { nw_listener_cancel(it) }
        listener = null
        toClose.forEach { it.close() }
        Logger.i { "TAK Server stopped" }
    }

    override suspend fun broadcast(cotMessage: CoTMessage) {
        val current = synchronized(lock) { connections.values.toList() }
        if (current.isEmpty()) {
            Logger.d { "broadcast ${cotMessage.type}: no TAK clients connected, dropping" }
            return
        }
        current.forEach { it.send(cotMessage) }
    }

    override suspend fun broadcastRawXml(xml: String) {
        synchronized(lock) { connections.values.toList() }.forEach { it.sendRawXml(xml) }
    }

    override suspend fun hasConnections(): Boolean = synchronized(lock) { connections.isNotEmpty() }
}

/** The iOS server: Network.framework TLS with this install's PKI, kept in [certificateStore]. */
actual fun createTAKServer(
    dispatchers: CoroutineDispatchers,
    certificateStore: TakCertificateStore,
    port: Int,
): TAKServer = TAKServerIos(
    dispatchers = dispatchers,
    certificateManager = TakCertificateManagerIos(certificateStore),
    port = port,
)
