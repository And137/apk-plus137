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

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import co.touchlab.kermit.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.firmware_update_stop
import org.meshtastic.core.resources.getStringSuspend
import org.meshtastic.core.resources.import_label
import org.meshtastic.core.resources.play
import org.meshtastic.core.resources.ringtone_file_empty
import org.meshtastic.core.resources.ringtone_import_error
import org.meshtastic.core.resources.ringtone_imported
import org.meshtastic.core.ui.icon.FolderOpen
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.PlayArrow
import org.meshtastic.core.ui.icon.Stop
import org.meshtastic.core.ui.util.rememberOpenFileLauncher
import org.meshtastic.core.ui.util.rememberShowToast
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfURL

private const val MAX_RINGTONE_SIZE = 230

/** Imports an RTTTL file into the ringtone field and plays the field's tune, which iOS has no player for. */
@Suppress("ModifierMissing") // The expect declaration has no modifier.
@Composable
actual fun RingtoneTrailingIcon(ringtoneInput: String, onRingtoneImported: (String) -> Unit, enabled: Boolean) {
    val onImported by rememberUpdatedState(onRingtoneImported)
    val showToast = rememberShowToast()
    val scope = rememberCoroutineScope()
    val playing by RtttlPlayer.playing.collectAsState()
    // Leaving the screen must not leave the tune playing.
    DisposableEffect(Unit) { onDispose { RtttlPlayer.stop() } }
    val openFile = rememberOpenFileLauncher { uri ->
        val url = uri?.toString()?.let { NSURL.URLWithString(it) } ?: return@rememberOpenFileLauncher
        scope.launch {
            val text = readText(url)
            when {
                text == null ->
                    showToast(getStringSuspend(Res.string.ringtone_import_error, url.lastPathComponent ?: ""))

                text.isBlank() -> showToast(getStringSuspend(Res.string.ringtone_file_empty))

                else -> {
                    onImported(text.trim().take(MAX_RINGTONE_SIZE))
                    showToast(getStringSuspend(Res.string.ringtone_imported))
                }
            }
        }
    }

    Row {
        IconButton(onClick = { openFile("*/*") }, enabled = enabled) {
            Icon(MeshtasticIcons.FolderOpen, contentDescription = stringResource(Res.string.import_label))
        }
        if (playing) {
            IconButton(onClick = { RtttlPlayer.stop() }) {
                Icon(MeshtasticIcons.Stop, contentDescription = stringResource(Res.string.firmware_update_stop))
            }
        } else {
            IconButton(onClick = { RtttlPlayer.play(ringtoneInput) }, enabled = enabled) {
                Icon(MeshtasticIcons.PlayArrow, contentDescription = stringResource(Res.string.play))
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun readText(url: NSURL): String? = runCatching {
    NSString.stringWithContentsOfURL(url, encoding = NSUTF8StringEncoding, error = null)
}
    .onFailure { Logger.e(it) { "Error importing ringtone" } }
    .getOrNull()
