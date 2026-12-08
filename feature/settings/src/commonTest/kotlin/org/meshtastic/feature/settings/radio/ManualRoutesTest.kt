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
package org.meshtastic.feature.settings.radio

import org.meshtastic.core.fwplus.fwPlusModuleConfig
import org.meshtastic.core.fwplus.hasFwPlusPayload
import org.meshtastic.core.fwplus.manualRoutes
import org.meshtastic.feature.settings.radio.component.MANUAL_ROUTES_MAX
import org.meshtastic.feature.settings.radio.component.capacity
import org.meshtastic.feature.settings.radio.component.withRoute
import org.meshtastic.feature.settings.radio.component.withoutRoute
import org.meshtastic.fwplus.proto.ManualRoutesConfig
import org.meshtastic.proto.LocalModuleConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManualRoutesTest {

    private fun route(dest: Int, hop: Int, permanent: Boolean = true) =
        ManualRoutesConfig.Route(dest = dest, next_hop = hop, permanent = permanent)

    @Test
    fun theListTravelsAsModuleConfigField137AndLandsInTheLocalCopy() {
        // Node numbers above 0x7fffffff are negative Ints; fixed32 keeps them intact.
        val config = ManualRoutesConfig(routes = listOf(route(0xa1b2c3d4.toInt(), 0x11223344), route(5, 6, false)))
        val payload = fwPlusModuleConfig(config)

        assertTrue(payload.hasFwPlusPayload)
        assertEquals(config, payload.manualRoutes)
        assertEquals(config, LocalModuleConfig.Builder().build().mergedWith(payload).manualRoutes)
    }

    @Test
    fun anEntryForTheSameDestinationIsReplacedInPlace() {
        val config = ManualRoutesConfig(routes = listOf(route(1, 2), route(3, 4)))

        val updated = config.withRoute(route(1, 9, permanent = false))

        assertEquals(listOf(route(1, 9, permanent = false), route(3, 4)), updated?.routes)
    }

    @Test
    fun aFullListTakesNoNewDestinationButStillReplaces() {
        val full = ManualRoutesConfig(routes = (1..MANUAL_ROUTES_MAX).map { route(it, 100 + it) })

        assertNull(full.withRoute(route(99, 1)))
        assertEquals(route(1, 7), full.withRoute(route(1, 7))?.routes?.first())
    }

    @Test
    fun deletingRemovesOnlyThatDestination() {
        val config = ManualRoutesConfig(routes = listOf(route(1, 2), route(3, 4)))

        assertEquals(listOf(route(3, 4)), config.withoutRoute(1).routes)
    }

    @Test
    fun theReportedLimitReplacesTheDefault() {
        val reported = ManualRoutesConfig(routes = (1..MANUAL_ROUTES_MAX).map { route(it, 100 + it) }, max_routes = 32)

        assertEquals(32, reported.capacity)
        assertEquals(MANUAL_ROUTES_MAX + 1, reported.withRoute(route(99, 1))?.routes?.size)
        assertEquals(MANUAL_ROUTES_MAX, ManualRoutesConfig().capacity)
    }
}
