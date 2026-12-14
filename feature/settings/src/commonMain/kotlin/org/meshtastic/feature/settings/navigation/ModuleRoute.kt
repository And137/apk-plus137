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
package org.meshtastic.feature.settings.navigation

import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.meshtastic.core.fwplus.FwPlusModuleConfigType
import org.meshtastic.core.fwplus.hasNodeMod
import org.meshtastic.core.model.Capabilities
import org.meshtastic.core.model.FW_PLUS_MANUAL_ROUTES_MIN_VERSION
import org.meshtastic.core.model.excludes
import org.meshtastic.core.model.fwPlusVersionOf
import org.meshtastic.core.navigation.Route
import org.meshtastic.core.navigation.SettingsRoute
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.ambient_lighting
import org.meshtastic.core.resources.audio
import org.meshtastic.core.resources.canned_message
import org.meshtastic.core.resources.detection_sensor
import org.meshtastic.core.resources.external_notification
import org.meshtastic.core.resources.fwplus_broadcast_assist
import org.meshtastic.core.resources.fwplus_configuration
import org.meshtastic.core.resources.fwplus_favorites_ignored
import org.meshtastic.core.resources.fwplus_manual_routes
import org.meshtastic.core.resources.fwplus_node_status
import org.meshtastic.core.resources.ic_admin_panel_settings
import org.meshtastic.core.resources.ic_alt_route
import org.meshtastic.core.resources.ic_cell_tower
import org.meshtastic.core.resources.ic_cloud
import org.meshtastic.core.resources.ic_data_usage
import org.meshtastic.core.resources.ic_edit
import org.meshtastic.core.resources.ic_group
import org.meshtastic.core.resources.ic_light_mode
import org.meshtastic.core.resources.ic_message
import org.meshtastic.core.resources.ic_notifications
import org.meshtastic.core.resources.ic_perm_scan_wifi
import org.meshtastic.core.resources.ic_sensors
import org.meshtastic.core.resources.ic_settings_remote
import org.meshtastic.core.resources.ic_speed
import org.meshtastic.core.resources.ic_star
import org.meshtastic.core.resources.ic_terminal
import org.meshtastic.core.resources.ic_usb
import org.meshtastic.core.resources.ic_volume_up
import org.meshtastic.core.resources.mesh_beacon
import org.meshtastic.core.resources.mqtt
import org.meshtastic.core.resources.neighbor_info
import org.meshtastic.core.resources.paxcounter
import org.meshtastic.core.resources.range_test
import org.meshtastic.core.resources.remote_hardware
import org.meshtastic.core.resources.serial
import org.meshtastic.core.resources.store_forward
import org.meshtastic.core.resources.tak
import org.meshtastic.core.resources.telemetry
import org.meshtastic.proto.AdminMessage
import org.meshtastic.proto.Config
import org.meshtastic.proto.DeviceMetadata
import org.meshtastic.proto.ExcludedModules

