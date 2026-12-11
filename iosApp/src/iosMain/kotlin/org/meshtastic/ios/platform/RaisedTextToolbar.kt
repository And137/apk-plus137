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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.unit.dp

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
    val clearance = with(LocalDensity.current) { FIELD_CLEARANCE.toPx() }
    val raised = remember(platform, clearance) { RaisedTextToolbar(platform, clearance) }
    CompositionLocalProvider(LocalTextToolbar provides raised, content = content)
}

private class RaisedTextToolbar(private val platform: TextToolbar, private val clearance: Float) :
    TextToolbar by platform {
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

    // One line up was not enough: the text field's own top padding and border sit above the text line, so on a 6.1"
    // iPhone the menu still covered the field's frame. The extra clearance clears both.
    private fun Rect.raised(): Rect = translate(0f, -(height + clearance))
}

/** Room above the text line for the field's top padding and border, so the edit menu sits clear of the frame. */
private val FIELD_CLEARANCE = 16.dp
