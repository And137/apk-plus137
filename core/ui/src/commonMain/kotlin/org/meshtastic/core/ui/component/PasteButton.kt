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
package org.meshtastic.core.ui.component

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.remote_shell_menu_paste
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.Paste
import org.meshtastic.core.ui.util.plainText

/**
 * Whether manual-entry fields show an explicit Paste button. The iOS text selection menu does not reliably offer Paste
 * (empty, numeric and secure fields), so the iOS app turns this on; Android and desktop keep the system menu.
 */
@Suppress("CompositionLocalAllowlist")
val LocalShowPasteButton = compositionLocalOf { false }

/**
 * Icon button that reads the clipboard text, with surrounding whitespace removed, and hands it to [onPaste]. It is
 * meant for a text field's trailing slot, so it takes no extra room in the layout; it is only composed where
 * [LocalShowPasteButton] is on.
 */
@Composable
fun PasteIconButton(enabled: Boolean, onPaste: (String) -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    IconButton(
        onClick = { scope.launch { clipboard.getClipEntry()?.plainText()?.trim()?.let(onPaste) } },
        enabled = enabled,
        modifier = modifier,
    ) {
        Icon(
            imageVector = MeshtasticIcons.Paste,
            contentDescription = stringResource(Res.string.remote_shell_menu_paste),
        )
    }
}

/** The paste icon for a trailing slot, or null where the platform's own edit menu is enough or the field is idle. */
@Composable
@ReadOnlyComposable
fun pasteTrailingIcon(visible: Boolean, enabled: Boolean, onPaste: (String) -> Unit): (@Composable () -> Unit)? =
    if (visible && LocalShowPasteButton.current) {
        { PasteIconButton(enabled = enabled, onPaste = onPaste) }
    } else {
        null
    }
