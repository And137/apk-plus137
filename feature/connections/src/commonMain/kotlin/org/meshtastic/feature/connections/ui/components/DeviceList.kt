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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.DeviceType
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.add_network_device_manually
import org.meshtastic.core.resources.bluetooth
import org.meshtastic.core.resources.demo_mode
import org.meshtastic.core.resources.fwplus_show_remembered_devices
import org.meshtastic.core.resources.fwplus_show_remembered_devices_count
import org.meshtastic.core.resources.network
import org.meshtastic.core.resources.no_bluetooth_devices_hint
import org.meshtastic.core.resources.no_bluetooth_devices_seen
import org.meshtastic.core.resources.no_network_devices_hint
import org.meshtastic.core.resources.no_network_devices_seen
import org.meshtastic.core.resources.no_usb_devices_hint
import org.meshtastic.core.resources.no_usb_devices_seen
import org.meshtastic.core.resources.recent_network_devices
import org.meshtastic.core.resources.scan_bluetooth_devices
import org.meshtastic.core.resources.scan_network_devices
import org.meshtastic.core.resources.scanning_bluetooth
import org.meshtastic.core.resources.scanning_network
import org.meshtastic.core.resources.usb
import org.meshtastic.core.ui.icon.Add
import org.meshtastic.core.ui.icon.Bluetooth
import org.meshtastic.core.ui.icon.Check
import org.meshtastic.core.ui.icon.Close
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.Search
import org.meshtastic.core.ui.icon.Usb
import org.meshtastic.core.ui.icon.Wifi
import org.meshtastic.feature.connections.model.DeviceListEntry

