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
@file:OptIn(ExperimentalForeignApi::class)

package org.meshtastic.core.ble

import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.meshtastic.core.model.util.anonymize
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCharacteristic
import platform.CoreBluetooth.CBCharacteristicPropertyWriteWithoutResponse
import platform.CoreBluetooth.CBCharacteristicWriteWithResponse
import platform.CoreBluetooth.CBCharacteristicWriteWithoutResponse
import platform.CoreBluetooth.CBDescriptor
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreBluetooth.CBPeripheral
import platform.CoreBluetooth.CBPeripheralDelegateProtocol
import platform.CoreBluetooth.CBService
import platform.CoreBluetooth.CBUUID
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSUUID
import platform.Foundation.dataWithBytes
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/** A CoreBluetooth request that failed or a link that went away during one. */
class CoreBluetoothBleException(message: String) : Exception(message)

/** Creates [CoreBluetoothBleConnection]s. */
class CoreBluetoothBleConnectionFactory : BleConnectionFactory {
    override fun create(scope: CoroutineScope, tag: String): BleConnection = CoreBluetoothBleConnection(scope, tag)
}

/**
 * apk-plus137: a [BleConnection] straight on CoreBluetooth, with its own CBCentralManager, for links that must ask the
 * peripheral for one service by UUID.
 *
 * Kable discovers services on Apple only with a nil filter, and iOS answers that from its attribute cache. The ESP32
 * OTA loader keeps the node's Bluetooth identity, so after the reboot iOS still serves the normal firmware's services
 * (Meshtastic + battery) and the OTA service is never seen, not even after "Forget This Device". [profile] here calls
 * `discoverServices([uuid])` for the one service, as the stock Meshtastic iOS app does for its ESP32 OTA.
 *
 * One operation of each kind runs at a time (CoreBluetooth reports results per peripheral, not per request), and every
 * CoreBluetooth call and callback runs on the main queue, so the state below is touched from one thread only.
 */
@Suppress("TooManyFunctions")
class CoreBluetoothBleConnection(private val scope: CoroutineScope, private val tag: String) : BleConnection {

