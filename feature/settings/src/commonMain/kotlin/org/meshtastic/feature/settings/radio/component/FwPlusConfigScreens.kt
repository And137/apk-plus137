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
@file:Suppress("MagicNumber", "TooManyFunctions")

package org.meshtastic.feature.settings.radio.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.common.util.NumberFormatter
import org.meshtastic.core.fwplus.broadcastAssist
import org.meshtastic.core.fwplus.fwPlusBtPowerDbm
import org.meshtastic.core.fwplus.fwPlusModuleConfig
import org.meshtastic.core.fwplus.fwPlusWifiPowerDbm
import org.meshtastic.core.fwplus.nodeMod
import org.meshtastic.core.fwplus.nodeModAdmin
import org.meshtastic.core.fwplus.withFwPlusRadioPower
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.fwplus_airtime_experimental
import org.meshtastic.core.resources.fwplus_airtime_hide
import org.meshtastic.core.resources.fwplus_airtime_intro
import org.meshtastic.core.resources.fwplus_airtime_limits
import org.meshtastic.core.resources.fwplus_airtime_no_duty_cycle
import org.meshtastic.core.resources.fwplus_airtime_show
import org.meshtastic.core.resources.fwplus_auto_chanutil_limiter
import org.meshtastic.core.resources.fwplus_auto_chanutil_limiter_summary
import org.meshtastic.core.resources.fwplus_auto_chanutil_threshold
import org.meshtastic.core.resources.fwplus_auto_redirect
import org.meshtastic.core.resources.fwplus_auto_redirect_summary
import org.meshtastic.core.resources.fwplus_auto_redirect_target
import org.meshtastic.core.resources.fwplus_auto_responder_enabled
import org.meshtastic.core.resources.fwplus_auto_responder_enabled_summary
import org.meshtastic.core.resources.fwplus_auto_responder_text
import org.meshtastic.core.resources.fwplus_ba_airtime_guard
import org.meshtastic.core.resources.fwplus_ba_airtime_guard_summary
import org.meshtastic.core.resources.fwplus_ba_config
import org.meshtastic.core.resources.fwplus_ba_degree_threshold
import org.meshtastic.core.resources.fwplus_ba_degree_threshold_summary
import org.meshtastic.core.resources.fwplus_ba_dup_threshold
import org.meshtastic.core.resources.fwplus_ba_dup_threshold_summary
import org.meshtastic.core.resources.fwplus_ba_enabled
import org.meshtastic.core.resources.fwplus_ba_jitter_ms
import org.meshtastic.core.resources.fwplus_ba_jitter_ms_summary
import org.meshtastic.core.resources.fwplus_ba_max_extra_hops
import org.meshtastic.core.resources.fwplus_ba_max_extra_hops_summary
import org.meshtastic.core.resources.fwplus_ba_ports_note
import org.meshtastic.core.resources.fwplus_ba_window_ms
import org.meshtastic.core.resources.fwplus_ba_window_ms_summary
import org.meshtastic.core.resources.fwplus_broadcast_assist
import org.meshtastic.core.resources.fwplus_bt_power
import org.meshtastic.core.resources.fwplus_bt_power_summary
import org.meshtastic.core.resources.fwplus_chutil_limit
import org.meshtastic.core.resources.fwplus_chutil_limit_summary
import org.meshtastic.core.resources.fwplus_configuration
import org.meshtastic.core.resources.fwplus_current_limits
import org.meshtastic.core.resources.fwplus_default
import org.meshtastic.core.resources.fwplus_flood_guard
import org.meshtastic.core.resources.fwplus_flood_guard_enabled
import org.meshtastic.core.resources.fwplus_flood_guard_enabled_summary
import org.meshtastic.core.resources.fwplus_flood_guard_other_limit
import org.meshtastic.core.resources.fwplus_flood_guard_penalty
import org.meshtastic.core.resources.fwplus_flood_guard_routing_limit
import org.meshtastic.core.resources.fwplus_flood_guard_summary
import org.meshtastic.core.resources.fwplus_flood_guard_text_limit
import org.meshtastic.core.resources.fwplus_flood_guard_window
import org.meshtastic.core.resources.fwplus_general
import org.meshtastic.core.resources.fwplus_hydra_udp_rx_copy
import org.meshtastic.core.resources.fwplus_hydra_udp_rx_copy_summary
import org.meshtastic.core.resources.fwplus_local_stats
import org.meshtastic.core.resources.fwplus_local_stats_extended
import org.meshtastic.core.resources.fwplus_local_stats_extended_summary
import org.meshtastic.core.resources.fwplus_local_stats_summary
import org.meshtastic.core.resources.fwplus_node_status
import org.meshtastic.core.resources.fwplus_opportunistic_auto
import org.meshtastic.core.resources.fwplus_opportunistic_auto_summary
import org.meshtastic.core.resources.fwplus_opportunistic_base_delay
import org.meshtastic.core.resources.fwplus_opportunistic_cancel_on_first_hear
import org.meshtastic.core.resources.fwplus_opportunistic_cancel_on_first_hear_summary
import org.meshtastic.core.resources.fwplus_opportunistic_enabled
import org.meshtastic.core.resources.fwplus_opportunistic_enabled_summary
import org.meshtastic.core.resources.fwplus_opportunistic_flooding
import org.meshtastic.core.resources.fwplus_opportunistic_flooding_summary
import org.meshtastic.core.resources.fwplus_opportunistic_hop_delay
import org.meshtastic.core.resources.fwplus_opportunistic_jitter
import org.meshtastic.core.resources.fwplus_opportunistic_snr_gain
import org.meshtastic.core.resources.fwplus_polite_duty_cycle_limit
import org.meshtastic.core.resources.fwplus_polite_duty_cycle_limit_summary
import org.meshtastic.core.resources.fwplus_position_duplicate_window
import org.meshtastic.core.resources.fwplus_position_limiter
import org.meshtastic.core.resources.fwplus_position_limiter_enabled
import org.meshtastic.core.resources.fwplus_position_limiter_enabled_summary
import org.meshtastic.core.resources.fwplus_position_limiter_summary
import org.meshtastic.core.resources.fwplus_private_mqtt
import org.meshtastic.core.resources.fwplus_private_mqtt_summary
import org.meshtastic.core.resources.fwplus_radio_power
import org.meshtastic.core.resources.fwplus_sniffer_enabled
import org.meshtastic.core.resources.fwplus_sniffer_enabled_summary
import org.meshtastic.core.resources.fwplus_status_emoji
import org.meshtastic.core.resources.fwplus_status_text
import org.meshtastic.core.resources.fwplus_status_text_summary
import org.meshtastic.core.resources.fwplus_telemetry_limiter
import org.meshtastic.core.resources.fwplus_telemetry_limiter_enabled
import org.meshtastic.core.resources.fwplus_telemetry_limiter_enabled_summary
import org.meshtastic.core.resources.fwplus_telemetry_limiter_summary
import org.meshtastic.core.resources.fwplus_telemetry_packets_per_minute
import org.meshtastic.core.resources.fwplus_tx_util_limit
import org.meshtastic.core.resources.fwplus_tx_util_limit_summary
import org.meshtastic.core.resources.fwplus_value_dbm
import org.meshtastic.core.resources.fwplus_value_minutes
import org.meshtastic.core.resources.fwplus_value_ms
import org.meshtastic.core.resources.fwplus_value_ms_per_db
import org.meshtastic.core.resources.fwplus_value_percent
import org.meshtastic.core.resources.fwplus_value_seconds
import org.meshtastic.core.resources.fwplus_wifi_power
import org.meshtastic.core.resources.fwplus_wifi_power_summary
import org.meshtastic.core.resources.fwplus_zero_hop
import org.meshtastic.core.resources.fwplus_zero_hop_direct_only
import org.meshtastic.core.resources.fwplus_zero_hop_direct_only_summary
import org.meshtastic.core.resources.fwplus_zero_hop_enabled
import org.meshtastic.core.resources.fwplus_zero_hop_enabled_summary
import org.meshtastic.core.resources.fwplus_zero_hop_max_chutil
import org.meshtastic.core.resources.fwplus_zero_hop_summary
import org.meshtastic.core.ui.component.EditTextPreference
import org.meshtastic.core.ui.component.SliderPreference
import org.meshtastic.core.ui.component.SwitchPreference
import org.meshtastic.core.ui.component.TitledCard
import org.meshtastic.core.ui.icon.ExpandLess
import org.meshtastic.core.ui.icon.ExpandMore
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.Warning
import org.meshtastic.feature.settings.radio.RadioConfigViewModel
import org.meshtastic.feature.settings.radio.RebootBehavior
import org.meshtastic.fwplus.proto.BroadcastAssistConfig
import org.meshtastic.fwplus.proto.NodeModAdminConfig
import org.meshtastic.fwplus.proto.NodeModConfig
import org.meshtastic.proto.Config
import org.meshtastic.proto.DeviceMetadata
import kotlin.math.ceil

