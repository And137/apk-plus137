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
package org.meshtastic.core.common

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import org.meshtastic.core.common.util.nowMillis

/**
 * apk-plus137 multi-node cards on iOS: the cross-card state that Android keeps in files shared by the card processes
 * ([isMainAppInstance], [cardHoldingDevice], [claimSharedNotification]). All iOS cards run in one process, so plain
 * memory is enough; the app (iosApp's card host) fills it in.
 *
 * Shared code asks these questions without saying which card it acts for. Where it does (the Connections screen's
 * scanner), it acts for the card on screen, which [activeSlot] reports.
 */
object IosCardRegistry {
    /** The card on screen, set by the app. */
    var activeSlot: () -> Int = { 1 }

    private val lock = SynchronizedObject()
    private val devices = mutableMapOf<Int, String>()
    private val claims = LinkedHashMap<String, Long>()

    /** Records that card [slot] is connected to [address] (null or blank: to nothing). */
    fun publishDevice(slot: Int, address: String?) = synchronized(lock) {
        if (address.isNullOrBlank() || address == NO_DEVICE) devices.remove(slot) else devices[slot] = address
    }

    /** The open card other than [exceptSlot] that holds [address], or null. */
    fun cardHolding(address: String, exceptSlot: Int): Int? = synchronized(lock) {
        devices.entries.firstOrNull { (slot, held) -> slot != exceptSlot && held == address }?.key
    }

    /** True for the first claim of [key] within [CLAIM_TTL_MS], as on Android. */
    fun claim(key: String): Boolean = synchronized(lock) {
        val now = nowMillis
        claims.entries.removeAll { now - it.value > CLAIM_TTL_MS }
        if (key in claims) return@synchronized false
        claims[key] = now
        while (claims.size > MAX_CLAIMS) claims.remove(claims.keys.first())
        true
    }

    /** The radio address stored when no device is selected. */
    private const val NO_DEVICE = "n"
    private const val CLAIM_TTL_MS = 15L * 60L * 1000L
    private const val MAX_CLAIMS = 500
}