    private val _deviceFlow = MutableStateFlow<BleDevice?>(null)
    override val deviceFlow: StateFlow<BleDevice?> = _deviceFlow.asStateFlow()
    override val device: BleDevice?
        get() = _deviceFlow.value

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected())
    override val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val managerState = MutableStateFlow<Long?>(null)
    private val delegate = CoreBluetoothDelegate(this)
    private var central: CBCentralManager? = null
    private var peripheral: CBPeripheral? = null
    private var connectionScope: CoroutineScope? = null
    private var disconnectRequested = false

    private val operationLock = Mutex()
    private var servicesDiscovered: CompletableDeferred<NSError?>? = null
    private var characteristicsDiscovered: CompletableDeferred<NSError?>? = null
    private var descriptorsDiscovered: CompletableDeferred<NSError?>? = null
    private var writeDone: CompletableDeferred<NSError?>? = null
    private var readDone: CompletableDeferred<ByteArray>? = null
    private var readyToWrite: CompletableDeferred<Unit>? = null
    private val notifyStateDone = mutableMapOf<String, CompletableDeferred<NSError?>>()
    private val notifyChannels = mutableMapOf<String, Channel<ByteArray>>()

    override suspend fun connect(device: BleDevice) {
        connectAndAwait(device, DEFAULT_CONNECT_TIMEOUT)
    }

    override suspend fun connectAndAwait(device: BleDevice, timeout: Duration): BleConnectionState {
        _deviceFlow.value = device
        return connectTo(device.address, timeout)
    }

    private suspend fun connectTo(address: String, timeout: Duration): BleConnectionState = withTimeout(timeout) {
        onMain {
            val manager = central ?: CBCentralManager(delegate = delegate, queue = null).also { central = it }
            managerState.first { it == CBManagerStatePoweredOn }
            val target =
                manager.retrievePeripheralsWithIdentifiers(listOf(NSUUID(uUIDString = address))).firstOrNull()
                    as? CBPeripheral
                    ?: throw CoreBluetoothBleException("iOS does not know the device ${address.anonymize()}")
            peripheral = target
            target.delegate = delegate
            disconnectRequested = false
            _connectionState.value = BleConnectionState.Connecting
            Logger.i { "$tag: connecting over CoreBluetooth" }
            manager.connectPeripheral(target, options = null)
        }
        connectionState.first { it is BleConnectionState.Connected || it is BleConnectionState.Disconnected }
    }

    override suspend fun disconnect() {
        val target = onMain { peripheral } ?: return
        onMain {
            disconnectRequested = true
            if (connectionState.value !is BleConnectionState.Disconnected) {
                _connectionState.value = BleConnectionState.Disconnecting
                central?.cancelPeripheralConnection(target)
            }
        }
        withTimeoutOrNull(DISCONNECT_TIMEOUT) { connectionState.first { it is BleConnectionState.Disconnected } }
        onMain { linkGone(target, BleConnectionState.Disconnected(DisconnectReason.LocalDisconnect)) }
    }

    override suspend fun <T> profile(
        serviceUuid: Uuid,
        timeout: Duration,
        setup: suspend CoroutineScope.(BleService) -> T,
    ): T = withTimeout(timeout) {
        val target = onMain { peripheral } ?: throw CoreBluetoothBleException("Not connected")
        val cScope = onMain { connectionScope } ?: throw CoreBluetoothBleException("No active connection")
        val wanted = serviceUuid.toCbUuid()
        val service = operationLock.withLock {
            val servicesError = request({ servicesDiscovered = it }) { target.discoverServices(listOf(wanted)) }
            servicesError?.let { throw CoreBluetoothBleException("Service discovery failed: ${it.text()}") }
            val found =
                onMain { target.services.orEmpty().filterIsInstance<CBService>().firstOrNull { it.UUID == wanted } }
                    ?: throw CoreBluetoothBleException(
                        "Service $serviceUuid not found; found: ${onMain { target.serviceNames() }}",
                    )
            val charsError =
                request({ characteristicsDiscovered = it }) {
                    target.discoverCharacteristics(null, forService = found)
                }
            charsError?.let { throw CoreBluetoothBleException("Characteristic discovery failed: ${it.text()}") }
            // Ask for the descriptors too: iOS otherwise reuses the notification descriptor (CCCD) handle it
            // cached for the normal firmware, and the loader refuses the subscription with ATT error 6.
            for (
            characteristic in
            onMain { found.characteristics.orEmpty().filterIsInstance<CBCharacteristic>() }
            ) {
                val descriptorsError =
                    request({ descriptorsDiscovered = it }) {
                        target.discoverDescriptorsForCharacteristic(characteristic)
                    }
                val descriptors = onMain { characteristic.descriptorNames() }
                Logger.d {
                    "$tag: characteristic ${characteristic.UUID.UUIDString} properties " +
                        "${characteristic.properties} descriptors $descriptors" +
                        (descriptorsError?.let { ", error ${it.text()}" } ?: "")
                }
            }
            found
        }
        val count = onMain { service.characteristicCount() }
        Logger.i { "$tag: CoreBluetooth found service $serviceUuid with $count characteristics" }
        cScope.setup(Service(target, service))
    }

    override fun maximumWriteValueLength(writeType: BleWriteType): Int? = peripheral
        ?.maximumWriteValueLengthForType(
            if (writeType == BleWriteType.WITH_RESPONSE) {
                CBCharacteristicWriteWithResponse
            } else {
                CBCharacteristicWriteWithoutResponse
            },
        )
        ?.toInt()
        ?.takeIf { it > 0 }

    /**
     * Runs [action] on the main queue after installing the deferred it completes through [install], and waits for it.
     * The caller holds [operationLock] (or is the only user of that kind of request).
     */
    private suspend fun <T> request(install: (CompletableDeferred<T>?) -> Unit, action: () -> Unit): T {
        val deferred = CompletableDeferred<T>()
        onMain {
            install(deferred)
            action()
        }
        return try {
            deferred.await()
        } finally {
            withContext(NonCancellable) { onMain { install(null) } }
        }
    }

    /** Ends the link's local state: fails waiting requests, closes notification streams, stops the link's jobs. */
    private fun linkGone(target: CBPeripheral, state: BleConnectionState.Disconnected) {
        if (peripheral != target) return
        val gone = CoreBluetoothBleException("Bluetooth link closed")
        servicesDiscovered?.completeExceptionally(gone)
        characteristicsDiscovered?.completeExceptionally(gone)
        descriptorsDiscovered?.completeExceptionally(gone)
        writeDone?.completeExceptionally(gone)
        readDone?.completeExceptionally(gone)
        readyToWrite?.completeExceptionally(gone)
        notifyStateDone.values.forEach { it.completeExceptionally(gone) }
        notifyStateDone.clear()
        notifyChannels.values.forEach { it.close(gone) }
        notifyChannels.clear()
        connectionScope?.cancel()
        connectionScope = null
        target.delegate = null
        peripheral = null
        _connectionState.value = state
    }

    private inner class Service(private val target: CBPeripheral, private val service: CBService) : BleService {

        private fun find(characteristic: BleCharacteristic): CBCharacteristic? {
            val wanted = characteristic.uuid.toCbUuid()
            return service.characteristics.orEmpty().filterIsInstance<CBCharacteristic>().firstOrNull {
                it.UUID == wanted
            }
        }

        private suspend fun require(characteristic: BleCharacteristic): CBCharacteristic =
            onMain { find(characteristic) }
                ?: throw CoreBluetoothBleException("Characteristic ${characteristic.uuid} not found")

        override fun hasCharacteristic(characteristic: BleCharacteristic): Boolean = find(characteristic) != null

        override fun discoveredCharacteristicUuids(): List<Uuid> =
            service.characteristics.orEmpty().filterIsInstance<CBCharacteristic>().mapNotNull {
                runCatching { Uuid.parse(it.UUID.UUIDString) }.getOrNull()
            }

        override fun observe(characteristic: BleCharacteristic): Flow<ByteArray> = observe(characteristic) {}

        override fun observe(characteristic: BleCharacteristic, onSubscription: suspend () -> Unit): Flow<ByteArray> =
            flow {
                val cb = require(characteristic)
                val key = cb.key()
                val values = Channel<ByteArray>(Channel.UNLIMITED)
                onMain { notifyChannels[key] = values }
                try {
                    val error =
                        request({ d -> setNotifyWaiter(key, d) }) {
                            target.setNotifyValue(true, forCharacteristic = cb)
                        }
                    error?.let { throw CoreBluetoothBleException("Subscribing failed: ${it.text()}") }
                    onSubscription()
                    for (value in values) emit(value)
                } finally {
                    withContext(NonCancellable) {
                        onMain { if (notifyChannels[key] === values) notifyChannels.remove(key) }
                    }
                }
            }

        override suspend fun read(characteristic: BleCharacteristic): ByteArray {
            val cb = require(characteristic)
            return operationLock.withLock {
                request({ readDone = it }) { target.readValueForCharacteristic(cb) }
            }
        }

        override fun preferredWriteType(characteristic: BleCharacteristic): BleWriteType {
            val properties = find(characteristic)?.properties ?: 0uL
            return if ((properties and CBCharacteristicPropertyWriteWithoutResponse) != 0uL) {
                BleWriteType.WITHOUT_RESPONSE
            } else {
                BleWriteType.WITH_RESPONSE
            }
        }

        override suspend fun write(characteristic: BleCharacteristic, data: ByteArray, writeType: BleWriteType) {
            val cb = require(characteristic)
            val payload = data.toNSData()
            operationLock.withLock {
                if (writeType == BleWriteType.WITH_RESPONSE) {
                    val error =
                        request({ writeDone = it }) {
                            target.writeValue(payload, forCharacteristic = cb, type = CBCharacteristicWriteWithResponse)
                        }
                    error?.let { throw CoreBluetoothBleException("Write refused: ${it.text()}") }
                } else {
                    // iOS drops writes without response it has no room for; wait until it says it can take more.
                    while (!onMain { target.canSendWriteWithoutResponse }) {
                        withTimeout(WRITE_READY_TIMEOUT) {
                            request({ readyToWrite = it }) {
                                if (target.canSendWriteWithoutResponse) readyToWrite?.complete(Unit)
                            }
                        }
                    }
                    onMain {
                        target.writeValue(payload, forCharacteristic = cb, type = CBCharacteristicWriteWithoutResponse)
                    }
                }
            }
        }
    }

    private fun setNotifyWaiter(key: String, waiter: CompletableDeferred<NSError?>?) {
        if (waiter == null) {
            notifyStateDone.remove(key)
        } else {
            notifyStateDone[key] = waiter
        }
    }

    // CoreBluetooth callbacks, delivered on the main queue by CoreBluetoothDelegate.

    internal fun onManagerState(state: Long) {
        managerState.value = state
    }

    internal fun onConnected(target: CBPeripheral) {
        if (target != peripheral) return
        Logger.i { "$tag: CoreBluetooth link up" }
        connectionScope = scope + SupervisorJob(scope.coroutineContext[Job])
        _connectionState.value = BleConnectionState.Connected
    }

    internal fun onConnectFailed(target: CBPeripheral, error: NSError?) {
        Logger.w { "$tag: CoreBluetooth connect failed: ${error?.text()}" }
        linkGone(target, BleConnectionState.Disconnected(DisconnectReason.ConnectionFailed))
    }

    internal fun onDisconnected(target: CBPeripheral, error: NSError?) {
        Logger.i { "$tag: CoreBluetooth link down: ${error?.text() ?: "requested"}" }
        val reason =
            when {
                disconnectRequested -> DisconnectReason.LocalDisconnect
                error?.code == CB_ERROR_CONNECTION_TIMEOUT -> DisconnectReason.Timeout
                else -> DisconnectReason.RemoteDisconnect
            }
        linkGone(target, BleConnectionState.Disconnected(reason))
    }

    internal fun onServicesDiscovered(error: NSError?) {
        servicesDiscovered?.complete(error)
    }

    internal fun onCharacteristicsDiscovered(error: NSError?) {
        characteristicsDiscovered?.complete(error)
    }

    internal fun onValue(characteristic: CBCharacteristic, error: NSError?) {
        val value = characteristic.value?.toByteArray() ?: ByteArray(0)
        val pendingRead = readDone
        if (pendingRead != null && !pendingRead.isCompleted) {
            if (error != null) {
                pendingRead.completeExceptionally(CoreBluetoothBleException("Read failed: ${error.text()}"))
            } else {
                pendingRead.complete(value)
            }
            return
        }
        if (error == null) notifyChannels[characteristic.key()]?.trySend(value)
    }

    internal fun onDescriptorsDiscovered(error: NSError?) {
        descriptorsDiscovered?.complete(error)
    }

    internal fun onWritten(error: NSError?) {
        writeDone?.complete(error)
    }

    internal fun onNotifyState(characteristic: CBCharacteristic, error: NSError?) {
        notifyStateDone[characteristic.key()]?.complete(error)
    }

    internal fun onReadyToWrite() {
        readyToWrite?.complete(Unit)
    }

    companion object {
        /**
         * Looks [serviceUuid] up on the device [address] with a targeted discovery, which makes iOS read the device's
         * table again instead of serving its cache, then lets go. Another connection to the device (Kable's) keeps the
         * link up meanwhile and sees the new table only after it reconnects.
         */
        internal suspend fun refreshService(address: String, serviceUuid: Uuid): Boolean = coroutineScope {
            // The caller's scope owns this short connection; disconnect() cancels the link's own jobs again.
            val connection = CoreBluetoothBleConnection(this, "BLE cache refresh")
            try {
                withTimeout(REFRESH_TIMEOUT) {
                    connection.connectTo(address, REFRESH_TIMEOUT) is BleConnectionState.Connected &&
                        runCatching { connection.profile(serviceUuid, REFRESH_TIMEOUT) { true } }.getOrDefault(false)
                }
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                if (
                    e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) {
                    throw e
                }
                Logger.w { "BLE cache refresh for $serviceUuid failed: ${e.message}" }
                false
            } finally {
                withContext(NonCancellable) { connection.disconnect() }
            }
        }

        private val REFRESH_TIMEOUT = 10.seconds
        private val DEFAULT_CONNECT_TIMEOUT = 30.seconds
        private val DISCONNECT_TIMEOUT = 5.seconds
        private val WRITE_READY_TIMEOUT = 5.seconds
        private const val CB_ERROR_CONNECTION_TIMEOUT = 6L
    }
}