// FW+ fields have no schema labels, so these screens carry no search field anchors; search finds the screens by title.
private val noSearchFields = emptyList<String>()

// Byte limits from the firmware's nanopb options (max_size includes the terminator).
private const val STATUS_TEXT_MAX_BYTES = 199
private const val STATUS_EMOJI_MAX_BYTES = 3
private const val AUTO_RESPONDER_MAX_BYTES = 59

// --- FW+ Node text status (ModuleConfig.node_mod) ----------------------------------------------------------

@Composable
fun FwPlusNodeStatusScreen(viewModel: RadioConfigViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.radioConfigState.collectAsStateWithLifecycle()
    val formState = rememberConfigState(initialValue = state.moduleConfig.nodeMod ?: NodeModConfig())
    val focusManager = LocalFocusManager.current

    RadioConfigScreenList(
        modifier = modifier,
        rebootBehavior = RebootBehavior.NEVER,
        title = stringResource(Res.string.fwplus_node_status),
        onBack = onBack,
        configState = formState,
        enabled = state.connected,
        responseState = state.responseState,
        showConnectPrompt = state.connectPromptVisible,
        onDismissPacketResponse = viewModel::clearPacketResponse,
        onSave = { viewModel.setModuleConfig(fwPlusModuleConfig(it)) },
    ) {
        fieldItem(noSearchFields) {
            TitledCard(title = stringResource(Res.string.fwplus_node_status)) {
                EditTextPreference(
                    title = stringResource(Res.string.fwplus_status_text),
                    summary = stringResource(Res.string.fwplus_status_text_summary),
                    value = formState.value.text_status,
                    maxSize = STATUS_TEXT_MAX_BYTES,
                    enabled = state.connected,
                    isError = false,
                    keyboardOptions = KeyboardOptions.Default,
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    onValueChanged = { formState.value = formState.value.copy(text_status = it) },
                )
                HorizontalDivider()
                EditTextPreference(
                    title = stringResource(Res.string.fwplus_status_emoji),
                    value = formState.value.emoji,
                    maxSize = STATUS_EMOJI_MAX_BYTES,
                    enabled = state.connected,
                    isError = false,
                    keyboardOptions = KeyboardOptions.Default,
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    onValueChanged = { formState.value = formState.value.copy(emoji = it) },
                )
            }
        }
    }
}

