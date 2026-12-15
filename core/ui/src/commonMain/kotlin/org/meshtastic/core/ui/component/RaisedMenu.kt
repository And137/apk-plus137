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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.unit.dp

/** Set by the iOS host: its text edit menu lands on the text of a state-based field instead of above it. */
@Suppress("CompositionLocalAllowlist")
val LocalRaiseTextMenu = compositionLocalOf { false }

private val MENU_RAISE = 60.dp

/**
 * Moves the edit menu ("Select all", "Paste"…) of the fields inside [content] up by [MENU_RAISE] when the host asked
 * for it. Everything else is passed straight to the platform toolbar: the menu is shown and hidden exactly as before,
 * so only the position changes.
 */
@Composable
fun RaisedTextMenu(content: @Composable () -> Unit) {
    val platform = LocalTextToolbar.current
    val raise = LocalRaiseTextMenu.current
    val density = LocalDensity.current
    val toolbar =
        remember(platform, raise, density) {
            if (!raise) platform else RaisedTextToolbar(platform, with(density) { MENU_RAISE.toPx() })
        }
    CompositionLocalProvider(LocalTextToolbar provides toolbar, content = content)
}

private class RaisedTextToolbar(private val platform: TextToolbar, private val raisePx: Float) :
    TextToolbar by platform {
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = platform.showMenu(
        rect = rect.translate(0f, -raisePx),
        onCopyRequested = onCopyRequested,
        onPasteRequested = onPasteRequested,
        onCutRequested = onCutRequested,
        onSelectAllRequested = onSelectAllRequested,
    )
}
