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
@file:Suppress("ReturnCount", "LoopWithTooManyJumpStatements")

package org.meshtastic.feature.firmware

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use
import org.meshtastic.core.common.util.CommonUri
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.model.DeviceHardware
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import kotlin.coroutines.coroutineContext

/**
 * The iOS [FirmwareFileHandler]: the work the Android and desktop handlers do with java.io and java.util.zip, done with
 * Ktor and okio. Downloads and extracted images live in the app's temporary folder; zips are read with okio's [openZip]
 * under the same bounds as the JVM handlers ([MAX_ENTRIES], [MAX_EXTRACTED_BYTES]).
 *
 * USB updates and the UF2 maintenance flow need a mounted volume, which an iOS app cannot reach, so the destination
 * operations refuse (as the desktop handler does).
 */
@Suppress("TooManyFunctions")
class IosFirmwareFileHandler(private val client: HttpClient) : FirmwareFileHandler {
    private val fs = FileSystem.SYSTEM
    private val tempDir: Path = (NSTemporaryDirectory() + "meshtastic/firmware_update").toPath()

    override fun cleanupAllTemporaryFiles() {
        runCatching {
            fs.deleteRecursively(tempDir)
            fs.createDirectories(tempDir)
        }
            .onFailure { Logger.w(it) { "Failed to cleanup temp directory" } }
    }

    override suspend fun deleteFile(file: FirmwareArtifact) {
        if (!file.isTemporary) return
        val path = file.uri.toPathOrNull() ?: return
        withContext(ioDispatcher) { fs.delete(path, mustExist = false) }
    }

    override suspend fun checkUrlExists(url: String): Boolean = withContext(ioDispatcher) {
        try {
            client.head(url).status.isSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Logger.w(e) { "Failed to check URL existence: $url" }
            false
        }
    }

    override suspend fun fetchText(url: String): String? = withContext(ioDispatcher) {
        try {
            val response = client.get(url)
            if (response.status.isSuccess()) response.bodyAsText() else null
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            Logger.w(e) { "Failed to fetch text from: $url" }
            null
        }
    }

