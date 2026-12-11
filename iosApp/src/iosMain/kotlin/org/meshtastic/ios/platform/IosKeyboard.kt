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

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSValue
import platform.UIKit.CGRectValue
import platform.UIKit.UIKeyboardFrameEndUserInfoKey
import platform.UIKit.UIKeyboardWillChangeFrameNotification
import platform.UIKit.UIKeyboardWillHideNotification
import platform.UIKit.UIScreen

/**
 * The on-screen keyboard's height over the app, taken straight from UIKit's keyboard notifications.
 *
 * Compose's own ime inset could stay at the keyboard's height after a rotation (landscape to portrait with the keyboard
 * open): UIKit hid the keyboard, but the inset did not drop, which left an empty strip that could not be closed and
 * kept the bottom bar hidden. UIKit always reports the hide and every frame change, rotations included.
 */
@OptIn(ExperimentalForeignApi::class)
object IosKeyboard {
    private val _height = MutableStateFlow(0.0)

    /** Points of the screen the keyboard covers from the bottom; 0 when it is hidden or floating. */
    val height: StateFlow<Double> = _height.asStateFlow()

    private var started = false

    /** Starts listening; main thread, idempotent. */
    fun start() {
        if (started) return
        started = true
        val center = NSNotificationCenter.defaultCenter
        val queue = NSOperationQueue.mainQueue
        center.addObserverForName(UIKeyboardWillHideNotification, null, queue) { _ -> _height.value = 0.0 }
        center.addObserverForName(UIKeyboardWillChangeFrameNotification, null, queue) { note ->
            val frame = note?.userInfo?.get(UIKeyboardFrameEndUserInfoKey) as? NSValue ?: return@addObserverForName
            val (keyboardTop, keyboardBottom) = frame.CGRectValue.useContents { origin.y to origin.y + size.height }
            val screenHeight = UIScreen.mainScreen.bounds.useContents { size.height }
            // In screen coordinates. Only a keyboard docked to the bottom edge pushes the app up; one moved off screen
            // covers nothing, and a floating or split iPad keyboard leaves the app its full height.
            val docked = keyboardBottom >= screenHeight - DOCKED_TOLERANCE
            _height.value = if (docked) (screenHeight - keyboardTop).coerceIn(0.0, screenHeight) else 0.0
        }
    }
}

/** Points a keyboard frame may end above the screen's bottom edge and still count as docked. */
private const val DOCKED_TOLERANCE = 1.0

/** The keyboard's height as a smoothly animated padding, like the system keyboard's own slide. */
@Composable
fun rememberKeyboardPadding(): State<Dp> {
    val height = IosKeyboard.height.collectAsState()
    return animateDpAsState(height.value.dp, label = "keyboard")
}