private suspend fun <T> onMain(block: suspend () -> T): T = withContext(Dispatchers.Main) { block() }

private fun Uuid.toCbUuid(): CBUUID = CBUUID.UUIDWithString(toString())

private fun CBCharacteristic.key(): String = UUID.UUIDString.lowercase()

private fun CBService.characteristicCount(): Int = characteristics?.size ?: 0

private fun CBPeripheral.serviceNames(): List<String> =
    services.orEmpty().filterIsInstance<CBService>().map { it.UUID.UUIDString }

private fun CBCharacteristic.descriptorNames(): List<String> =
    descriptors.orEmpty().filterIsInstance<CBDescriptor>().map { it.UUID.UUIDString }

private fun NSError.text(): String = "$localizedDescription ($domain $code)"

private fun ByteArray.toNSData(): NSData = if (isEmpty()) {
    NSData()
} else {
    usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }
}

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

/** Forwards CoreBluetooth's callbacks to [owner]; a separate class because Objective-C subclasses can't be inner. */
@Suppress("TooManyFunctions")
private class CoreBluetoothDelegate(private val owner: CoreBluetoothBleConnection) :
    NSObject(),
    CBCentralManagerDelegateProtocol,
    CBPeripheralDelegateProtocol {

    override fun centralManagerDidUpdateState(central: CBCentralManager) {
        owner.onManagerState(central.state)
    }

    override fun centralManager(central: CBCentralManager, didConnectPeripheral: CBPeripheral) {
        owner.onConnected(didConnectPeripheral)
    }

    @ObjCSignatureOverride
    override fun centralManager(central: CBCentralManager, didFailToConnectPeripheral: CBPeripheral, error: NSError?) {
        owner.onConnectFailed(didFailToConnectPeripheral, error)
    }

    @ObjCSignatureOverride
    override fun centralManager(central: CBCentralManager, didDisconnectPeripheral: CBPeripheral, error: NSError?) {
        owner.onDisconnected(didDisconnectPeripheral, error)
    }

    override fun peripheral(peripheral: CBPeripheral, didDiscoverServices: NSError?) {
        owner.onServicesDiscovered(didDiscoverServices)
    }

    @ObjCSignatureOverride
    override fun peripheral(
        peripheral: CBPeripheral,
        didDiscoverCharacteristicsForService: CBService,
        error: NSError?,
    ) {
        owner.onCharacteristicsDiscovered(error)
    }

    @ObjCSignatureOverride
    override fun peripheral(
        peripheral: CBPeripheral,
        didDiscoverDescriptorsForCharacteristic: CBCharacteristic,
        error: NSError?,
    ) {
        owner.onDescriptorsDiscovered(error)
    }

    @ObjCSignatureOverride
    override fun peripheral(
        peripheral: CBPeripheral,
        didUpdateValueForCharacteristic: CBCharacteristic,
        error: NSError?,
    ) {
        owner.onValue(didUpdateValueForCharacteristic, error)
    }

    @ObjCSignatureOverride
    override fun peripheral(
        peripheral: CBPeripheral,
        didWriteValueForCharacteristic: CBCharacteristic,
        error: NSError?,
    ) {
        owner.onWritten(error)
    }

    @ObjCSignatureOverride
    override fun peripheral(
        peripheral: CBPeripheral,
        didUpdateNotificationStateForCharacteristic: CBCharacteristic,
        error: NSError?,
    ) {
        owner.onNotifyState(didUpdateNotificationStateForCharacteristic, error)
    }

    override fun peripheralIsReadyToSendWriteWithoutResponse(peripheral: CBPeripheral) {
        owner.onReadyToWrite()
    }
}