    override suspend fun downloadFile(url: String, fileName: String, onProgress: (Float) -> Unit): FirmwareArtifact? =
        withContext(ioDispatcher) {
            // fileName can come from a remote manifest, so it must name a file directly inside tempDir.
            if (fileName.isBlank() || '/' in fileName || fileName == "." || fileName == "..") {
                Logger.w { "Refusing a download name outside the temp directory: $fileName" }
                return@withContext null
            }
            fs.createDirectories(tempDir)
            val target = tempDir / fileName
            try {
                client.prepareGet(url).execute { response ->
                    if (!response.status.isSuccess()) {
                        Logger.w { "Download failed: ${response.status.value} for $url" }
                        return@execute null
                    }
                    val contentLength = response.contentLength() ?: -1L
                    val body = response.bodyAsChannel()
                    var total = 0L
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    fs.sink(target).buffer().use { sink ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = body.readAvailable(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            sink.write(buffer, 0, read)
                            total += read
                            if (contentLength > 0) onProgress(total.toFloat() / contentLength)
                        }
                    }
                    if (contentLength != -1L && total != contentLength) {
                        throw IOException("Incomplete download: expected $contentLength bytes, got $total")
                    }
                    target.toFirmwareArtifact()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                Logger.w(e) { "Download failed for $url" }
                fs.delete(target, mustExist = false)
                null
            }
        }

    override suspend fun getFileSize(file: FirmwareArtifact): Long = withContext(ioDispatcher) {
        file.uri.toPathOrNull()?.let { fs.metadataOrNull(it)?.size } ?: 0L
    }

    override suspend fun readBytes(artifact: FirmwareArtifact): ByteArray = withContext(ioDispatcher) {
        val path =
            artifact.uri.toPathOrNull() ?: throw IOException("Cannot resolve artifact to file: ${artifact.uri}")
        fs.read(path) { readByteArray() }
    }

    override suspend fun importFromUri(uri: CommonUri): FirmwareArtifact? = withContext(ioDispatcher) {
        val source = uri.toPathOrNull()?.takeIf { fs.exists(it) } ?: return@withContext null
        fs.createDirectories(tempDir)
        val dest = tempDir / "ota_firmware.bin"
        fs.delete(dest, mustExist = false)
        fs.copy(source, dest)
        dest.toFirmwareArtifact()
    }

    override suspend fun getDisplayName(uri: CommonUri): String? = uri.toPathOrNull()?.name?.takeIf { it.isNotBlank() }

    // An iOS app cannot reach a mounted UF2 volume: nothing to copy to, and every destination check refuses.
    override suspend fun copyToUri(source: FirmwareArtifact, destinationUri: CommonUri): Long =
        throw IOException("USB updates are not available on iOS")

    override suspend fun isRemovableDestination(destinationUri: CommonUri): Boolean = false

    override suspend fun readSiblingText(treeUri: CommonUri, fileName: String): String? = null

    override suspend fun createDocumentInTree(treeUri: CommonUri, fileName: String, mimeType: String): CommonUri? = null

    override suspend fun isDestinationReadable(destinationUri: CommonUri): Boolean = false

    override suspend fun extractFirmware(
        uri: CommonUri,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ): FirmwareArtifact? = withContext(ioDispatcher) {
        val zip = uri.toPathOrNull() ?: return@withContext null
        extractEntry(zip, hardware, fileExtension, preferredFilename)
    }

    override suspend fun extractFirmwareFromZip(
        zipFile: FirmwareArtifact,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ): FirmwareArtifact? = withContext(ioDispatcher) {
        val zip = zipFile.uri.toPathOrNull() ?: return@withContext null
        extractEntry(zip, hardware, fileExtension, preferredFilename)
    }

    override suspend fun extractZipEntries(artifact: FirmwareArtifact): Map<String, ByteArray> =
        withContext(ioDispatcher) {
            val path = artifact.uri.toPathOrNull() ?: throw IOException("Cannot resolve artifact: ${artifact.uri}")
            val zipFs = fs.openZip(path)
            val files = zipFs.listRecursively(ROOT).filter { zipFs.metadata(it).isRegularFile }.toList()
            require(files.size <= MAX_ENTRIES) { "Firmware archive has more than $MAX_ENTRIES entries" }
            var remaining = MAX_EXTRACTED_BYTES
            files.associate { entry ->
                val size = zipFs.metadata(entry).size ?: 0L
                require(size <= remaining) { "Firmware archive expands past the $MAX_EXTRACTED_BYTES-byte limit" }
                val bytes = zipFs.read(entry) { readByteArray() }
                remaining -= bytes.size
                entry.toString().removePrefix("/") to bytes
            }
        }

    /**
     * Copies the firmware image for [hardware] out of [zip] into the temp folder: exactly [preferredFilename] when one
     * is given, otherwise the matching entry with the shortest name (the canonical image when a bundle carries
     * variants), as the JVM handlers choose. A corrupt archive or one past the limits gives null, so retrieval moves to
     * its fallbacks.
     */
    private fun extractEntry(
        zip: Path,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ): FirmwareArtifact? {
        val target = hardware.effectiveTarget
        if (target.isEmpty() && preferredFilename == null) return null
        return try {
            val zipFs = fs.openZip(zip)
            val files = zipFs.listRecursively(ROOT).filter { zipFs.metadata(it).isRegularFile }.toList()
            require(files.size <= MAX_ENTRIES) { "Firmware archive has more than $MAX_ENTRIES entries" }
            val chosen =
                if (preferredFilename != null) {
                    files.firstOrNull { it.name.lowercase() == preferredFilename.lowercase() }
                } else {
                    files
                        .filter { entry ->
                            val name = entry.toString().removePrefix("/").lowercase()
                            isValidFirmwareFile(name, target.lowercase(), fileExtension)
                        }
                        .minByOrNull { it.toString().length }
                } ?: return null
            val size = zipFs.metadata(chosen).size ?: 0L
            require(size <= MAX_EXTRACTED_BYTES) { "Firmware entry expands past the $MAX_EXTRACTED_BYTES-byte limit" }
            fs.createDirectories(tempDir)
            // Only the last path segment is kept, so an entry name cannot write outside the temp folder.
            val out = tempDir / chosen.name.lowercase()
            zipFs.source(chosen).use { source -> fs.write(out) { writeAll(source) } }
            out.toFirmwareArtifact()
        } catch (e: IOException) {
            Logger.w(e) { "Failed to extract firmware" }
            null
        } catch (e: IllegalArgumentException) {
            Logger.w(e) { "Firmware archive refused" }
            null
        }
    }

    private fun Path.toFirmwareArtifact(): FirmwareArtifact = FirmwareArtifact(
        uri = CommonUri.parse(NSURL.fileURLWithPath(toString()).absoluteString ?: "file://$this"),
        fileName = name,
        isTemporary = true,
    )

    /** The local file behind a `file://` URI (as the document pickers and this handler produce), or null. */
    private fun CommonUri.toPathOrNull(): Path? {
        val url = NSURL.URLWithString(toString()) ?: return null
        if (!url.isFileURL()) return null
        return url.path?.toPath()
    }

    private companion object {
        val ROOT = "/".toPath()
        const val DOWNLOAD_BUFFER_SIZE = 8192

        // The JVM handlers' bounds (ZipExtraction.kt): a release archive holds a few hundred entries, and a firmware
        // image or a Nordic DFU package is a few MB.
        const val MAX_ENTRIES = 4096
        const val MAX_EXTRACTED_BYTES = 96L * 1024 * 1024
    }
}
