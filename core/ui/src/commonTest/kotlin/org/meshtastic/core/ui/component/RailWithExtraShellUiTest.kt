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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.meshtastic.core.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RailWithExtraShellUiTest {

    // apk-plus137 137.14 test build: card buttons that fill their width made the rail take the whole screen on a
    // tablet, leaving the app content no room. The rail must stay narrow and the content get the rest.
    @Test
    fun fillWidthExtraKeepsTheRailNarrow() = runComposeUiTest {
        setContent {
            AppTheme {
                RailWithExtraShell(
                    selected = null,
                    onSelect = {},
                    tabIcon = { _, _ -> },
                    extra = { modifier, _ ->
                        Column(modifier) { Box(Modifier.fillMaxWidth().height(30.dp).testTag("card")) }
                    },
                    content = { Box(Modifier.fillMaxSize().testTag("content")) },
                )
            }
        }

        val rootWidth = onRoot().fetchSemanticsNode().size.width
        val contentWidth = onNodeWithTag("content").fetchSemanticsNode().size.width
        val cardWidth = onNodeWithTag("card").fetchSemanticsNode().size.width
        assertTrue(contentWidth > rootWidth / 2, "content got $contentWidth of $rootWidth px")
        assertTrue(cardWidth < rootWidth / 4, "card button is $cardWidth of $rootWidth px")
    }
}
