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
@file:Suppress("MatchingDeclarationName", "ParameterNaming")

package org.meshtastic.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import org.meshtastic.core.common.util.CommonUri
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

/**
 * iOS cannot hand out a writable location before the file exists, so a save goes in two steps: the save launcher
 * returns a file in this app's export directory, `FileService.write` fills it, and then [IosDocumentExport.present]
 * opens the system "Save to Files" sheet for it.
 */
object IosDocumentExport {
    val directory: String = NSTemporaryDirectory().trimEnd('/') + "/export"

    fun isExportFile(path: String): Boolean = path.startsWith("$directory/")

    /** Shows the system export sheet for the finished file at [path]. Must run on the main thread. */
    fun present(path: String) {
        val picker =
            UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(path)), asCopy = true)
        topViewController()?.presentViewController(picker, animated = true, completion = null)
            ?: Logger.w { "No view controller to present the export sheet from" }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberSaveFileLauncher(
    onUriReceived: (CommonUri) -> Unit,
): (defaultFilename: String, mimeType: String) -> Unit {
    val onUri by rememberUpdatedState(onUriReceived)
    return { defaultFilename, _ ->
        NSFileManager.defaultManager.createDirectoryAtPath(
            IosDocumentExport.directory,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        val safeName = defaultFilename.replace('/', '_').ifBlank { "export" }
        val path = "${IosDocumentExport.directory}/$safeName"
        NSFileManager.defaultManager.removeItemAtPath(path, error = null)
        onUri(CommonUri.parse(NSURL.fileURLWithPath(path).absoluteString.orEmpty()))
    }
}

@Composable
actual fun rememberOpenFileLauncher(onUriReceived: (CommonUri?) -> Unit): (mimeType: String) -> Unit {
    val onUri by rememberUpdatedState(onUriReceived)
    return { mimeType ->
        // asCopy puts the file into this app's sandbox, so reading it later needs no security-scoped access.
        val picker =
            UIDocumentPickerViewController(forOpeningContentTypes = listOf(contentType(mimeType)), asCopy = true)
        val delegate = DocumentPickerDelegate { url -> onUri(url?.absoluteString?.let { CommonUri.parse(it) }) }
        activePickerDelegate = delegate
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        topViewController()?.presentViewController(picker, animated = true, completion = null) ?: onUri(null)
    }
}

// Choosing a directory is only used for UF2 bootloader drives, which an iPhone cannot mount.
@Composable
actual fun rememberOpenDocumentTreeLauncher(onTreeUriSelect: (CommonUri?) -> Unit): () -> Unit = {
    onTreeUriSelect(null)
}

/** Wildcard and unknown MIME types fall back to any item, so the user can still pick the file. */
private fun contentType(mimeType: String): UTType =
    mimeType.takeUnless { it == "*/*" || it.endsWith("/*") }?.let { UTType.typeWithMIMEType(it) } ?: UTTypeItem

// UIDocumentPickerViewController holds its delegate weakly; this keeps the one for the open picker alive.
private var activePickerDelegate: DocumentPickerDelegate? = null

private class DocumentPickerDelegate(private val onResult: (NSURL?) -> Unit) :
    NSObject(),
    UIDocumentPickerDelegateProtocol {

    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        finish(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        finish(null)
    }

    private fun finish(url: NSURL?) {
        if (activePickerDelegate === this) activePickerDelegate = null
        onResult(url)
    }
}
