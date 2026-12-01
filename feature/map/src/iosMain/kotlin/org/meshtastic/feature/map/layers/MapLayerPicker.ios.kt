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
package org.meshtastic.feature.map.layers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import co.touchlab.kermit.Logger
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.ui.util.rememberOpenFileLauncher
import platform.Foundation.NSURL

/**
 * Picks a KML, KMZ or GeoJSON file through the system document picker. Their types are not all registered with iOS,
 * so the picker offers any file and [resolveLayerType] judges it by extension, as on desktop.
 */
@Composable
actual fun rememberMapLayerPicker(onPick: (PickedMapFile) -> Unit): MapLayerPickerLauncher {
    val onPicked by rememberUpdatedState(onPick)
    val openFile =
        rememberOpenFileLauncher { uri ->
            val path = uri?.let { NSURL.URLWithString(it.toString())?.path } ?: return@rememberOpenFileLauncher
            val name = path.substringAfterLast('/')
            onPicked(
                PickedMapFile(
                    displayName = name,
                    extensionOrMime = name.substringAfterLast('.', "").ifBlank { null },
                    read = { maxBytes ->
                        withContext(ioDispatcher) {
                            runCatching {
                                FileSystem.SYSTEM.source(path.toPath()).buffer().use { source ->
                                    source.request(maxBytes)
                                    source.readByteArray(minOf(maxBytes, source.buffer.size))
                                }
                            }
                                .onFailure { Logger.e(it) { "Failed to read the picked map layer" } }
                                .getOrNull()
                        }
                    },
                ),
            )
        }
    return MapLayerPickerLauncher { openFile("*/*") }
}
