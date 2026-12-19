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
package org.meshtastic.feature.connections.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.ble.BleConnectionState
import org.meshtastic.core.common.util.MetricFormatter
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.effectiveLongName
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.disconnect
import org.meshtastic.core.resources.rssi
import org.meshtastic.core.resources.unknown
import org.meshtastic.core.ui.component.MaterialBatteryInfo
import org.meshtastic.core.ui.component.MaterialSignalInfo
import org.meshtastic.core.ui.component.NodeChip
import org.meshtastic.core.ui.icon.Bluetooth
import org.meshtastic.core.ui.icon.ChevronRight
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.Refresh
import org.meshtastic.core.ui.theme.AppTheme
import org.meshtastic.feature.connections.model.DeviceListEntry
import org.meshtastic.proto.Config
import org.meshtastic.proto.EnvironmentMetrics
import org.meshtastic.proto.Paxcount
import org.meshtastic.proto.User
import kotlin.time.Duration.Companion.seconds

private const val RSSI_DELAY = 3
private const val RSSI_TIMEOUT = 1

/** The one read made when the signal is tapped: more time than the background poll, nothing else waits on it. */
private const val RSSI_TAP_TIMEOUT = 3
private const val READING_ALPHA = 0.3f

/**
 * Plain text resolved outside the animated connected-device subtree.
 *
 * TODO(CMP-6615): Remove this bundle and the caller-provided component labels after upgrading from Compose
 *   Multiplatform 1.11.1 to a release containing the Android resource-loading fix.
 */
@Immutable
data class CurrentlyConnectedText(
    val unknownLabel: String,
    val rssiLabel: String,
    val disconnectLabel: String,
    val firmwareVersion: String?,
    val loraSummary: String? = null,
)

/** Preset and region labels for the connected card; [region] is null while the region is unset. */
data class LoraSummary(val preset: String, val region: String?)

/** Null until the LoRa config is known. */
fun loraSummary(
    lora: Config.LoRaConfig?,
    presetLabel: String?,
    regionLabel: String?,
    customLabel: String,
): LoraSummary? {
    if (lora == null) return null
    val preset = if (lora.use_preset) presetLabel ?: lora.modem_preset.name else customLabel
    val region = if (lora.region == Config.LoRaConfig.RegionCode.UNSET) null else regionLabel ?: lora.region.name
    return LoraSummary(preset, region)
}

