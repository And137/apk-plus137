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
package org.meshtastic.feature.settings.radio.component

import org.meshtastic.core.model.Node
import org.meshtastic.fwplus.proto.FloodPenalty
import org.meshtastic.fwplus.proto.NodeIdLists
import org.meshtastic.proto.DeviceMetadata
import org.meshtastic.proto.User
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FavoritesIgnoredTest {

    private fun node(num: Int, long: String, short: String, lastHeard: Int = 0) = Node(
        num = num,
        user =
        User.Builder()
            .also {
                it.long_name = long
                it.short_name = short
            }
            .build(),
        lastHeard = lastHeard,
    )

    private val alpha = node(0x1234abcd, "Alpha Base", "ALB", lastHeard = 10)
    private val alpine = node(0x0000beef, "Alpine Relay", "ALR", lastHeard = 20)
    private val bravo = node(0x7777cafe, "Bravo", "BRV")
    private val nodes = listOf(alpha, alpine, bravo).associateBy { it.num }

    @Test
    fun `typed ids and picked suggestions and unique names resolve to a node`() {
        assertEquals(0x1234abcd, resolveNodeInput("!1234abcd", nodes))
        assertEquals(0x1234abcd, resolveNodeInput("1234ABCD", nodes))
        assertEquals(0x00c0ffee, resolveNodeInput("!c0ffee", nodes)) // an id the app has never heard of
        assertEquals(0x0000beef, resolveNodeInput(nodeInputText(0x0000beef, nodes), nodes))
        assertEquals("Alpine Relay (!0000beef)", nodeInputText(0x0000beef, nodes))
        assertEquals(0x7777cafe, resolveNodeInput("bravo", nodes))
        assertEquals(0x7777cafe, resolveNodeInput(" BRV ", nodes))
    }

    @Test
    fun `text that names no node or several does not resolve`() {
        assertNull(resolveNodeInput("", nodes))
        assertNull(resolveNodeInput("Alp", nodes))
        assertNull(resolveNodeInput("!00000000", nodes))
        assertNull(resolveNodeInput("!xyz", nodes))
        val twins = nodes + (1 to node(1, "Bravo", "BR2"))
        assertNull(resolveNodeInput("Bravo", twins))
    }

    @Test
    fun `suggestions match names and ids with prefix matches first and then the most recently heard`() {
        assertEquals(listOf(alpine, alpha), nodeSuggestions("al", nodes))
        assertEquals(listOf(alpha), nodeSuggestions("1234", nodes))
        assertEquals(listOf(alpine), nodeSuggestions("relay", nodes)) // contains, not a prefix
        assertEquals(listOf(alpha), nodeSuggestions("al", nodes, exclude = setOf(alpine.num)))
        assertEquals(listOf(alpine), nodeSuggestions("al", nodes, limit = 1))
        assertTrue(nodeSuggestions("  ", nodes).isEmpty())
        assertTrue(nodeSuggestions(nodeInputText(alpha.num, nodes), nodes).isEmpty()) // already picked
    }

    @Test
    fun `the parts of a split answer join into whole lists`() {
        val lists =
            mergeNodeIdLists(
                listOf(
                    NodeIdLists(favorite_ids = listOf(1, 2)),
                    NodeIdLists(
                        favorite_ids = listOf(3),
                        ignored_ids = listOf(4, 4),
                        flood_penalties = listOf(FloodPenalty(node_id = 5, penalty_secs = 60, strikes = 2)),
                    ),
                ),
            )
        assertEquals(listOf(1, 2, 3), lists.favorites)
        assertEquals(listOf(4), lists.ignored)
        assertEquals(listOf(5), lists.floodPenalties.map { it.node_id })
        val changed = lists.with(NodeListKind.FAVORITE, 1, member = false).with(NodeListKind.FAVORITE, 9, member = true)
        assertEquals(listOf(2, 3, 9), changed.favorites)
    }

    @Test
    fun `the connected node lists come from the app node flags without our own node`() {
        val flagged =
            mapOf(
                1 to Node(num = 1, isFavorite = true),
                2 to Node(num = 2, isFavorite = true),
                3 to Node(num = 3, isIgnored = true),
                4 to Node(num = 4),
            )
        val lists = localNodeLists(flagged, myNodeNum = 1)
        assertEquals(listOf(2), lists.favorites)
        assertEquals(listOf(3), lists.ignored)
    }

    private fun metadata(version: String) = DeviceMetadata.Builder().also { it.firmware_version = version }.build()

    @Test
    fun `only FW plus 13716 and newer sends the whole lists`() {
        // DeviceMetadata.hasNodemod (field 21) set the way FW+ firmware encodes it.
        fun fwPlus(version: String) =
            DeviceMetadata.ADAPTER.decode(metadata(version).encode() + byteArrayOf(0xA8.toByte(), 0x01, 0x01))
        assertTrue(sendsNodeIdLists(fwPlus("2.8.3.13716Xn")))
        assertFalse(sendsNodeIdLists(fwPlus("2.8.3.13715Xn")))
        assertFalse(sendsNodeIdLists(metadata("2.8.3.13716")))
        assertFalse(sendsNodeIdLists(null))
    }

    @Test
    fun `only FW plus 13729 and newer marks a node it has not heard as favorite`() {
        fun fwPlus(version: String) =
            DeviceMetadata.ADAPTER.decode(metadata(version).encode() + byteArrayOf(0xA8.toByte(), 0x01, 0x01))
        assertTrue(marksAnyFavorite(fwPlus("2.8.4.13729Xn")))
        assertTrue(marksAnyFavorite(fwPlus("2.8.4.13730HyG")))
        assertFalse(marksAnyFavorite(fwPlus("2.8.3.13728Xn")))
        assertFalse(marksAnyFavorite(metadata("2.8.4.13729"))) // no FW+ module flag: stock
        assertFalse(marksAnyFavorite(metadata("2.7.15.abc1234")))
        assertFalse(marksAnyFavorite(null)) // version not known yet
    }
}