// --- FW+ Broadcast Assist (ModuleConfig.broadcast_assist) --------------------------------------------------

@Composable
fun FwPlusBroadcastAssistScreen(viewModel: RadioConfigViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.radioConfigState.collectAsStateWithLifecycle()
    val formState = rememberConfigState(initialValue = state.moduleConfig.broadcastAssist ?: BroadcastAssistConfig())
    val enabled = state.connected

    RadioConfigScreenList(
        modifier = modifier,
        rebootBehavior = RebootBehavior.MAY_RESTART,
        title = stringResource(Res.string.fwplus_broadcast_assist),
        onBack = onBack,
        configState = formState,
        enabled = enabled,
        responseState = state.responseState,
        showConnectPrompt = state.connectPromptVisible,
        onDismissPacketResponse = viewModel::clearPacketResponse,
        onSave = { viewModel.setModuleConfig(fwPlusModuleConfig(it)) },
    ) {
        fieldItem(noSearchFields) { BroadcastAssistCard(formState, enabled) }
    }
}

@Composable
private fun BroadcastAssistCard(formState: ConfigState<BroadcastAssistConfig>, enabled: Boolean) {
    val value = formState.value
    TitledCard(title = stringResource(Res.string.fwplus_ba_config)) {
        FwPlusSwitch(Res.string.fwplus_ba_enabled, Res.string.fwplus_ba_ports_note, value.enabled, enabled) {
            formState.value = value.copy(enabled = it)
        }
        HorizontalDivider()
        FwPlusNumber(
            Res.string.fwplus_ba_degree_threshold,
            Res.string.fwplus_ba_degree_threshold_summary,
            value.degree_threshold,
            enabled,
        ) {
            formState.value = value.copy(degree_threshold = it)
        }
        HorizontalDivider()
        FwPlusNumber(
            Res.string.fwplus_ba_dup_threshold,
            Res.string.fwplus_ba_dup_threshold_summary,
            value.dup_threshold,
            enabled,
        ) {
            formState.value = value.copy(dup_threshold = it)
        }
        HorizontalDivider()
        FwPlusNumber(
            Res.string.fwplus_ba_window_ms,
            Res.string.fwplus_ba_window_ms_summary,
            value.window_ms,
            enabled,
        ) {
            formState.value = value.copy(window_ms = it)
        }
        HorizontalDivider()
        FwPlusNumber(
            Res.string.fwplus_ba_max_extra_hops,
            Res.string.fwplus_ba_max_extra_hops_summary,
            value.max_extra_hops,
            enabled,
        ) {
            formState.value = value.copy(max_extra_hops = it)
        }
        HorizontalDivider()
        FwPlusNumber(
            Res.string.fwplus_ba_jitter_ms,
            Res.string.fwplus_ba_jitter_ms_summary,
            value.jitter_ms,
            enabled,
        ) {
            formState.value = value.copy(jitter_ms = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_ba_airtime_guard,
            Res.string.fwplus_ba_airtime_guard_summary,
            value.airtime_guard,
            enabled,
        ) {
            formState.value = value.copy(airtime_guard = it)
        }
    }
}

// --- FW+ Configuration (ModuleConfig.node_mod_admin) -------------------------------------------------------

@Composable
fun FwPlusConfigScreen(viewModel: RadioConfigViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.radioConfigState.collectAsStateWithLifecycle()
    val formState = rememberConfigState(initialValue = state.moduleConfig.nodeModAdmin ?: NodeModAdminConfig())
    val enabled = state.connected

    RadioConfigScreenList(
        modifier = modifier,
        rebootBehavior = RebootBehavior.MAY_RESTART,
        title = stringResource(Res.string.fwplus_configuration),
        onBack = onBack,
        configState = formState,
        enabled = enabled,
        responseState = state.responseState,
        showConnectPrompt = state.connectPromptVisible,
        onDismissPacketResponse = viewModel::clearPacketResponse,
        onSave = { viewModel.setModuleConfig(fwPlusModuleConfig(it)) },
    ) {
        // Copies go out through the IP stack's UDP handler (Wi-Fi or Ethernet); the nRF52 Bluetooth bridge has none.
        val hasIpNetwork = state.metadata?.let { it.hasWifi || it.hasEthernet } ?: true
        // Only Hydra builds feed the RX copy collector, and the board is known only for the directly connected node.
        // A switch left on elsewhere still shows, so it can be turned off.
        val isHydra = state.pioEnv?.startsWith("hydra", ignoreCase = true) == true
        val showHydraRxCopy = (isHydra && hasIpNetwork) || formState.value.hydra_udp_rx_copy_enabled
        fieldItem(noSearchFields) { FwPlusGeneralCard(formState, enabled, showHydraRxCopy) }
        fieldItem(noSearchFields) { FwPlusAirtimeCard(formState, enabled) }
        fieldItem(noSearchFields) { FwPlusTelemetryLimiterCard(formState, enabled) }
        fieldItem(noSearchFields) { FwPlusPositionLimiterCard(formState, enabled) }
        fieldItem(noSearchFields) { FwPlusOpportunisticCard(formState, enabled) }
        fieldItem(noSearchFields) { FwPlusZeroHopCard(formState, enabled) }
        fieldItem(noSearchFields) { FwPlusFloodGuardCard(formState, enabled) }
    }
}

@Composable
private fun FwPlusGeneralCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean, showHydraRxCopy: Boolean) {
    val value = formState.value
    TitledCard(title = stringResource(Res.string.fwplus_general)) {
        FwPlusSwitch(
            Res.string.fwplus_sniffer_enabled,
            Res.string.fwplus_sniffer_enabled_summary,
            value.sniffer_enabled,
            enabled,
        ) {
            formState.value = value.copy(sniffer_enabled = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_private_mqtt,
            Res.string.fwplus_private_mqtt_summary,
            value.do_not_send_prv_over_mqtt,
            enabled,
        ) {
            formState.value = value.copy(do_not_send_prv_over_mqtt = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_local_stats,
            Res.string.fwplus_local_stats_summary,
            value.local_stats_over_mesh_enabled,
            enabled,
        ) {
            formState.value = value.copy(local_stats_over_mesh_enabled = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_local_stats_extended,
            Res.string.fwplus_local_stats_extended_summary,
            value.local_stats_extended_over_mesh_enabled,
            enabled,
        ) {
            formState.value = value.copy(local_stats_extended_over_mesh_enabled = it)
        }
        if (showHydraRxCopy) {
            HorizontalDivider()
            FwPlusSwitch(
                Res.string.fwplus_hydra_udp_rx_copy,
                Res.string.fwplus_hydra_udp_rx_copy_summary,
                value.hydra_udp_rx_copy_enabled,
                enabled,
            ) {
                formState.value = value.copy(hydra_udp_rx_copy_enabled = it)
            }
        }
        HorizontalDivider()
        FwPlusMessageHandlingRows(formState, enabled)
    }
}

/** Auto responder and auto redirect: what the node does with direct messages on its own. */
@Composable
private fun FwPlusMessageHandlingRows(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val focusManager = LocalFocusManager.current
    val value = formState.value
    Column {
        FwPlusSwitch(
            Res.string.fwplus_auto_responder_enabled,
            Res.string.fwplus_auto_responder_enabled_summary,
            value.auto_responder_enabled,
            enabled,
        ) {
            formState.value = value.copy(auto_responder_enabled = it)
        }
        EditTextPreference(
            title = stringResource(Res.string.fwplus_auto_responder_text),
            value = value.auto_responder_text,
            maxSize = AUTO_RESPONDER_MAX_BYTES,
            enabled = enabled && value.auto_responder_enabled,
            isError = false,
            keyboardOptions = KeyboardOptions.Default,
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            onValueChanged = { formState.value = formState.value.copy(auto_responder_text = it) },
        )
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_auto_redirect,
            Res.string.fwplus_auto_redirect_summary,
            value.auto_redirect_messages,
            enabled,
        ) {
            formState.value = value.copy(auto_redirect_messages = it)
        }
        RedirectTargetField(
            nodeNum = value.auto_redirect_target_node_id,
            enabled = enabled && value.auto_redirect_messages,
            onNodeNum = { formState.value = formState.value.copy(auto_redirect_target_node_id = it) },
        )
    }
}

/** Edits a node number as `!abcdef12`, the way node IDs are shown everywhere else. */
@Suppress("UnnecessaryLaunchedEffect") // must run only when nodeNum changes, not on every recomposition
@Composable
private fun RedirectTargetField(nodeNum: Int, enabled: Boolean, onNodeNum: (Int) -> Unit) {
    val focusManager = LocalFocusManager.current
    // The text is the user's while they type. Keyed on nodeNum it was rebuilt from every valid keystroke ("!a" stored
    // 0xa and came back as "!0000000a"), so the old value seemed to keep overwriting the input. It only follows
    // nodeNum when that changes from elsewhere (the config arriving from the node) to a node the text does not name.
    var text by remember { mutableStateOf(formatNodeId(nodeNum)) }
    LaunchedEffect(nodeNum) { if (parseNodeId(text) != nodeNum) text = formatNodeId(nodeNum) }
    EditTextPreference(
        title = stringResource(Res.string.fwplus_auto_redirect_target),
        value = text,
        enabled = enabled,
        isError = parseNodeId(text) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        onValueChanged = { input ->
            text = input
            parseNodeId(input)?.let(onNodeNum)
        },
        // Tidied into the usual "!abcdef12" form once the user leaves the field with a valid ID.
        onFocusChanged = { state -> if (!state.isFocused) parseNodeId(text)?.let { text = formatNodeId(it) } },
    )
}

internal fun formatNodeId(nodeNum: Int): String = "!" + nodeNum.toUInt().toString(16).padStart(8, '0')

/** Parses `!abcdef12` or `abcdef12` into a node number; null when it is not 1-8 hex digits. */
internal fun parseNodeId(text: String): Int? {
    val hex = text.trim().removePrefix("!")
    if (hex.isEmpty() || hex.length > 8) return null
    return hex.toUIntOrNull(16)?.toInt()
}

@Composable
private fun FwPlusAirtimeCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    // Collapsed by default: these allowances are for experiments only and can break the legal duty cycle.
    var expanded by remember { mutableStateOf(false) }
    TitledCard(title = stringResource(Res.string.fwplus_airtime_limits)) {
        Row(
            modifier =
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                MeshtasticIcons.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Text(
                stringResource(Res.string.fwplus_airtime_experimental),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            Icon(
                if (expanded) MeshtasticIcons.ExpandLess else MeshtasticIcons.ExpandMore,
                contentDescription =
                stringResource(if (expanded) Res.string.fwplus_airtime_hide else Res.string.fwplus_airtime_show),
            )
        }
        if (expanded) FwPlusAirtimeFields(formState, enabled)
    }
}

// Stock gates the extra allowances add to (firmware airtime.h); beyond these the allowance changes nothing.
private const val FULL_AIRTIME_PERCENT = 100
private const val STOCK_CHUTIL_LIMIT_PERCENT = 40
private const val STOCK_POLITE_SHARE_PERCENT = 50

/**
 * The largest TX allowance that still changes anything: the region's duty cycle plus the allowance reaches 100% of the
 * hour there. Null when the region has no duty cycle (100%), where the node skips the TX and polite gates, and 100 when
 * the node did not report its region limit.
 */
internal fun maxUsefulTxUtilAllowance(regionDutyCycle: Float): Int? = when {
    regionDutyCycle <= 0f -> FULL_AIRTIME_PERCENT
    regionDutyCycle >= FULL_AIRTIME_PERCENT -> null
    else -> ceil(FULL_AIRTIME_PERCENT - regionDutyCycle).toInt()
}

@Composable
private fun FwPlusAirtimeFields(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    val maxTxUtil = maxUsefulTxUtilAllowance(value.current_tx_util_limit)
    Column {
        HorizontalDivider()
        FwPlusDescription(stringResource(Res.string.fwplus_airtime_intro))
        if (value.current_tx_util_limit > 0f) {
            val limit = NumberFormatter.format(value.current_tx_util_limit, 1)
            FwPlusDescription(stringResource(Res.string.fwplus_current_limits, limit))
        }
        if (maxTxUtil == null) {
            FwPlusDescription(stringResource(Res.string.fwplus_airtime_no_duty_cycle))
        } else {
            FwPlusTxUtilFields(formState, enabled, maxTxUtil)
        }
        HorizontalDivider()
        val maxChUtil = FULL_AIRTIME_PERCENT - STOCK_CHUTIL_LIMIT_PERCENT
        FwPlusRangeSlider(
            Res.string.fwplus_chutil_limit,
            value.additional_chutil.coerceAtMost(maxChUtil),
            0..maxChUtil,
            1,
            Res.string.fwplus_value_percent,
            enabled,
        ) {
            formState.value = value.copy(additional_chutil = it)
        }
        FwPlusDescription(stringResource(Res.string.fwplus_chutil_limit_summary))
    }
}

@Composable
private fun FwPlusTxUtilFields(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean, maxTxUtil: Int) {
    val value = formState.value
    Column {
        FwPlusRangeSlider(
            Res.string.fwplus_tx_util_limit,
            value.additional_txutil.toInt().coerceAtMost(maxTxUtil),
            0..maxTxUtil,
            1,
            Res.string.fwplus_value_percent,
            enabled,
        ) {
            formState.value = value.copy(additional_txutil = it.toFloat())
        }
        FwPlusDescription(stringResource(Res.string.fwplus_tx_util_limit_summary))
        HorizontalDivider()
        val maxPolite = FULL_AIRTIME_PERCENT - STOCK_POLITE_SHARE_PERCENT
        FwPlusRangeSlider(
            Res.string.fwplus_polite_duty_cycle_limit,
            value.additional_polite_duty_cycle_percent.coerceAtMost(maxPolite),
            0..maxPolite,
            1,
            Res.string.fwplus_value_percent,
            enabled,
        ) {
            formState.value = value.copy(additional_polite_duty_cycle_percent = it)
        }
        FwPlusDescription(stringResource(Res.string.fwplus_polite_duty_cycle_limit_summary))
    }
}

@Composable
private fun FwPlusTelemetryLimiterCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    TitledCard(title = stringResource(Res.string.fwplus_telemetry_limiter)) {
        FwPlusDescription(stringResource(Res.string.fwplus_telemetry_limiter_summary))
        FwPlusSwitch(
            Res.string.fwplus_telemetry_limiter_enabled,
            Res.string.fwplus_telemetry_limiter_enabled_summary,
            value.telemetry_limiter_enabled,
            enabled,
        ) {
            formState.value = value.copy(telemetry_limiter_enabled = it)
        }
        FwPlusRangeSlider(
            Res.string.fwplus_telemetry_packets_per_minute,
            value.telemetry_limiter_packets_per_minute,
            1..120,
            1,
            null,
            enabled && value.telemetry_limiter_enabled,
        ) {
            formState.value = value.copy(telemetry_limiter_packets_per_minute = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_auto_chanutil_limiter,
            Res.string.fwplus_auto_chanutil_limiter_summary,
            value.telemetry_limiter_auto_chanutil_enabled,
            enabled,
        ) {
            formState.value = value.copy(telemetry_limiter_auto_chanutil_enabled = it)
        }
        FwPlusRangeSlider(
            Res.string.fwplus_auto_chanutil_threshold,
            value.telemetry_limiter_auto_chanutil_threshold,
            1..100,
            1,
            Res.string.fwplus_value_percent,
            enabled && value.telemetry_limiter_auto_chanutil_enabled,
        ) {
            formState.value = value.copy(telemetry_limiter_auto_chanutil_threshold = it)
        }
    }
}

@Composable
private fun FwPlusPositionLimiterCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    TitledCard(title = stringResource(Res.string.fwplus_position_limiter)) {
        FwPlusDescription(stringResource(Res.string.fwplus_position_limiter_summary))
        FwPlusSwitch(
            Res.string.fwplus_position_limiter_enabled,
            Res.string.fwplus_position_limiter_enabled_summary,
            value.position_limiter_enabled,
            enabled,
        ) {
            formState.value = value.copy(position_limiter_enabled = it)
        }
        FwPlusRangeSlider(
            Res.string.fwplus_position_duplicate_window,
            value.position_limiter_time_minutes_threshold,
            1..120,
            1,
            Res.string.fwplus_value_minutes,
            enabled && value.position_limiter_enabled,
        ) {
            formState.value = value.copy(position_limiter_time_minutes_threshold = it)
        }
    }
}

@Composable
private fun FwPlusOpportunisticCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    val manual = enabled && value.opportunistic_flooding_enabled && !value.opportunistic_auto
    TitledCard(title = stringResource(Res.string.fwplus_opportunistic_flooding)) {
        FwPlusDescription(stringResource(Res.string.fwplus_opportunistic_flooding_summary))
        FwPlusSwitch(
            Res.string.fwplus_opportunistic_enabled,
            Res.string.fwplus_opportunistic_enabled_summary,
            value.opportunistic_flooding_enabled,
            enabled,
        ) {
            formState.value = value.copy(opportunistic_flooding_enabled = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_opportunistic_auto,
            Res.string.fwplus_opportunistic_auto_summary,
            value.opportunistic_auto,
            enabled && value.opportunistic_flooding_enabled,
        ) {
            formState.value = value.copy(opportunistic_auto = it)
        }
        HorizontalDivider()
        OpportunisticDelaySliders(formState, enabled = manual)
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_opportunistic_cancel_on_first_hear,
            Res.string.fwplus_opportunistic_cancel_on_first_hear_summary,
            value.opportunistic_cancel_on_first_hear,
            enabled && value.opportunistic_flooding_enabled,
        ) {
            formState.value = value.copy(opportunistic_cancel_on_first_hear = it)
        }
    }
}

