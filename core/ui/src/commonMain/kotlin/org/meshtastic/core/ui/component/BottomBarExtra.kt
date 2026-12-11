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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * apk-plus137: extra content for the navigation (the multi-node card buttons on Android): under the tab icons in the
 * phone's bottom bar, or under the tabs in a tablet's navigation rail. The Boolean is true for the rail, whose layout
 * is vertical. Null keeps the stock navigation.
 */
@Suppress("CompositionLocalAllowlist") // a slot the Android and iOS apps fill; desktop leaves it empty
val LocalBottomBarExtra = staticCompositionLocalOf<(@Composable (Modifier, Boolean) -> Unit)?> { null }

/**
 * apk-plus137: true when [LocalBottomBarExtra] in the phone's bottom bar reaches down into the bottom system inset by
 * itself, so the bar leaves that inset to it instead of padding the whole bar above it. iOS sets it: its card buttons
 * fill the strip under the home indicator and follow the screen's rounded corners. False keeps the stock padding.
 */
@Suppress("CompositionLocalAllowlist")
val LocalBottomBarExtraFillsBottomInset = staticCompositionLocalOf { false }

/**
 * apk-plus137: whether the on-screen keyboard is open, when the platform tracks it itself. Null (default) reads
 * `WindowInsets.ime`. iOS sets it from UIKit's keyboard notifications: after a rotation Compose's ime inset could stay
 * at the keyboard's height although the keyboard was gone, which left an empty strip and hid the bottom bar.
 */
@Suppress("CompositionLocalAllowlist")
val LocalKeyboardOpen = compositionLocalOf<Boolean?> { null }
