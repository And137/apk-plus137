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
package org.meshtastic.ios.map

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.meshtastic.core.model.TracerouteOverlay
import org.meshtastic.core.ui.util.LocalDiscoveryMapProvider
import org.meshtastic.core.ui.util.LocalInlineMapProvider
import org.meshtastic.core.ui.util.LocalMapMainScreenProvider
import org.meshtastic.core.ui.util.LocalMapViewProvider
import org.meshtastic.core.ui.util.LocalNodeTrackMapProvider
import org.meshtastic.core.ui.util.LocalTracerouteMapOverlayInsetsProvider
import org.meshtastic.core.ui.util.LocalTracerouteMapProvider
import org.meshtastic.core.ui.util.TracerouteMapOverlayInsets
import org.meshtastic.feature.map.MapScreen
import org.meshtastic.feature.map.SharedMapViewModel
import org.meshtastic.feature.map.layers.MapLayersManager
import org.meshtastic.feature.map.maplibre.MapLibreDiscoveryMap
import org.meshtastic.feature.map.maplibre.MapLibreInlineMap
import org.meshtastic.feature.map.maplibre.MapLibreMapViewProvider
import org.meshtastic.feature.map.maplibre.MapLibreNodeTrackMap
import org.meshtastic.feature.map.maplibre.MapLibreTracerouteMap
import org.meshtastic.feature.map.maplibre.component.ImportedLayersSlot
import org.meshtastic.feature.map.maplibre.layers.rememberRenderableLayers
import org.meshtastic.feature.map.tracerouteNodeSelection
import org.meshtastic.proto.Position

/**
 * Provides the MapLibre map surfaces to every map seam, as the desktop app does, including the imported-layer manager.
 * Site Planner stays off until its on-device coverage computation is wired for iOS.
 */
@Suppress("ModifierMissing") // provides CompositionLocals; the layout belongs to [content]
@Composable
fun ProvideIosMaps(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalMapViewProvider provides iosMapViewProvider(),
        // mapGraph renders the Map tab through this seam; without it the tab shows the "Map" placeholder.
        LocalMapMainScreenProvider provides
            { onClickNodeChip, navigateToNodeDetails, waypointId, sitePlannerNodeNum, _ ->
                MapScreen(
                    viewModel = koinViewModel<SharedMapViewModel>(),
                    onClickNodeChip = onClickNodeChip,
                    navigateToNodeDetails = navigateToNodeDetails,
                    waypointId = waypointId,
                    sitePlannerNodeNum = sitePlannerNodeNum,
                )
            },
        LocalInlineMapProvider provides { node, modifier -> MapLibreInlineMap(node, modifier) },
        LocalNodeTrackMapProvider provides
            { destNum, positions, modifier, selectedPositionTime, onPositionSelect, showAttribution ->
                MapLibreNodeTrackMap(
                    destNum = destNum,
                    positions = positions,
                    modifier = modifier,
                    selectedPositionTime = selectedPositionTime,
                    onPositionSelect = onPositionSelect,
                    showAttribution = showAttribution,
                )
            },
        LocalDiscoveryMapProvider provides
            { userLatitude, userLongitude, nodes, modifier, centerLabel ->
                MapLibreDiscoveryMap(userLatitude, userLongitude, nodes, modifier, centerLabel)
            },
        LocalTracerouteMapProvider provides
            { overlay, nodePositions, onMappableCountChanged, modifier ->
                IosTracerouteMap(overlay, nodePositions, onMappableCountChanged, modifier)
            },
        // Clear of the MapLibre logo and attribution row along the bottom edge.
        LocalTracerouteMapOverlayInsetsProvider provides
            TracerouteMapOverlayInsets(overlayPadding = PaddingValues(bottom = 48.dp)),
        content = content,
    )
}

private fun iosMapViewProvider(): MapLibreMapViewProvider = MapLibreMapViewProvider(
    customLayers = {
        val layersManager: MapLayersManager = koinInject()
        val importedLayers by layersManager.mapLayers.collectAsStateWithLifecycle()
        rememberRenderableLayers(layersManager, importedLayers.filter { it.isVisible })
    },
    layersSheetExtra = { ImportedLayersSlot() },
    // MapLibre offline packs really download on iOS (checked 2026-12-01: a z11–13 pack stored all 23 estimated
    // tiles),
    // unlike desktop, where a pack is created but never fetched. A new pack starts paused until play, as on
    // Android.
    offlineMapsSupported = true,
)

/** Traceroute map seam, same as the desktop adapter: resolves the overlay into placeable nodes and counts them. */
@Composable
private fun IosTracerouteMap(
    tracerouteOverlay: TracerouteOverlay?,
    tracerouteNodePositions: Map<Int, Position>,
    onMappableCountChange: (shown: Int, total: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: SharedMapViewModel = koinViewModel()
    val reportCount by rememberUpdatedState(onMappableCountChange)
    val nodes by viewModel.nodes.collectAsStateWithLifecycle()

    val selection =
        viewModel.tracerouteNodeSelection(
            tracerouteOverlay = tracerouteOverlay,
            tracerouteNodePositions = tracerouteNodePositions,
            nodes = nodes,
        )

    LaunchedEffect(selection.nodeLookup.size, selection.overlayNodeNums.size) {
        reportCount(
            selection.overlayNodeNums.count { selection.nodeLookup.containsKey(it) },
            selection.overlayNodeNums.size,
        )
    }

    MapLibreTracerouteMap(
        forwardRoute = tracerouteOverlay?.forwardRoute.orEmpty(),
        returnRoute = tracerouteOverlay?.returnRoute.orEmpty(),
        nodeLookup = selection.nodeLookup,
        modifier = modifier,
    )
}
