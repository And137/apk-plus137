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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.stringResource
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.keyboard_done
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSValue
import platform.UIKit.CGRectValue
import platform.UIKit.UIApplication
import platform.UIKit.UIKeyboardDidShowNotification
import platform.UIKit.UIKeyboardFrameEndUserInfoKey
import platform.UIKit.UIKeyboardType
import platform.UIKit.UIKeyboardTypeASCIICapableNumberPad
import platform.UIKit.UIKeyboardTypeDecimalPad
import platform.UIKit.UIKeyboardTypeNumberPad
import platform.UIKit.UIKeyboardTypePhonePad
import platform.UIKit.UIKeyboardWillChangeFrameNotification
import platform.UIKit.UIKeyboardWillHideNotification
import platform.UIKit.UIScreen
import platform.UIKit.UITextInputTraitsProtocol
import platform.UIKit.UIView
import platform.UIKit.UIWindow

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
    private val _needsDoneBar = MutableStateFlow(false)

    /**
     * True while the keyboard shown has no Return key: iOS number, decimal and phone pads have none, whatever the field
     * asks for, so a position, a number or a key typed on one could not be confirmed or closed. The app draws a Done
     * bar above the keyboard then ([KeyboardDoneBar]).
     */
    val needsDoneBar: StateFlow<Boolean> = _needsDoneBar.asStateFlow()

    /** Points of the screen the keyboard covers from the bottom; 0 when it is hidden or floating. */
    val height: StateFlow<Double> = _height.asStateFlow()

    private var started = false

    /** Starts listening; main thread, idempotent. */
    fun start() {
        if (started) return
        started = true
        val center = NSNotificationCenter.defaultCenter
        val queue = NSOperationQueue.mainQueue
        center.addObserverForName(UIKeyboardWillHideNotification, null, queue) { _ ->
            _height.value = 0.0
            _needsDoneBar.value = false
        }
        // After the keyboard is up the focused field is the first responder, and its traits say which keyboard it is.
        center.addObserverForName(UIKeyboardDidShowNotification, null, queue) { _ -> refreshDoneBar() }
        center.addObserverForName(UIKeyboardWillChangeFrameNotification, null, queue) { note ->
            val frame = note?.userInfo?.get(UIKeyboardFrameEndUserInfoKey) as? NSValue ?: return@addObserverForName
            val (keyboardTop, keyboardBottom) = frame.CGRectValue.useContents { origin.y to origin.y + size.height }
            val screenHeight = UIScreen.mainScreen.bounds.useContents { size.height }
            // In screen coordinates. Only a keyboard docked to the bottom edge pushes the app up; one moved off screen
            // covers nothing, and a floating or split iPad keyboard leaves the app its full height.
            val docked = keyboardBottom >= screenHeight - DOCKED_TOLERANCE
            _height.value = if (docked) (screenHeight - keyboardTop).coerceIn(0.0, screenHeight) else 0.0
            refreshDoneBar()
        }
    }

    private fun refreshDoneBar() {
        val type = firstResponderKeyboardType()
        _needsDoneBar.value = type != null && type in KEYBOARD_TYPES_WITHOUT_RETURN
    }
}

/** The pads that have no Return key. */
private val KEYBOARD_TYPES_WITHOUT_RETURN =
    setOf(
        UIKeyboardTypeNumberPad,
        UIKeyboardTypeDecimalPad,
        UIKeyboardTypePhonePad,
        UIKeyboardTypeASCIICapableNumberPad,
    )

/** The keyboard type of the view that is the first responder in any of the app's windows, or null if there is none. */
private fun firstResponderKeyboardType(): UIKeyboardType? {
    val windows = UIApplication.sharedApplication.windows.filterIsInstance<UIWindow>()
    for (window in windows) {
        val responder = findFirstResponder(window) ?: continue
        return (responder as? UITextInputTraitsProtocol)?.keyboardType
    }
    return null
}

private fun findFirstResponder(view: UIView): UIView? =
    if (view.isFirstResponder()) {
        view
    } else {
        view.subviews.firstNotNullOfOrNull { child -> (child as? UIView)?.let(::findFirstResponder) }
    }

/** Points a keyboard frame may end above the screen's bottom edge and still count as docked. */
private const val DOCKED_TOLERANCE = 1.0

/** The keyboard's height as a smoothly animated padding, like the system keyboard's own slide. */
@Composable
fun rememberKeyboardPadding(): State<Dp> {
    val height = IosKeyboard.height.collectAsState()
    return animateDpAsState(height.value.dp, label = "keyboard")
}

/**
 * A bar with a Done button, drawn right above a keyboard that has no Return key (see [IosKeyboard.needsDoneBar]). It
 * closes the keyboard and applies what was typed, as the Done key of a text keyboard does.
 */
@Composable
fun KeyboardDoneBar(modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    Surface(modifier = modifier.fillMaxWidth().height(DONE_BAR_HEIGHT), tonalElevation = DONE_BAR_ELEVATION) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { focusManager.clearFocus(force = true) }) {
                Text(stringResource(Res.string.keyboard_done))
            }
        }
    }
}

/** Height of the Done bar; the app leaves this much room above the keyboard while it shows. */
val DONE_BAR_HEIGHT = 44.dp

private val DONE_BAR_ELEVATION = 3.dp