enum class ModuleRoute(
    val title: StringResource,
    val route: Route,
    val icon: DrawableResource? = null,
    val type: Int = 0,
    val isSupported: (Capabilities) -> Boolean = { true },
    val isApplicable: (Config.DeviceConfig.Role?) -> Boolean = { true },
    val hasReadFanOut: Boolean = false,
    /** Offered only to nodes running FW+ firmware, which report `DeviceMetadata.hasNodemod`. */
    val requiresFwPlus: Boolean = false,
    /**
     * The first FW+ build with this module; offered only when the node's firmware version shows that build or newer.
     */
    val minFwPlusVersion: Int? = null,
) {
    MQTT(Res.string.mqtt, SettingsRoute.MQTT, Res.drawable.ic_cloud, AdminMessage.ModuleConfigType.MQTT_CONFIG.value),
    SERIAL(
        Res.string.serial,
        SettingsRoute.Serial,
        Res.drawable.ic_usb,
        AdminMessage.ModuleConfigType.SERIAL_CONFIG.value,
    ),
    EXT_NOTIFICATION(
        Res.string.external_notification,
        SettingsRoute.ExtNotification,
        Res.drawable.ic_notifications,
        AdminMessage.ModuleConfigType.EXTNOTIF_CONFIG.value,
        hasReadFanOut = true,
    ),
    STORE_FORWARD(
        Res.string.store_forward,
        SettingsRoute.StoreForward,
        Res.drawable.ic_terminal,
        AdminMessage.ModuleConfigType.STOREFORWARD_CONFIG.value,
    ),
    RANGE_TEST(
        Res.string.range_test,
        SettingsRoute.RangeTest,
        Res.drawable.ic_speed,
        AdminMessage.ModuleConfigType.RANGETEST_CONFIG.value,
    ),
    TELEMETRY(
        Res.string.telemetry,
        SettingsRoute.Telemetry,
        Res.drawable.ic_data_usage,
        AdminMessage.ModuleConfigType.TELEMETRY_CONFIG.value,
    ),
    CANNED_MESSAGE(
        Res.string.canned_message,
        SettingsRoute.CannedMessage,
        Res.drawable.ic_message,
        AdminMessage.ModuleConfigType.CANNEDMSG_CONFIG.value,
        hasReadFanOut = true,
    ),
    AUDIO(
        Res.string.audio,
        SettingsRoute.Audio,
        Res.drawable.ic_volume_up,
        AdminMessage.ModuleConfigType.AUDIO_CONFIG.value,
    ),
    REMOTE_HARDWARE(
        Res.string.remote_hardware,
        SettingsRoute.RemoteHardware,
        Res.drawable.ic_settings_remote,
        AdminMessage.ModuleConfigType.REMOTEHARDWARE_CONFIG.value,
    ),
    NEIGHBOR_INFO(
        Res.string.neighbor_info,
        SettingsRoute.NeighborInfo,
        Res.drawable.ic_group,
        AdminMessage.ModuleConfigType.NEIGHBORINFO_CONFIG.value,
    ),
    AMBIENT_LIGHTING(
        Res.string.ambient_lighting,
        SettingsRoute.AmbientLighting,
        Res.drawable.ic_light_mode,
        AdminMessage.ModuleConfigType.AMBIENTLIGHTING_CONFIG.value,
    ),
    DETECTION_SENSOR(
        Res.string.detection_sensor,
        SettingsRoute.DetectionSensor,
        Res.drawable.ic_sensors,
        AdminMessage.ModuleConfigType.DETECTIONSENSOR_CONFIG.value,
    ),
    PAXCOUNTER(
        Res.string.paxcounter,
        SettingsRoute.Paxcounter,
        Res.drawable.ic_perm_scan_wifi,
        AdminMessage.ModuleConfigType.PAXCOUNTER_CONFIG.value,
    ),
    TAK(
        Res.string.tak,
        SettingsRoute.TAK,
        Res.drawable.ic_group,
        AdminMessage.ModuleConfigType.TAK_CONFIG.value,
        isSupported = { it.supportsTakConfig },
        isApplicable = { it == Config.DeviceConfig.Role.TAK || it == Config.DeviceConfig.Role.TAK_TRACKER },
    ),

    // Reads the module config plus the LoRa config and the primary channel, which the editor's region gate and
    // channel picker need on a remote node whose connect-time snapshot is empty.
    MESH_BEACON(
        Res.string.mesh_beacon,
        SettingsRoute.MeshBeacon,
        Res.drawable.ic_perm_scan_wifi,
        AdminMessage.ModuleConfigType.MESHBEACON_CONFIG.value,
        isSupported = { it.supportsMeshBeacon },
        hasReadFanOut = true,
    ),
    FW_PLUS_BROADCAST_ASSIST(
        Res.string.fwplus_broadcast_assist,
        SettingsRoute.FwPlusBroadcastAssist,
        Res.drawable.ic_cell_tower,
        FwPlusModuleConfigType.BROADCAST_ASSIST_CONFIG,
        requiresFwPlus = true,
    ),
    FW_PLUS_NODE_STATUS(
        Res.string.fwplus_node_status,
        SettingsRoute.FwPlusNodeStatus,
        Res.drawable.ic_edit,
        FwPlusModuleConfigType.NODEMOD_CONFIG,
        requiresFwPlus = true,
    ),
    FW_PLUS_CONFIG(
        Res.string.fwplus_configuration,
        SettingsRoute.FwPlusConfig,
        Res.drawable.ic_admin_panel_settings,
        FwPlusModuleConfigType.NODEMOD_ADMIN_CONFIG,
        requiresFwPlus = true,
    ),
    FW_PLUS_MANUAL_ROUTES(
        Res.string.fwplus_manual_routes,
        SettingsRoute.FwPlusManualRoutes,
        Res.drawable.ic_alt_route,
        FwPlusModuleConfigType.MANUAL_ROUTES_CONFIG,
        requiresFwPlus = true,
        minFwPlusVersion = FW_PLUS_MANUAL_ROUTES_MIN_VERSION,
    ),

    // Not a module config: each change is its own stock admin message, so every node gets the screen; only FW+ 13716
    // and newer also sends its whole lists (OnDemand). Opening it reads only the session key config, which a remote
    // node needs before it takes admin messages.
    FW_PLUS_FAVORITES_IGNORED(
        Res.string.fwplus_favorites_ignored,
        SettingsRoute.FwPlusFavoritesIgnored,
        Res.drawable.ic_star,
        AdminMessage.ConfigType.SESSIONKEY_CONFIG.value,
    ),
    ;

    /**
     * The `excluded_modules` bit a node sets when this module is compiled out of its firmware. Null for FW+ modules,
     * which have no bit there; [requiresFwPlus] gates them instead.
     */
    val excludedAs: ExcludedModules?
        get() =
            when (this) {
                MQTT -> ExcludedModules.MQTT_CONFIG

                SERIAL -> ExcludedModules.SERIAL_CONFIG

                EXT_NOTIFICATION -> ExcludedModules.EXTNOTIF_CONFIG

                STORE_FORWARD -> ExcludedModules.STOREFORWARD_CONFIG

                RANGE_TEST -> ExcludedModules.RANGETEST_CONFIG

                TELEMETRY -> ExcludedModules.TELEMETRY_CONFIG

                CANNED_MESSAGE -> ExcludedModules.CANNEDMSG_CONFIG

                AUDIO -> ExcludedModules.AUDIO_CONFIG

                REMOTE_HARDWARE -> ExcludedModules.REMOTEHARDWARE_CONFIG

                NEIGHBOR_INFO -> ExcludedModules.NEIGHBORINFO_CONFIG

                AMBIENT_LIGHTING -> ExcludedModules.AMBIENTLIGHTING_CONFIG

                DETECTION_SENSOR -> ExcludedModules.DETECTIONSENSOR_CONFIG

                PAXCOUNTER -> ExcludedModules.PAXCOUNTER_CONFIG

                TAK -> ExcludedModules.TAK_CONFIG

                MESH_BEACON -> ExcludedModules.MESHBEACON_CONFIG

                FW_PLUS_BROADCAST_ASSIST,
                FW_PLUS_NODE_STATUS,
                FW_PLUS_CONFIG,
                FW_PLUS_MANUAL_ROUTES,
                FW_PLUS_FAVORITES_IGNORED,
                -> null
            }

    companion object {
        /**
         * [knownFwPlus] and [knownFwPlusVersion] carry what the app learned about the node elsewhere: an OnDemand
         * answer proves FW+ and reports its build, which covers old FW+ firmware whose metadata has no `hasNodemod` and
         * whose version string does not show the build.
         */
        fun filterExcludedFrom(
            metadata: DeviceMetadata?,
            role: Config.DeviceConfig.Role?,
            knownFwPlus: Boolean = false,
            knownFwPlusVersion: Int? = null,
        ): List<ModuleRoute> {
            val capabilities = Capabilities(metadata?.firmware_version)
            val isFwPlus = metadata?.hasNodeMod == true || knownFwPlus || knownFwPlusVersion != null
            val fwPlusVersion = fwPlusVersionOf(metadata?.firmware_version) ?: knownFwPlusVersion ?: 0
            return entries.filter { route ->
                // Every FW+ build carries neighbor info, so a stale or odd exclusion bit never hides it there.
                val excluded =
                    route.excludedAs?.let { metadata.excludes(it) && !(route == NEIGHBOR_INFO && isFwPlus) } ?: false
                !excluded &&
                    (!route.requiresFwPlus || isFwPlus) &&
                    fwPlusVersion >= (route.minFwPlusVersion ?: 0) &&
                    route.isSupported(capabilities) &&
                    route.isApplicable(role)
            }
        }

        /**
         * The screens of FW+ modules the configured node does not offer (stock firmware, or a FW+ build too old for
         * them), so settings search does not lead to them either. Read from that node's metadata, so remote admin of a
         * stock node hides them too.
         */
        fun unavailableFwPlusRoutes(
            metadata: DeviceMetadata?,
            role: Config.DeviceConfig.Role?,
            knownFwPlus: Boolean = false,
            knownFwPlusVersion: Int? = null,
        ): Set<Route> {
            val offered = filterExcludedFrom(metadata, role, knownFwPlus, knownFwPlusVersion).toSet()
            return entries.filter { it.requiresFwPlus && it !in offered }.map { it.route }.toSet()
        }
    }
}
