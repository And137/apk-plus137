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
package org.meshtastic.ios.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar

/**
 * Puts the text edit menu (Paste, Select All, ...) above the text instead of on it.
 *
 * On iOS the menu Compose asks for landed over the text it was for, hiding what was being edited (first seen in the
 * message field). This hands the platform toolbar the same rect moved up by its own height, so the menu iOS places
 * against it clears the text line.
 */
@Composable
fun ProvideRaisedTextToolbar(content: @Composable () -> Unit) {
    val platform = LocalTextToolbar.current
    val raised = remember(platform) { RaisedTextToolbar(platform) }
    CompositionLocalProvider(LocalTextToolbar provides raised, content = content)
}

private class RaisedTextToolbar(private val platform: TextToolbar) : TextToolbar by platform {
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = platform.showMenu(rect.raised(), onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested)

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) = platform.showMenu(
        rect.raised(),
        onCopyRequested,
        onPasteRequested,
        onCutRequested,
        onSelectAllRequested,
        onAutofillRequested,
    )

    private fun Rect.raised(): Rect = translate(0f, -height)
}
