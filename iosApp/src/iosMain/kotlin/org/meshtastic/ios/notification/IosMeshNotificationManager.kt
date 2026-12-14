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
package org.meshtastic.ios.notification

import co.touchlab.kermit.Logger
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.FirmwareUpdateNotice
import org.meshtastic.core.model.MeshBeaconOffer
import org.meshtastic.core.model.Node
import org.meshtastic.core.model.effectiveLongName
import org.meshtastic.core.repository.MeshNotificationManager
import org.meshtastic.core.repository.Notification
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.firmware_update_available
import org.meshtastic.core.resources.firmware_update_notification_android
import org.meshtastic.core.resources.firmware_update_notification_fwplus
import org.meshtastic.core.resources.getStringSuspend
import org.meshtastic.core.resources.low_battery_message
import org.meshtastic.core.resources.low_battery_title
import org.meshtastic.core.resources.mesh_beacon_notification_body
import org.meshtastic.core.resources.mesh_beacon_notification_title
import org.meshtastic.proto.ClientNotification
import org.meshtastic.proto.Telemetry
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch

/**
 * Local notifications through UNUserNotificationCenter. Whether a kind of notification is wanted at all is decided by
 * the callers (the notification preferences), as on Android; this class only shows and clears them. A conversation's
 * notifications share its contact key as thread id, so they group together and clear together.
 */