/**
 * Unified device list: one selected BLE / Network / USB pane rendered as a scrollable [LazyColumn].
 *
 * Every pane uses the same M3 header template ([DeviceSectionHeader]). Stable per-transport keys (e.g.
 * `"ble:<fullAddress>"`) keep LazyColumn's recomposition scope tight to the actual item that changed when a user taps a
 * device card.
 *
 * [header] is emitted as the list's first item, so content above the devices scrolls with them instead of competing for
 * height with a separate scroller.
 *
 * BLE / network scanning is user-triggered — the header's trailing toggle calls back to the caller.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun DeviceList(
    connectionState: ConnectionState,
    selectedDevice: String,
    bleDevices: List<DeviceListEntry>,
    usbDevices: List<DeviceListEntry>,
    discoveredTcpDevices: List<DeviceListEntry>,
    recentTcpDevices: List<DeviceListEntry>,
    isBleScanning: Boolean,
    isNetworkScanning: Boolean,
    activeTransport: DeviceType,
    onSelectDevice: (DeviceListEntry) -> Unit,
    onToggleBleScan: () -> Unit,
    onToggleNetworkScan: () -> Unit,
    onAddManualAddress: (address: String, fullAddress: String) -> Unit,
    onRemoveRecentAddress: (DeviceListEntry) -> Unit,
    modifier: Modifier = Modifier,
    virtualDevices: List<DeviceListEntry> = emptyList(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    header: (@Composable () -> Unit)? = null,
    remembered: RememberedDevicesToggle? = null,
    deviceLabels: DeviceLabels? = null,
    forgettableBle: Set<String> = emptySet(),
    onForgetBle: (DeviceListEntry.Ble) -> Unit = {},
) {
    var showAddDialog by remember { mutableStateOf(false) }
    if (showAddDialog) ManualAddressSheet(onAdd = onAddManualAddress, onDismiss = { showAddDialog = false })
    var labelTarget by remember { mutableStateOf<DeviceListEntry?>(null) }
    if (deviceLabels != null) labelTarget?.let { LabelEditor(it, deviceLabels, onDone = { labelTarget = null }) }
    val editLabel: ((DeviceListEntry) -> Unit)? = deviceLabels?.let { { device -> labelTarget = device } }
    val labels = deviceLabels?.labels.orEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        header?.let { item(key = "header:connection", contentType = "connection") { it() } }
        when (activeTransport) {
            DeviceType.BLE ->
                bluetoothSection(
                    bleDevices = bleDevices,
                    connectionState = connectionState,
                    selectedDevice = selectedDevice,
                    isBleScanning = isBleScanning,
                    onSelectDevice = onSelectDevice,
                    onToggleBleScan = onToggleBleScan,
                    remembered = remembered?.let { it.copy(hiddenCount = it.hiddenBle) },
                    labels = labels,
                    onEditLabel = editLabel,
                    forgettable = forgettableBle,
                    onForget = onForgetBle,
                )

            DeviceType.TCP ->
                networkSection(
                    discoveredTcpDevices = discoveredTcpDevices,
                    recentTcpDevices = recentTcpDevices,
                    connectionState = connectionState,
                    selectedDevice = selectedDevice,
                    isNetworkScanning = isNetworkScanning,
                    onSelectDevice = onSelectDevice,
                    onToggleNetworkScan = onToggleNetworkScan,
                    onAddManually = { showAddDialog = true },
                    onRemoveRecentAddress = onRemoveRecentAddress,
                    remembered = remembered?.let { it.copy(hiddenCount = it.hiddenTcp) },
                    labels = labels,
                    onEditLabel = editLabel,
                )

            DeviceType.USB ->
                usbSection(
                    usbDevices = usbDevices,
                    connectionState = connectionState,
                    selectedDevice = selectedDevice,
                    onSelectDevice = onSelectDevice,
                )
        }
        if (virtualDevices.isNotEmpty()) {
            virtualSection(
                virtualDevices = virtualDevices,
                connectionState = connectionState,
                selectedDevice = selectedDevice,
                onSelectDevice = onSelectDevice,
            )
        }
    }
}

private fun LazyListScope.virtualSection(
    virtualDevices: List<DeviceListEntry>,
    connectionState: ConnectionState,
    selectedDevice: String,
    onSelectDevice: (DeviceListEntry) -> Unit,
) {
    item(key = "header:demo", contentType = "header") {
        DeviceSectionHeader(title = stringResource(Res.string.demo_mode))
    }
    items(virtualDevices, key = { device -> "demo:${device.fullAddress}" }, contentType = { "device" }) { device ->
        DeviceCard(
            device = device,
            connectionState = connectionState,
            selectedDevice = selectedDevice,
            onSelect = onSelectDevice,
        )
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.bluetoothSection(
    bleDevices: List<DeviceListEntry>,
    connectionState: ConnectionState,
    selectedDevice: String,
    isBleScanning: Boolean,
    onSelectDevice: (DeviceListEntry) -> Unit,
    onToggleBleScan: () -> Unit,
    remembered: RememberedDevicesToggle?,
    labels: Map<String, String>,
    onEditLabel: ((DeviceListEntry) -> Unit)?,
    forgettable: Set<String>,
    onForget: (DeviceListEntry.Ble) -> Unit,
) {
    item(key = "header:ble", contentType = "header") {
        DeviceSectionHeader(
            title = stringResource(Res.string.bluetooth),
            showProgress = isBleScanning,
            trailing = {
                ScanToggleAction(
                    isScanning = isBleScanning,
                    scanLabel = stringResource(Res.string.scan_bluetooth_devices),
                    scanningLabel = stringResource(Res.string.scanning_bluetooth),
                    onToggle = onToggleBleScan,
                )
            },
        )
    }
    rememberedToggleItem(remembered, key = "toggle:ble-remembered")
    items(bleDevices, key = { device -> "ble:${device.fullAddress}" }, contentType = { "device" }) { device ->
        // apk-plus137: a radio remembered from an earlier connection (iOS) can be removed with a long press.
        val ble = device as? DeviceListEntry.Ble
        DeviceCard(
            device = device,
            connectionState = connectionState,
            selectedDevice = selectedDevice,
            onSelect = onSelectDevice,
            modifier = Modifier.animateItem(),
            onDelete = ble?.takeIf { it.device.address in forgettable }?.let { entry -> { onForget(entry) } },
            label = labels[device.fullAddress],
            onEditLabel = onEditLabel,
        )
    }
    if (bleDevices.isEmpty()) {
        item(key = "empty:ble", contentType = "empty") {
            SectionEmptyState(
                text = stringResource(Res.string.no_bluetooth_devices_seen),
                supportingText = stringResource(Res.string.no_bluetooth_devices_hint),
                imageVector = MeshtasticIcons.Bluetooth,
            )
        }
    }
}

private fun LazyListScope.usbSection(
    usbDevices: List<DeviceListEntry>,
    connectionState: ConnectionState,
    selectedDevice: String,
    onSelectDevice: (DeviceListEntry) -> Unit,
) {
    item(key = "header:usb", contentType = "header") { DeviceSectionHeader(title = stringResource(Res.string.usb)) }
    items(usbDevices, key = { device -> "usb:${device.fullAddress}" }, contentType = { "device" }) { device ->
        DeviceCard(
            device = device,
            connectionState = connectionState,
            selectedDevice = selectedDevice,
            onSelect = onSelectDevice,
        )
    }
    if (usbDevices.isEmpty()) {
        item(key = "empty:usb", contentType = "empty") {
            SectionEmptyState(
                text = stringResource(Res.string.no_usb_devices_seen),
                supportingText = stringResource(Res.string.no_usb_devices_hint),
                imageVector = MeshtasticIcons.Usb,
            )
        }
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.networkSection(
    discoveredTcpDevices: List<DeviceListEntry>,
    recentTcpDevices: List<DeviceListEntry>,
    connectionState: ConnectionState,
    selectedDevice: String,
    isNetworkScanning: Boolean,
    onSelectDevice: (DeviceListEntry) -> Unit,
    onToggleNetworkScan: () -> Unit,
    onAddManually: () -> Unit,
    onRemoveRecentAddress: (DeviceListEntry) -> Unit,
    remembered: RememberedDevicesToggle?,
    labels: Map<String, String>,
    onEditLabel: ((DeviceListEntry) -> Unit)?,
) {
    item(key = "header:tcp-discovered", contentType = "header") {
        DeviceSectionHeader(
            title = stringResource(Res.string.network),
            showProgress = isNetworkScanning,
            trailing = {
                ScanToggleAction(
                    isScanning = isNetworkScanning,
                    scanLabel = stringResource(Res.string.scan_network_devices),
                    scanningLabel = stringResource(Res.string.scanning_network),
                    onToggle = onToggleNetworkScan,
                )
            },
        )
    }
    rememberedToggleItem(remembered, key = "toggle:tcp-remembered")
    items(
        discoveredTcpDevices,
        key = { device -> "tcp-discovered:${device.fullAddress}" },
        contentType = { "device" },
    ) { device ->
        DeviceCard(
            device = device,
            connectionState = connectionState,
            selectedDevice = selectedDevice,
            onSelect = onSelectDevice,
            label = labels[device.fullAddress],
            onEditLabel = onEditLabel,
        )
    }

    if (discoveredTcpDevices.isEmpty() && recentTcpDevices.isEmpty()) {
        item(key = "empty:tcp", contentType = "empty") {
            SectionEmptyState(
                text = stringResource(Res.string.no_network_devices_seen),
                supportingText = stringResource(Res.string.no_network_devices_hint),
                imageVector = MeshtasticIcons.Wifi,
            )
        }
    }

    recentNetworkSection(
        recentTcpDevices = recentTcpDevices,
        connectionState = connectionState,
        selectedDevice = selectedDevice,
        onSelectDevice = onSelectDevice,
        onRemoveRecentAddress = onRemoveRecentAddress,
        labels = labels,
        onEditLabel = onEditLabel,
    )

    item(key = "action:add-network", contentType = "action") {
        ConnectionActionButton(
            onClick = onAddManually,
            icon = MeshtasticIcons.Add,
            text = stringResource(Res.string.add_network_device_manually),
            modifier = Modifier.fillMaxWidth(),
            style = ConnectionActionButtonStyle.Tonal,
        )
    }

    item(key = "spacer:bottom", contentType = "spacer") { Spacer(Modifier.height(16.dp)) }
}

private fun LazyListScope.recentNetworkSection(
    recentTcpDevices: List<DeviceListEntry>,
    connectionState: ConnectionState,
    selectedDevice: String,
    onSelectDevice: (DeviceListEntry) -> Unit,
    onRemoveRecentAddress: (DeviceListEntry) -> Unit,
    labels: Map<String, String>,
    onEditLabel: ((DeviceListEntry) -> Unit)?,
) {
    if (recentTcpDevices.isEmpty()) return
    item(key = "header:tcp-recent", contentType = "header") {
        DeviceSectionHeader(title = stringResource(Res.string.recent_network_devices))
    }
    items(
        recentTcpDevices,
        key = { device -> "tcp-recent:${device.fullAddress}" },
        contentType = { "device" },
    ) { device ->
        DeviceCard(
            device = device,
            connectionState = connectionState,
            selectedDevice = selectedDevice,
            onSelect = onSelectDevice,
            onDelete = onRemoveRecentAddress,
            label = labels[device.fullAddress],
            onEditLabel = onEditLabel,
        )
    }
}

/** User-given device names ([labels] by full address) and how to change one; null label clears it. */
data class DeviceLabels(val labels: Map<String, String>, val onSetLabel: (fullAddress: String, label: String?) -> Unit)

