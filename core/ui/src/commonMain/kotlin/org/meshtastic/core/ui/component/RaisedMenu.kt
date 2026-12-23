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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.dp
import co.touchlab.kermit.Logger
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Set by the iOS host: its text edit menu lands on the text of a state-based field instead of above it. */
@Suppress("CompositionLocalAllowlist")
val LocalRaiseTextMenu = compositionLocalOf { false }

private val MENU_RAISE = 60.dp
private val MENU_QUIET = 1.seconds

/**
 * Moves the edit menu ("Select all", "Paste"…) of the fields inside [content] up by [MENU_RAISE] when the host asked
 * for it. Everything else is passed straight to the platform toolbar: the menu is shown and hidden exactly as before,
 * so only the position changes.
 */
@Composable
fun RaisedTextMenu(text: CharSequence? = null, focused: Boolean = false, content: @Composable () -> Unit) {
    val platform = LocalTextToolbar.current
    val raise = LocalRaiseTextMenu.current
    val density = LocalDensity.current
    val toolbar =
        remember(platform, raise, density) {
            if (!raise) platform else RaisedTextToolbar(platform, with(density) { MENU_RAISE.toPx() })
        }
    // iOS: once a tap marks the menu open, Compose shows it again on every move of the field — dozens of times while
    // the keyboard comes up or the field grows — so it popped up over the text by itself as writing began. Typing and
    // focusing quiet it for a moment; a long press or double tap on still text still opens it.
    if (toolbar is RaisedTextToolbar && text != null) {
        DisposableEffect(focused) {
            if (focused) toolbar.quiet()
            onDispose {}
        }
        var lastText by remember { mutableStateOf(text.toString()) }
        DisposableEffect(text) {
            val now = text.toString()
            if (now != lastText) {
                lastText = now
                toolbar.quiet()
            }
            onDispose {}
        }
    }
    CompositionLocalProvider(LocalTextToolbar provides toolbar, content = content)
}

private class RaisedTextToolbar(private val platform: TextToolbar, private val raisePx: Float) :
    TextToolbar by platform {
    private var quietUntil: TimeMark = TimeSource.Monotonic.markNow()

    /** Hides the menu and keeps it from coming back for [MENU_QUIET]. */
    fun quiet() {
        quietUntil = TimeSource.Monotonic.markNow() + MENU_QUIET
        if (platform.status == TextToolbarStatus.Shown) platform.hide()
    }

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        // Diagnostic for the iOS link log: a menu that lands on the text without this line was not shown through here.
        Logger.d { "TextMenu: raised edit menu from y=${rect.top.toInt()} by ${raisePx.toInt()} px" }
        platform.showMenu(
            rect = rect.translate(0f, -raisePx),
            onCopyRequested = onCopyRequested,
            onPasteRequested = onPasteRequested,
            onCutRequested = onCutRequested,
            onSelectAllRequested = onSelectAllRequested,
        )
    }

    // The overload with autofill is what the iOS state-based fields call, and iOS drops a menu moved off the field
    // (it never showed), so this one goes through unmoved; only logged for the iOS link log.
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) {
        // A menu for selected text (it offers Copy) is always asked for; the one that popped up by itself was the
        // caret's.
        if (onCopyRequested == null && !quietUntil.hasPassedNow()) {
            Logger.d { "TextMenu: edit menu (autofill) at y=${rect.top.toInt()} held back while typing" }
            if (platform.status == TextToolbarStatus.Shown) platform.hide()
            return
        }
        Logger.d { "TextMenu: edit menu (autofill) at y=${rect.top.toInt()}" }
        platform.showMenu(
            rect = rect,
            onCopyRequested = onCopyRequested,
            onPasteRequested = onPasteRequested,
            onCutRequested = onCutRequested,
            onSelectAllRequested = onSelectAllRequested,
            onAutofillRequested = onAutofillRequested,
        )
    }
}