@Suppress("TooManyFunctions")
class IosMeshNotificationManager(
    /** apk-plus137 multi-node cards: the card that posts; its ids and threads are kept apart from the other cards'. */
    private val slot: Int = 1,
) : MeshNotificationManager {

    /** Prefix of this card's ids and thread ids: empty for card 1 (its ids stay as they were), `slotN:` otherwise. */
    private val prefix = if (slot == 1) "" else "slot$slot:"

    private val center: UNUserNotificationCenter
        get() = UNUserNotificationCenter.currentNotificationCenter()

    @OptIn(ExperimentalAtomicApi::class)
    private val sequence = AtomicLong(0)

    // UNUserNotificationCenter holds its delegate weakly, so this manager (a Koin single) keeps it alive.
    private val foregroundPresenter = ForegroundPresenter()

    /** Installs the foreground delegate and asks for permission; iOS shows its prompt only the first time. */
    override fun initChannels() {
        center.delegate = foregroundPresenter
        center.requestAuthorizationWithOptions(
            UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
        ) { granted, error ->
            if (!granted) Logger.i(tag = TAG) { "Notifications not allowed: ${error?.localizedDescription}" }
        }
    }

    /** Clears this card's notifications only; the other cards keep theirs. */
    override fun clearNotifications() {
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            val ids =
                delivered
                    .orEmpty()
                    .filterIsInstance<UNNotification>()
                    .map { it.request.identifier }
                    .filter { cardOf(it) == slot }
            if (ids.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(ids)
        }
    }

    // iOS has no ongoing "service running" notification for an app.
    override fun updateServiceStateNotification(state: ConnectionState, telemetry: Telemetry?) = Unit

    override suspend fun updateMessageNotification(
        contactKey: String,
        name: String,
        message: String,
        isBroadcast: Boolean,
        channelName: String?,
        isSilent: Boolean,
    ) = post(
        title = name,
        subtitle = channelName.takeIf { isBroadcast },
        body = message,
        thread = contactKey,
        silent = isSilent,
    )

    override suspend fun updateWaypointNotification(
        contactKey: String,
        name: String,
        message: String,
        waypointId: Int,
        isSilent: Boolean,
    ) = post(title = name, body = message, thread = contactKey, silent = isSilent)

    override suspend fun updateReactionNotification(
        contactKey: String,
        name: String,
        emoji: String,
        isBroadcast: Boolean,
        channelName: String?,
        isSilent: Boolean,
    ) = post(
        title = name,
        subtitle = channelName.takeIf { isBroadcast },
        body = emoji,
        thread = contactKey,
        silent = isSilent,
    )

    override suspend fun showAlertNotification(contactKey: String, name: String, alert: String) =
        post(title = name, body = alert, thread = contactKey)

    override suspend fun showMeshBeaconNotification(offer: MeshBeaconOffer) = post(
        title = getStringSuspend(Res.string.mesh_beacon_notification_title),
        body = offer.message.ifBlank { getStringSuspend(Res.string.mesh_beacon_notification_body) },
        id = "beacon-${offer.fromNodeNum}",
    )

    override suspend fun showNewNodeSeenNotification(node: Node, title: String) =
        post(title = title, body = node.effectiveLongName, id = newNodeId(node.num))

    override fun cancelNewNodeNotification(nodeNum: Int) = remove(newNodeId(nodeNum))

    override suspend fun notifyLowBattery(node: Node, isRemote: Boolean) {
        val level = node.deviceMetrics.battery_level ?: 0
        post(
            title = getStringSuspend(Res.string.low_battery_title, node.user.short_name),
            body = getStringSuspend(Res.string.low_battery_message, node.effectiveLongName, level),
            id = lowBatteryId(node.num),
        )
    }

    override fun cancelLowBatteryNotification(nodeNum: Int) = remove(lowBatteryId(nodeNum))

    override suspend fun showClientNotification(
        clientNotification: ClientNotification,
        title: String,
        severity: Notification.Type,
    ) = post(title = title, body = clientNotification.message, id = clientNotificationId(clientNotification))

    override fun clearClientNotification(clientNotification: ClientNotification) =
        remove(clientNotificationId(clientNotification))

    /**
     * A newer firmware for the connected node, with the same wording as the other platforms: a FW+ node is offered the
     * newest FW+ release, a stock node the stable one. One notification per node and version (the key), so a repeat
     * replaces the previous instead of stacking.
     */
    override suspend fun showFirmwareUpdateNotification(notice: FirmwareUpdateNotice): Boolean {
        post(
            title = getStringSuspend(Res.string.firmware_update_available),
            body =
            getStringSuspend(
                if (notice.isFwPlus) {
                    Res.string.firmware_update_notification_fwplus
                } else {
                    Res.string.firmware_update_notification_android
                },
                notice.currentVersion,
                notice.stableVersion,
            ),
            id = "firmware-update-${notice.notificationKey}",
        )
        return true
    }

    // The reconnect-blocked notice is about an Android runtime permission; iOS never raises it.
    override suspend fun showReconnectBlockedNotification(title: String, message: String): Boolean = false

    /** Clears a conversation's notifications once it is opened. */
    override suspend fun cancelMessageNotification(contactKey: String) {
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            val ids =
                delivered
                    .orEmpty()
                    .filterIsInstance<UNNotification>()
                    .filter { it.request.content.threadIdentifier == prefix + contactKey }
                    .map { it.request.identifier }
            if (ids.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(ids)
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private fun post(
        title: String,
        body: String,
        subtitle: String? = null,
        thread: String? = null,
        silent: Boolean = false,
        // A fixed id replaces the previous notification of the same kind; messages each get their own.
        id: String = "msg-${thread.orEmpty()}-${sequence.incrementAndFetch()}",
    ) {
        val content =
            UNMutableNotificationContent().apply {
                setTitle(title)
                setBody(body)
                subtitle?.let { setSubtitle(it) }
                thread?.let { setThreadIdentifier(prefix + it) }
                if (!silent) setSound(UNNotificationSound.defaultSound)
            }
        val request = UNNotificationRequest.requestWithIdentifier(prefix + id, content, trigger = null)
        center.addNotificationRequest(request) { error ->
            error?.let { Logger.w(tag = TAG) { "Notification not shown: ${it.localizedDescription}" } }
        }
    }

    private fun remove(id: String) {
        center.removeDeliveredNotificationsWithIdentifiers(listOf(prefix + id))
        center.removePendingNotificationRequestsWithIdentifiers(listOf(prefix + id))
    }

    private fun newNodeId(nodeNum: Int) = "new-node-$nodeNum"

    private fun lowBatteryId(nodeNum: Int) = "low-battery-$nodeNum"

    private fun clientNotificationId(notification: ClientNotification) =
        "client-${notification.reply_id ?: 0}-${notification.time}"

    /** iOS hides notifications while the app is in front unless the delegate asks to show them. */
    // A class, not an object: Kotlin/Native cannot make a singleton object that subclasses NSObject.
    private class ForegroundPresenter :
        NSObject(),
        UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
        ) {
            withCompletionHandler(
                UNNotificationPresentationOptionBanner or
                    UNNotificationPresentationOptionList or
                    UNNotificationPresentationOptionSound,
            )
        }

        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            didReceiveNotificationResponse: UNNotificationResponse,
            withCompletionHandler: () -> Unit,
        ) {
            withCompletionHandler()
        }
    }

    companion object {
        private const val TAG = "IosNotifications"

        /** The card that posted the notification with [identifier] (see [prefix]). */
        fun cardOf(identifier: String): Int =
            identifier.takeIf { it.startsWith("slot") }?.substringBefore(':')?.removePrefix("slot")?.toIntOrNull() ?: 1
    }
}
