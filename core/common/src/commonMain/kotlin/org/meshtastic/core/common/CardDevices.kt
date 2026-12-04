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

/**
 * apk-plus137 multi-node cards: which device each open card is connected to, shared between the card processes, so one
 * node is not opened in two cards (they would compete for its single connection).
 */
expect fun publishCardDevice(address: String?)

/** The other open card (2 or 3, or 1) that holds [address], or null when no other card has it. */
expect fun cardHoldingDevice(address: String): Int?
