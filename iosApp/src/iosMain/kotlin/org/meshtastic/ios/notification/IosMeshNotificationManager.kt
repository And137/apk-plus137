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
@file:Suppress("EmptyFunctionBlock")

package org.meshtastic.ios.notification

import co.touchlab.kermit.Logger
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.FirmwareUpdateNotice
import org.meshtastic.core.model.MeshBeaconOffer
import org.meshtastic.core.model.Node
import org.meshtastic.core.repository.MeshNotificationManager
import org.meshtastic.core.repository.Notification
import org.meshtastic.proto.ClientNotification
import org.meshtastic.proto.Telemetry

/**
 * Placeholder [MeshNotificationManager] for the first iOS builds: it only logs. Local notifications through
 * `UNUserNotificationCenter` replace it in a later phase.
 */
@Suppress("TooManyFunctions")
class IosMeshNotificationManager : MeshNotificationManager {

    private fun log(what: String) = Logger.d(tag = TAG) { "Notification not shown on iOS yet: $what" }

    override fun clearNotifications() {}

    override fun initChannels() {}

    override fun updateServiceStateNotification(state: ConnectionState, telemetry: Telemetry?) {}

    override suspend fun updateMessageNotification(
        contactKey: String,
        name: String,
        message: String,
        isBroadcast: Boolean,
        channelName: String?,
        isSilent: Boolean,
    ) = log("message")

    override suspend fun updateWaypointNotification(
        contactKey: String,
        name: String,
        message: String,
        waypointId: Int,
        isSilent: Boolean,
    ) = log("waypoint")

    override suspend fun updateReactionNotification(
        contactKey: String,
        name: String,
        emoji: String,
        isBroadcast: Boolean,
        channelName: String?,
        isSilent: Boolean,
    ) = log("reaction")

    override suspend fun showAlertNotification(contactKey: String, name: String, alert: String) = log("alert")

    override suspend fun showMeshBeaconNotification(offer: MeshBeaconOffer) = log("mesh beacon")

    override suspend fun showNewNodeSeenNotification(node: Node, title: String) = log("new node")

    override fun cancelNewNodeNotification(nodeNum: Int) {}

    override suspend fun notifyLowBattery(node: Node, isRemote: Boolean) = log("low battery")

    override fun cancelLowBatteryNotification(nodeNum: Int) {}

    override suspend fun showClientNotification(
        clientNotification: ClientNotification,
        title: String,
        severity: Notification.Type,
    ) = log("client notification")

    override fun clearClientNotification(clientNotification: ClientNotification) {}

    override suspend fun showFirmwareUpdateNotification(notice: FirmwareUpdateNotice): Boolean {
        log("firmware update")
        return false
    }

    // The reconnect-blocked notice is about an Android runtime permission; iOS never raises it.
    override suspend fun showReconnectBlockedNotification(title: String, message: String): Boolean = false

    override suspend fun cancelMessageNotification(contactKey: String) {}

    private companion object {
        const val TAG = "IosNotifications"
    }
}