/** Default hop-saving ChUtil ceiling of the firmware, used when the field is 0. */
private const val ZERO_HOP_DEFAULT_CHUTIL = 25

/** FW+ 1374: routers relaying routers keep the hop limit (Router::shouldDecrementHopLimit), with a ChUtil brake. */
@Composable
private fun FwPlusZeroHopCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    val active = enabled && value.zero_hop_routers
    TitledCard(title = stringResource(Res.string.fwplus_zero_hop)) {
        FwPlusDescription(stringResource(Res.string.fwplus_zero_hop_summary))
        FwPlusSwitch(
            Res.string.fwplus_zero_hop_enabled,
            Res.string.fwplus_zero_hop_enabled_summary,
            value.zero_hop_routers,
            enabled,
        ) {
            formState.value = value.copy(zero_hop_routers = it)
        }
        HorizontalDivider()
        FwPlusRangeSlider(
            Res.string.fwplus_zero_hop_max_chutil,
            value.zero_hop_max_chutil.takeIf { it > 0 } ?: ZERO_HOP_DEFAULT_CHUTIL,
            1..100,
            1,
            Res.string.fwplus_value_percent,
            active,
        ) {
            formState.value = value.copy(zero_hop_max_chutil = it)
        }
        HorizontalDivider()
        FwPlusSwitch(
            Res.string.fwplus_zero_hop_direct_only,
            Res.string.fwplus_zero_hop_direct_only_summary,
            value.zero_hop_direct_only,
            active,
        ) {
            formState.value = value.copy(zero_hop_direct_only = it)
        }
    }
}

