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
 * apk-plus137 multi-node cards: when two cards' nodes hear the same channel message, both cards would post the same
 * notification. Before notifying, a card claims the packet's [key] (sender + packet id, the same on every node that
 * hears it); only the first claim within a few minutes returns true, the other cards stay quiet (the message still goes
 * into their own database). Platforms without cards always return true.
 */
expect suspend fun claimSharedNotification(key: String): Boolean
