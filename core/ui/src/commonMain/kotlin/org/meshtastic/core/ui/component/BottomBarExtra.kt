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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * apk-plus137: extra content for the bottom navigation bar, drawn above the tab icons in the same bar (the multi-node
 * card buttons on Android). Null keeps the stock bar. Only the phone-width bottom bar shows it.
 */
@Suppress("CompositionLocalAllowlist") // a slot the Android app fills; desktop and iOS leave it empty
val LocalBottomBarExtra = staticCompositionLocalOf<(@Composable (Modifier) -> Unit)?> { null }