/**
 * FW+ 1377 flood guard (FloodGuard.cpp): a node over a per-window limit is ignored for a penalty time. The switch is
 * the negative field flood_guard_disabled, so the guard is on for nodes that never saved this screen; 0 in a number
 * field means the firmware default, which the sliders show.
 */
@Composable
private fun FwPlusFloodGuardCard(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    val active = enabled && !value.flood_guard_disabled
    TitledCard(title = stringResource(Res.string.fwplus_flood_guard)) {
        FwPlusDescription(stringResource(Res.string.fwplus_flood_guard_summary))
        FwPlusSwitch(
            Res.string.fwplus_flood_guard_enabled,
            Res.string.fwplus_flood_guard_enabled_summary,
            !value.flood_guard_disabled,
            enabled,
        ) {
            formState.value = value.copy(flood_guard_disabled = !it)
        }
        HorizontalDivider()
        FwPlusRangeSlider(
            Res.string.fwplus_flood_guard_window,
            value.flood_guard_window_secs.takeIf { it > 0 } ?: FLOOD_GUARD_DEFAULT_WINDOW_SECS,
            FLOOD_GUARD_WINDOW_RANGE,
            FLOOD_GUARD_WINDOW_STEP,
            Res.string.fwplus_value_seconds,
            active,
        ) {
            formState.value = value.copy(flood_guard_window_secs = it)
        }
        HorizontalDivider()
        FwPlusRangeSlider(
            Res.string.fwplus_flood_guard_text_limit,
            value.flood_guard_text_limit.takeIf { it > 0 } ?: FLOOD_GUARD_DEFAULT_TEXT_LIMIT,
            FLOOD_GUARD_LIMIT_RANGE,
            1,
            null,
            active,
        ) {
            formState.value = value.copy(flood_guard_text_limit = it)
        }
        HorizontalDivider()
        FwPlusRangeSlider(
            Res.string.fwplus_flood_guard_routing_limit,
            value.flood_guard_routing_limit.takeIf { it > 0 } ?: FLOOD_GUARD_DEFAULT_ROUTING_LIMIT,
            FLOOD_GUARD_LIMIT_RANGE,
            1,
            null,
            active,
        ) {
            formState.value = value.copy(flood_guard_routing_limit = it)
        }
        HorizontalDivider()
        FwPlusRangeSlider(
            Res.string.fwplus_flood_guard_other_limit,
            value.flood_guard_other_limit.takeIf { it > 0 } ?: FLOOD_GUARD_DEFAULT_OTHER_LIMIT,
            FLOOD_GUARD_LIMIT_RANGE,
            1,
            null,
            active,
        ) {
            formState.value = value.copy(flood_guard_other_limit = it)
        }
        HorizontalDivider()
        FwPlusRangeSlider(
            Res.string.fwplus_flood_guard_penalty,
            value.flood_guard_penalty_mins.takeIf { it > 0 } ?: FLOOD_GUARD_DEFAULT_PENALTY_MINS,
            FLOOD_GUARD_PENALTY_RANGE,
            1,
            Res.string.fwplus_value_minutes,
            active,
        ) {
            formState.value = value.copy(flood_guard_penalty_mins = it)
        }
    }
}