@Suppress("LoopWithTooManyJumpStatements", "TooGenericExceptionCaught")
@Composable
fun CurrentlyConnectedInfo(
    node: Node,
    text: CurrentlyConnectedText,
    onNavigateToNodeDetails: (Int) -> Unit,
    onClickDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
    bleDevice: DeviceListEntry.Ble? = null,
    onClickLora: () -> Unit = {},
    deviceLabel: String? = null,
) {
    // Null until the first successful read: 0 dBm is the strongest value on this scale, not "unknown". apk-plus137:
    // starts from the last reading of this node, so switching cards and back keeps it.
    val address = bleDevice?.device?.address
    var rssi by remember(address) { mutableStateOf(address?.let(BluetoothSignalMemory::reading)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(bleDevice, lifecycle) {
        if (bleDevice == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            bleDevice.device.state.collectLatest { state ->
                // apk-plus137: as in stock. The list entry's own state stays Disconnected for the whole link (the
                // transport connects another object), so no background read touches a live link; it would add GATT
                // operations next to the app's traffic, and a Hydra node dropped the link under them. The signal is
                // read
                // once when the user taps it (below).
                // The last reading stays: this entry is Disconnected even while the node is connected, so clearing
                // here wiped the remembered value every time the card came back.
                if (state != BleConnectionState.Connected) return@collectLatest
                while (true) {
                    try {
                        val latestRssi = withTimeout(RSSI_TIMEOUT.seconds) { bleDevice.device.readRssi() }
                        if (latestRssi != rssi) rssi = latestRssi
                    } catch (_: TimeoutCancellationException) {
                        Logger.d { "RSSI read timed out" }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logger.d(e) { "Failed to read RSSI" }
                    }
                    delay(RSSI_DELAY.seconds)
                }
            }
        }
    }
    Column(modifier = modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MaterialBatteryInfo(level = node.batteryLevel, voltage = node.voltage, unknownLabel = text.unknownLabel)
            // apk-plus137: the phone's Bluetooth signal to the node, as bars and dBm. A tap reads it once from the
            // link.
            if (bleDevice != null) {
                BluetoothSignalButton(bleDevice = bleDevice, rssi = rssi, unknownLabel = text.unknownLabel) {
                    rssi = it
                    BluetoothSignalMemory.remember(bleDevice.device.address, it)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NodeChip(node = node, onClick = { onNavigateToNodeDetails(it.num) })

            Column(modifier = Modifier.weight(1f, fill = true)) {
                Text(text = node.effectiveLongName, style = MaterialTheme.typography.titleMediumEmphasized)
                // The node keeps its mesh name here; the user's name for the device is a small line below.
                deviceLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                text.firmwareVersion?.let { firmwareVersion ->
                    Text(
                        text = firmwareVersion,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        text.loraSummary?.let { LoraRow(summary = it, onClick = onClickLora) }

        DisconnectButton(onClick = onClickDisconnect, label = text.disconnectLabel)
    }
}

/** The signal bars with their dBm; a tap reads the signal once from the link and hands it to [onRssi]. */
@Suppress("TooGenericExceptionCaught")
@Composable
private fun BluetoothSignalButton(
    bleDevice: DeviceListEntry.Ble,
    rssi: Int?,
    unknownLabel: String,
    onRssi: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    // An outlined button like the others on this card, so the signal reads as something to tap.
    OutlinedButton(
        onClick = {
            if (reading) return@OutlinedButton
            reading = true
            scope.launch {
                try {
                    withTimeout(RSSI_TAP_TIMEOUT.seconds) { bleDevice.device.readRssi() }?.let(onRssi)
                } catch (_: TimeoutCancellationException) {
                    Logger.d { "RSSI read timed out" }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.d(e) { "Failed to read RSSI" }
                } finally {
                    reading = false
                }
            }
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BluetoothSignal(rssi = rssi, unknownLabel = unknownLabel)
            // Dimmed while the read is running.
            Icon(
                imageVector = MeshtasticIcons.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp).alpha(if (reading) READING_ALPHA else 1f),
            )
        }
    }
}

/**
 * apk-plus137: what the connection card remembers per node for the whole app session. The card is rebuilt on every
 * switch between node cards, and on iOS the scan list that supplies the node's Bluetooth entry starts empty again (iOS
 * lists no bonded devices), so without this the signal button vanished and its reading went back to unknown.
 */
internal object BluetoothSignalMemory {
    private val readings = mutableMapOf<String, Int>()
    private val entries = mutableMapOf<String, DeviceListEntry.Ble>()

    // The signal the scan list showed for the node before the link came up; a tap's reading replaces it.
    private val scanned = mutableMapOf<String, Int>()

    fun reading(address: String): Int? = readings[address] ?: scanned[address]

    fun remember(address: String, rssi: Int) {
        readings[address] = rssi
    }

    /**
     * The node's Bluetooth entry: [found] in the current list, else the last one seen for [address]. A read through
     * either goes to the live link (`readRssi` uses the active connection for that address).
     */
    fun entry(address: String, found: DeviceListEntry.Ble?): DeviceListEntry.Ble? {
        if (found != null) {
            entries[address] = found
            found.device.rssi?.let { scanned[found.device.address] = it }
        }
        return found ?: entries[address]
    }
}

/**
 * apk-plus137: Bluetooth bars plus dBm, without resource lookups inside this animated subtree (see
 * [CurrentlyConnectedText]); the bar thresholds match MaterialBluetoothSignalInfo.
 */
@Suppress("MagicNumber")
@Composable
private fun BluetoothSignal(rssi: Int?, unknownLabel: String) {
    val bars =
        when {
            rssi == null -> 0
            rssi > -60 -> 4
            rssi > -70 -> 3
            rssi > -80 -> 2
            rssi > -90 -> 1
            else -> 0
        }
    MaterialSignalInfo(
        signalBars = bars,
        signalStrengthValue = rssi?.let { MetricFormatter.rssi(it) } ?: unknownLabel,
        typeIcon = MeshtasticIcons.Bluetooth,
    )
}

@Composable
private fun LoraRow(summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(imageVector = MeshtasticIcons.ChevronRight, contentDescription = null)
    }
}

@Suppress("MagicNumber", "UnusedPrivateFunction")
@Composable
private fun CurrentlyConnectedInfoPreview() {
    AppTheme {
        CurrentlyConnectedInfo(
            node =
            Node(
                num = 13444,
                user =
                User.Builder()
                    .also { wb ->
                        wb.short_name = "\uD83E\uDEE0"
                        wb.long_name = "John Doe"
                    }
                    .build(),
                isIgnored = false,
                paxcounter =
                Paxcount.Builder()
                    .also { wb ->
                        wb.ble = 10
                        wb.wifi = 5
                    }
                    .build(),
                environmentMetrics =
                EnvironmentMetrics.Builder()
                    .also { wb ->
                        wb.temperature = 25f
                        wb.relative_humidity = 60f
                    }
                    .build(),
            ),
            text =
            CurrentlyConnectedText(
                unknownLabel = stringResource(Res.string.unknown),
                rssiLabel = stringResource(Res.string.rssi),
                disconnectLabel = stringResource(Res.string.disconnect),
                firmwareVersion = null,
            ),
            onNavigateToNodeDetails = {},
            onClickDisconnect = {},
        )
    }
}