/**
 * The "show remembered devices" switch: [show] lists remembered devices that are out of range right now, [hiddenCount]
 * says how many the current pane hides while it is off.
 */
data class RememberedDevicesToggle(
    val show: Boolean,
    val onShowChange: (Boolean) -> Unit,
    val hiddenBle: Int = 0,
    val hiddenTcp: Int = 0,
    val hiddenCount: Int = 0,
)

private fun LazyListScope.rememberedToggleItem(remembered: RememberedDevicesToggle?, key: String) {
    remembered ?: return
    item(key = key, contentType = "toggle") {
        val label =
            if (!remembered.show && remembered.hiddenCount > 0) {
                stringResource(Res.string.fwplus_show_remembered_devices_count, remembered.hiddenCount)
            } else {
                stringResource(Res.string.fwplus_show_remembered_devices)
            }
        FilterChip(
            selected = remembered.show,
            onClick = { remembered.onShowChange(!remembered.show) },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon =
            if (remembered.show) {
                { Icon(MeshtasticIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
            } else {
                null
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

/** Single device row: card + [DeviceListItem]. Factored out so every section renders items identically. */
@Composable
private fun DeviceCard(
    device: DeviceListEntry,
    connectionState: ConnectionState,
    selectedDevice: String,
    onSelect: (DeviceListEntry) -> Unit,
    modifier: Modifier = Modifier,
    onDelete: ((DeviceListEntry) -> Unit)? = null,
    label: String? = null,
    onEditLabel: ((DeviceListEntry) -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        DeviceListItem(
            connectionState =
            connectionState.takeIf { device.fullAddress == selectedDevice } ?: ConnectionState.Disconnected,
            device = device,
            onSelect = { onSelect(device) },
            onDelete = onDelete?.let { delete -> { delete(device) } },
            rssi = (device as? DeviceListEntry.Ble)?.device?.rssi,
            label = label,
            onEditLabel = onEditLabel?.let { edit -> { edit(device) } },
        )
    }
}

/** Compact text-button variant of the scan toggle, used inside a section header's trailing slot. */
@Composable
private fun ScanToggleAction(isScanning: Boolean, scanLabel: String, scanningLabel: String, onToggle: () -> Unit) {
    ConnectionActionButton(
        onClick = onToggle,
        icon = if (isScanning) MeshtasticIcons.Close else MeshtasticIcons.Search,
        text = if (isScanning) scanningLabel else scanLabel,
        style = ConnectionActionButtonStyle.Text,
    )
}

/**
 * Inline empty state for an individual transport section. Follows Material 3 inline empty-state guidance: a small,
 * muted icon, a short title, and an optional supporting hint. Rendered within the section's flow (no full-page
 * takeover); encourages the user to act via the section header's scan toggle rather than duplicating action buttons.
 */
@Composable
private fun SectionEmptyState(
    text: String,
    imageVector: ImageVector,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