// Firmware defaults and slider ranges for the flood guard (FloodGuard.h).
private const val FLOOD_GUARD_DEFAULT_WINDOW_SECS = 60
private const val FLOOD_GUARD_DEFAULT_TEXT_LIMIT = 20
private const val FLOOD_GUARD_DEFAULT_ROUTING_LIMIT = 10
private const val FLOOD_GUARD_DEFAULT_OTHER_LIMIT = 12
private const val FLOOD_GUARD_DEFAULT_PENALTY_MINS = 5
private const val FLOOD_GUARD_WINDOW_STEP = 15
private val FLOOD_GUARD_WINDOW_RANGE = 15..300
private val FLOOD_GUARD_LIMIT_RANGE = 2..100
private val FLOOD_GUARD_PENALTY_RANGE = 1..60

/** The manual delay terms; the firmware ignores them while automatic tuning is on. */
@Composable
private fun OpportunisticDelaySliders(formState: ConfigState<NodeModAdminConfig>, enabled: Boolean) {
    val value = formState.value
    FwPlusRangeSlider(
        Res.string.fwplus_opportunistic_base_delay,
        value.opportunistic_base_delay_ms,
        0..500,
        10,
        Res.string.fwplus_value_ms,
        enabled,
    ) {
        formState.value = value.copy(opportunistic_base_delay_ms = it)
    }
    FwPlusRangeSlider(
        Res.string.fwplus_opportunistic_hop_delay,
        value.opportunistic_hop_delay_ms,
        0..200,
        5,
        Res.string.fwplus_value_ms,
        enabled,
    ) {
        formState.value = value.copy(opportunistic_hop_delay_ms = it)
    }
    FwPlusRangeSlider(
        Res.string.fwplus_opportunistic_snr_gain,
        value.opportunistic_snr_gain_ms,
        0..20,
        1,
        Res.string.fwplus_value_ms_per_db,
        enabled,
    ) {
        formState.value = value.copy(opportunistic_snr_gain_ms = it)
    }
    FwPlusRangeSlider(
        Res.string.fwplus_opportunistic_jitter,
        value.opportunistic_jitter_ms,
        0..200,
        5,
        Res.string.fwplus_value_ms,
        enabled,
    ) {
        formState.value = value.copy(opportunistic_jitter_ms = it)
    }
}

