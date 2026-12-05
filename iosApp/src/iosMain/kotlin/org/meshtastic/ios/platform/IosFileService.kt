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
@file:Suppress("ReturnCount")

package org.meshtastic.ios.platform

import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import org.meshtastic.core.common.util.CommonUri
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.repository.FileService
import org.meshtastic.core.ui.util.IosDocumentExport
import platform.Foundation.NSURL

/**
 * Reads and writes the file:// URIs the iOS pickers hand out. Opened files are already copies inside the sandbox; a
 * file written into [IosDocumentExport.directory] is then offered to the user through the system export sheet.
 */
class IosFileService : FileService {

    override suspend fun write(uri: CommonUri, block: suspend (BufferedSink) -> Unit): Boolean {
        val url = uri.toNsUrl() ?: return false
        val path = url.path ?: return false
        val written =
            withContext(ioDispatcher) {
                runCatching { FileSystem.SYSTEM.sink(path.toPath()).buffer().use { block(it) } }
                    .onFailure { Logger.w(it) { "Writing $path failed" } }
                    .isSuccess
            }
        if (written && IosDocumentExport.isExportFile(path)) {
            withContext(Dispatchers.Main) { IosDocumentExport.present(path) }
        }
        return written
    }

    override suspend fun read(uri: CommonUri, block: suspend (BufferedSource) -> Unit): Boolean {
        val url = uri.toNsUrl() ?: return false
        val path = url.path ?: return false
        // Copies made by the picker need no scope; a URL from elsewhere (e.g. Files "Open in") may.
        val scoped = url.startAccessingSecurityScopedResource()
        return try {
            withContext(ioDispatcher) {
                runCatching { FileSystem.SYSTEM.source(path.toPath()).buffer().use { block(it) } }
                    .onFailure { Logger.w(it) { "Reading $path failed" } }
                    .isSuccess
            }
        } finally {
            if (scoped) url.stopAccessingSecurityScopedResource()
        }
    }

    private fun CommonUri.toNsUrl(): NSURL? = NSURL.URLWithString(toString())
        .also {
            if (it == null || !it.isFileURL()) Logger.w { "Not a file URL: $this" }
        }
        ?.takeIf { it.isFileURL() }
}
