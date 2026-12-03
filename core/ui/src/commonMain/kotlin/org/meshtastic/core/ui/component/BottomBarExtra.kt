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
 * apk-plus137: extra content for the navigation (the multi-node card buttons on Android): under the tab icons in the
 * phone's bottom bar, or under the tabs in a tablet's navigation rail. The Boolean is true for the rail, whose layout
 * is vertical. Null keeps the stock navigation.
 */
@Suppress("CompositionLocalAllowlist") // a slot the Android app fills; desktop and iOS leave it empty
val LocalBottomBarExtra = staticCompositionLocalOf<(@Composable (Modifier, Boolean) -> Unit)?> { null }