// --- FW+ radio power (LoRaConfig.wifi_power / bt_power), shown on the LoRa screen ---------------------------

private val WIFI_POWER_DBM = 2..21
private val BT_POWER_DBM = -12..9

/**
 * Whether the node applies [FwPlusRadioPowerCard]: the firmware sets Wi-Fi and Bluetooth TX power on ESP32 only (nRF52
 * and RP2040 ignore both fields). A board missing from the hardware catalog (FW+ private builds) falls back to its
 * Wi-Fi capability, which among FW+ boards only the ESP32 ones have.
 */
internal fun hasFwPlusRadioPower(isEsp32Hardware: Boolean?, metadata: DeviceMetadata?): Boolean =
    isEsp32Hardware ?: (metadata?.hasWifi == true)

/** Wi-Fi and Bluetooth TX power of FW+ nodes. 0 stands for the firmware default in both fields. */
@Composable
internal fun FwPlusRadioPowerCard(formState: ConfigState<Config.LoRaConfig>, enabled: Boolean) {
    val lora = formState.value
    val default = stringResource(Res.string.fwplus_default)
    val wifiItems = listOf(0 to default) + WIFI_POWER_DBM.map { it to stringResource(Res.string.fwplus_value_dbm, it) }
    val btItems = BT_POWER_DBM.map { dbm ->
        dbm to if (dbm == 0) default else stringResource(Res.string.fwplus_value_dbm, dbm)
    }
    TitledCard(title = stringResource(Res.string.fwplus_radio_power)) {
        SliderPreference(
            title = stringResource(Res.string.fwplus_wifi_power),
            summary = stringResource(Res.string.fwplus_wifi_power_summary),
            enabled = enabled,
            items = wifiItems,
            selectedValue = lora.fwPlusWifiPowerDbm,
            onValueChange = { formState.value = lora.withFwPlusRadioPower(it, lora.fwPlusBtPowerDbm) },
        )
        HorizontalDivider()
        SliderPreference(
            title = stringResource(Res.string.fwplus_bt_power),
            summary = stringResource(Res.string.fwplus_bt_power_summary),
            enabled = enabled,
            items = btItems,
            selectedValue = lora.fwPlusBtPowerDbm,
            onValueChange = { formState.value = lora.withFwPlusRadioPower(lora.fwPlusWifiPowerDbm, it) },
        )
    }
}

