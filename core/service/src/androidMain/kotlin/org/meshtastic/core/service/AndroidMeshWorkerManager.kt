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
package org.meshtastic.core.service

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.annotation.Single
import org.meshtastic.core.common.SlotContext
import org.meshtastic.core.di.CoroutineDispatchers
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.MessageStatus
import org.meshtastic.core.repository.MeshWorkerManager
import org.meshtastic.core.repository.PacketRepository
import org.meshtastic.core.repository.PersistedPacketId
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.service.worker.SendMessageWorker
import kotlin.time.Duration.Companion.seconds

@Single
class AndroidMeshWorkerManager(
    private val workManager: Lazy<WorkManager>,
    private val packetRepository: Lazy<PacketRepository>,
    private val radioController: Lazy<RadioController>,
    dispatchers: CoroutineDispatchers,
) : MeshWorkerManager {

    /** Sends of a multi-node card (slot 2+), which must not touch WorkManager. */
    private val slotScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.io) }

    override fun enqueueSendMessage(persistedId: PersistedPacketId) {
        // apk-plus137: WorkManager lives in card 1's process. A job queued by another card could run there and go out
        // through card 1's node, so cards 2+ send their own queue in-process, with the worker's claim/rollback rules.
        if (!SlotContext.isMainSlot) {
            slotScope.launch { sendInSlot(persistedId) }
            return
        }
        val workRequest =
            OneTimeWorkRequestBuilder<SendMessageWorker>()
                .setInputData(
                    workDataOf(
                        SendMessageWorker.KEY_PACKET_UUID to persistedId.uuid,
                        SendMessageWorker.KEY_MY_NODE_NUM to persistedId.myNodeNum,
                    ),
                )
                .build()

        // This UUID name does not replace a persisted legacy `send_message_<packetId>` job. Both can briefly coexist
        // after upgrade, but their transactional row claim allows only one send owner. KEEP also prevents repeated
        // scheduling of this exact row from cancelling an active worker after it has handed the packet to the radio.
        workManager.value.enqueueUniqueWork(
            "${SendMessageWorker.WORK_NAME_PREFIX}${persistedId.myNodeNum}_${persistedId.uuid}",
            ExistingWorkPolicy.KEEP,
            workRequest,
        )
    }

    /** [SendMessageWorker.doWork] for a card: waits for the link, claims QUEUED -> ENROUTE once, retries on failure. */
    @Suppress("TooGenericExceptionCaught", "ReturnCount")
    private suspend fun sendInSlot(id: PersistedPacketId) {
        repeat(SLOT_SEND_ATTEMPTS) { _ ->
            radioController.value.connectionState.first { it == ConnectionState.Connected }
            val claimed = packetRepository.value.claimQueuedPacket(id) ?: return
            if (claimed.packet.status != MessageStatus.QUEUED) return
            try {
                radioController.value.sendMessage(claimed.packet)
                return
            } catch (e: Exception) {
                packetRepository.value.rollbackEnroutePacket(claimed.id)
                if (e is CancellationException) throw e
                Logger.w(e) { "Card send failed, retrying" }
                delay(SLOT_SEND_RETRY_DELAY)
            }
        }
    }

    private companion object {
        const val SLOT_SEND_ATTEMPTS = 5
        val SLOT_SEND_RETRY_DELAY = 10.seconds
    }
}
