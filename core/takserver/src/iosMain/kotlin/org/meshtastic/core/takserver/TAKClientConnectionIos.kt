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
import kotlinx.atomicfu.atomic
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.Network.nw_connection_cancel
import platform.Network.nw_connection_receive
import platform.Network.nw_connection_send
import platform.Network.nw_connection_t
import platform.Network.nw_content_context_create
import platform.darwin.dispatch_data_apply
import platform.darwin.dispatch_data_create
import platform.darwin.dispatch_data_t
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** Largest single read handed back by Network.framework. */
private const val RECEIVE_MAX_BYTES = 65_536u

/**
 * One connected TAK client (iTAK) over a Network.framework TLS connection: the iOS twin of the Android
 * TAKClientConnection, with the same protocol handshake (`t-x-takp-v` / `-q` / `-r`), `<event>` framing through
 * [CoTXmlFrameBuffer], pong to `t-x-c-t` pings and a keepalive every [TAK_KEEPALIVE_INTERVAL_MS].
 *
 * Network.framework queues sends in order on the connection, so no write lock is needed; the receive callbacks run on
 * the server's serial queue.
 */
@OptIn(ExperimentalForeignApi::class)
internal class TAKClientConnectionIos(
    private val connection: nw_connection_t,
    val clientInfo: TAKClientInfo,
    private val onEvent: (TAKConnectionEvent) -> Unit,
    scope: CoroutineScope,
) {
    private var currentClientInfo = clientInfo
    private val frameBuffer = CoTXmlFrameBuffer()
    private val connectionScope = CoroutineScope(SupervisorJob(scope.coroutineContext[Job]))
    private val disconnected = atomic(false)

    // Kotlin cannot read NW_CONNECTION_DEFAULT_MESSAGE_CONTEXT (the runtime throws converting it), so the stream's
    // writes go under a context of their own, which TCP treats the same way.
    private val sendContext = nw_content_context_create("tak")

    fun start() {
        onEvent(TAKConnectionEvent.Connected(currentClientInfo))
        sendControl("t-x-takp-v", "<TakControl><TakProtocolSupport version=\"0\"/></TakControl>")
        receive()
        connectionScope.launch {
            while (isActive && !disconnected.value) {
                delay(TAK_KEEPALIVE_INTERVAL_MS)
                sendEvent(uid = "takPong", type = "t-x-d-d")
            }
        }
    }

    private fun receive() {
        nw_connection_receive(connection, 1u, RECEIVE_MAX_BYTES) { content, _, isComplete, error ->
            val bytes = content?.toByteArray()
            if (bytes != null && bytes.isNotEmpty()) {
                frameBuffer.append(bytes).forEach(::handleMessage)
            }
            when {
                error != null -> {
                    if (!disconnected.value) Logger.w { "TAK client read error: ${currentClientInfo.id}" }
                    emitDisconnected(TAKConnectionEvent.Error(IllegalStateException("TAK connection error")))
                }

                isComplete -> emitDisconnected(TAKConnectionEvent.Disconnected)

                !disconnected.value -> receive()
            }
        }
    }

    private fun handleMessage(xmlString: String) {
        if (xmlString.contains("t-x-c-t") || xmlString.contains("uid=\"ping\"")) {
            sendEvent(uid = "takPong", type = "t-x-c-t-r")
            return
        }
        Logger.d { "RAW CoT IN (TCP ${currentClientInfo.id}): $xmlString" }
        CoTXmlParser(xmlString)
            .parse()
            .onSuccess { cotMessage ->
                if (cotMessage.type.startsWith("t-x-takp")) {
                    if (cotMessage.type == "t-x-takp-q") {
                        sendControl("t-x-takp-r", "<TakControl><TakResponse status=\"true\"/></TakControl>")
                    }
                    return@onSuccess
                }
                cotMessage.contact?.let { contact ->
                    val updated =
                        currentClientInfo.copy(
                            callsign = currentClientInfo.callsign ?: contact.callsign,
                            uid = currentClientInfo.uid ?: cotMessage.uid,
                        )
                    if (updated != currentClientInfo) {
                        currentClientInfo = updated
                        onEvent(TAKConnectionEvent.ClientInfoUpdated(updated))
                    }
                }
                onEvent(TAKConnectionEvent.Message(cotMessage, currentClientInfo))
            }
            .onFailure { e -> Logger.w(e) { "Failed to parse CoT XML from TAK client ${currentClientInfo.id}" } }
    }

    fun send(cotMessage: CoTMessage) {
        val xml = cotMessage.toXml()
        Logger.d { "RAW CoT OUT (TCP ${currentClientInfo.id}): $xml" }
        sendXml(xml)
    }

    fun sendRawXml(xml: String) {
        Logger.d { "RAW CoT OUT (TCP ${currentClientInfo.id}): [raw] $xml" }
        sendXml(xml)
    }

    private fun sendControl(type: String, detail: String) = sendEvent(
        uid = "Meshtastic-TAK-Server-${Random.nextInt().toString(TAK_HEX_RADIX)}",
        type = type,
        detail = detail,
    )

    private fun sendEvent(uid: String, type: String, detail: String = "") {
        val now = Clock.System.now()
        sendXml(eventXml(uid, type, now, now + TAK_KEEPALIVE_INTERVAL_MS.milliseconds, detail))
    }

    private fun eventXml(uid: String, type: String, now: Instant, stale: Instant, detail: String): String {
        val detailContent = if (detail.isBlank()) "<detail/>" else "<detail>$detail</detail>"
        val point = """<point lat="0" lon="0" hae="0" ce="$TAK_UNKNOWN_POINT_VALUE" le="$TAK_UNKNOWN_POINT_VALUE"/>"""
        return """<event version="2.0" uid="$uid" type="$type" time="$now" start="$now" stale="$stale" how="m-g">""" +
            point +
            detailContent +
            "</event>"
    }

    private fun sendXml(xml: String) {
        if (disconnected.value) return
        val bytes = xml.encodeToByteArray()
        val data = bytes.usePinned { dispatch_data_create(it.addressOf(0), bytes.size.convert(), null, null) }
        nw_connection_send(connection, data, sendContext, true) { error ->
            if (error != null && !disconnected.value) {
                Logger.w { "TAK client send error: ${currentClientInfo.id}" }
                emitDisconnected(TAKConnectionEvent.Error(IllegalStateException("TAK send failed")))
            }
        }
    }

    fun close() {
        frameBuffer.clear()
        emitDisconnected(TAKConnectionEvent.Disconnected)
    }

    /** Reports the end once, stops the keepalive and cancels the connection. */
    fun emitDisconnected(event: TAKConnectionEvent) {
        if (disconnected.compareAndSet(expect = false, update = true)) {
            onEvent(event)
            connectionScope.cancel()
            nw_connection_cancel(connection)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun dispatch_data_t.toByteArray(): ByteArray {
    val parts = mutableListOf<ByteArray>()
    dispatch_data_apply(this) { _, _, buffer, size ->
        if (buffer != null && size > 0u) parts += buffer.reinterpret<kotlinx.cinterop.ByteVar>().readBytes(size.toInt())
        true
    }
    return Der.concat(parts)
}