// --- Shared rows -------------------------------------------------------------------------------------------

@Composable
private fun FwPlusSwitch(
    title: StringResource,
    summary: StringResource?,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    SwitchPreference(
        title = stringResource(title),
        summary = summary?.let { stringResource(it) }.orEmpty(),
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
        containerColor = CardDefaults.cardColors().containerColor,
    )
}

@Composable
private fun FwPlusNumber(
    title: StringResource,
    summary: StringResource?,
    value: Int,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    EditTextPreference(
        title = stringResource(title),
        summary = summary?.let { stringResource(it) },
        value = value,
        enabled = enabled,
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        onValueChanged = onValueChange,
    )
}

/**
 * A slider over [range] in steps of [step]. A stored value off the step grid (set by another client) is kept as an
 * extra stop, so opening and saving the screen never rewrites it.
 */
@Composable
private fun FwPlusRangeSlider(
    title: StringResource,
    value: Int,
    range: IntRange,
    step: Int,
    unit: StringResource?,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
) {
    val stops = (range step step).toList().let { grid -> if (value in grid) grid else (grid + value).sorted() }
    val items = mutableListOf<Pair<Int, String>>()
    for (stop in stops) {
        items += stop to (if (unit != null) stringResource(unit, stop) else stop.toString())
    }
    SliderPreference(
        title = stringResource(title),
        enabled = enabled,
        items = items,
        selectedValue = value,
        onValueChange = onValueChange,
    )
}

@Composable
private fun FwPlusDescription(text: String) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
    )
}
