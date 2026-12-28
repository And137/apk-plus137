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
package org.meshtastic.feature.settings.debugging

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.common.log.IosLogBuffer
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.debug_app_logs_capture
import org.meshtastic.core.ui.component.SwitchListItem

// iOS has no logcat to read; the app keeps its own Kermit output in IosLogBuffer while capture is on.
actual fun captureAppLogcat(): String = IosLogBuffer.snapshot()

@Composable
actual fun AppLogCaptureSwitch(onChange: () -> Unit) {
    var capturing by remember { mutableStateOf(IosLogBuffer.isCapturing) }
    SwitchListItem(
        checked = capturing,
        text = stringResource(Res.string.debug_app_logs_capture),
        // A debug build always captures.
        enabled = !IosLogBuffer.alwaysOn,
        onClick = {
            IosLogBuffer.setCapture(!capturing)
            capturing = IosLogBuffer.isCapturing
            onChange()
        },
    )
}
