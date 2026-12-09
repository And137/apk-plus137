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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import org.meshtastic.core.model.Node
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.ic_meshtastic
import org.meshtastic.core.resources.navigate_back
import org.meshtastic.core.ui.icon.ArrowBack
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.theme.LocalEventTheme

/** Alpha for the ambient event accent wash over the app bar — subtle enough to keep title text legible. */
private const val EVENT_ACCENT_ALPHA = 0.12f

/** Height of the event brand rule under the app bar. A hairline: brand presence without stealing vertical space. */
private val EVENT_BRAND_RULE_HEIGHT = 3.dp

/**
 * apk-plus137: true asks [MainAppBar] for a slimmer bar: [COMPACT_BAR_HEIGHT] (below the iOS navigation bar's 44pt)
 * instead of 64dp, starting [COMPACT_STATUS_TRIM] above the bottom of the status bar inset. iOS sets it: an iPhone's
 * top inset (59pt with a Dynamic Island) includes a margin under the island, so the bar's content can start right under
 * it. False keeps the stock bar.
 */
@Suppress("CompositionLocalAllowlist")
val LocalCompactTopBar = staticCompositionLocalOf { false }

/**
 * apk-plus137: the height for a screen's own [TopAppBar], slimmer when [LocalCompactTopBar] asks for it. [textOnly] is
 * for bars that hold only a title and 24dp icons (the conversation bars): without the taller node chip they can be
 * slimmer still, so their icons reach the island's bottom edge as the chip does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@ReadOnlyComposable
fun compactTopBarHeight(textOnly: Boolean = false): Dp = when {
    !LocalCompactTopBar.current -> TopAppBarDefaults.TopAppBarExpandedHeight
    textOnly -> COMPACT_TEXT_BAR_HEIGHT
    else -> COMPACT_BAR_HEIGHT
}

/** apk-plus137: the window insets for a screen's own [TopAppBar], starting higher when [LocalCompactTopBar] asks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun compactTopBarInsets(): WindowInsets {
    if (!LocalCompactTopBar.current) return TopAppBarDefaults.windowInsets
    val statusTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    // Only a tall inset (notch or Dynamic Island) has room under the cut-out to start the bar higher. An iPad's or an
    // iPhone SE's 20-24pt inset is the status text itself, so trimming it put the title over the clock.
    val trim = if (statusTop >= CUTOUT_STATUS_INSET) COMPACT_STATUS_TRIM else 0.dp
    return WindowInsets(top = statusTop - trim)
}

private val COMPACT_BAR_HEIGHT = 40.dp
private val COMPACT_STATUS_TRIM = 17.dp

/**
 * Status bar insets from this height up belong to a notch or Dynamic Island (44-62pt); below it, iPad and iPhone SE.
 */
private val CUTOUT_STATUS_INSET = 40.dp

// A title and 24dp icons centred in 30pt from 42pt (centre 57pt): the title's capitals start right at the island's
// bottom edge, as the node chip does in the 40pt bar (checked on an iPhone 15 Pro Max).
private val COMPACT_TEXT_BAR_HEIGHT = 30.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MainAppBar(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String? = null,
    ourNode: Node?,
    showNodeChip: Boolean,
    canNavigateUp: Boolean,
    onNavigateUp: () -> Unit,
    onClickChip: (Node) -> Unit,
    // Trailing slot: a @Composable content lambda, not an event handler (detekt LambdaParameterEventTrailing).
    actions: @Composable () -> Unit,
) {
    // Ambient event theming: when connected to event firmware (and not opted out), tint the bar with a faint wash of
    // the edition's accent color. Gated with the app-wide fonts via LocalEventTheme / the "Use event theme" toggle.
    val eventTheme = LocalEventTheme.current
    val accent = eventTheme?.accent
    val colors =
        if (accent != null) {
            TopAppBarDefaults.topAppBarColors(
                containerColor =
                accent.copy(alpha = EVENT_ACCENT_ALPHA).compositeOver(MaterialTheme.colorScheme.surface),
            )
        } else {
            TopAppBarDefaults.topAppBarColors()
        }
    val titleSlot: @Composable () -> Unit = {
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLargeEmphasized,
        )
    }
    val subtitleSlot: @Composable () -> Unit = {
        subtitle?.let {
            Text(
                text = it,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val navigationIconSlot: @Composable () -> Unit =
        if (canNavigateUp) {
            {
                IconButton(onClick = onNavigateUp) {
                    Icon(
                        imageVector = MeshtasticIcons.ArrowBack,
                        contentDescription = stringResource(Res.string.navigate_back),
                    )
                }
            }
        } else {
            // The Meshtastic logo is never swapped for event branding — the app's identity stays put. Event
            // firmware is surfaced on the Connections screen instead (EventFirmwareCard).
            { Icon(imageVector = vectorResource(Res.drawable.ic_meshtastic), contentDescription = null) }
        }
    val actionsSlot: @Composable RowScope.() -> Unit = {
        TopBarActions(ourNode = ourNode, showNodeChip = showNodeChip, actions = actions, onClickChip = onClickChip)
    }
    Column(modifier = modifier) {
        if (LocalCompactTopBar.current) {
            // apk-plus137: iOS asks for a slimmer bar that starts right under the Dynamic Island. Without the node
            // chip and a subtitle (settings screens) it holds only a title and icons, so it takes the text-only
            // height, as the conversation bars do, and its title reaches the island's bottom edge too.
            TopAppBar(
                title = titleSlot,
                subtitle = subtitleSlot,
                navigationIcon = navigationIconSlot,
                actions = actionsSlot,
                expandedHeight = compactTopBarHeight(textOnly = !showNodeChip && subtitle == null),
                windowInsets = compactTopBarInsets(),
                colors = colors,
            )
        } else {
            // The stock call, without expandedHeight and windowInsets: passing them (even at their default values)
            // made desktop crash at connect with "visitSubtreeIf called on an unattached node" (from 137.20 on).
            TopAppBar(
                title = titleSlot,
                subtitle = subtitleSlot,
                navigationIcon = navigationIconSlot,
                actions = actionsSlot,
                colors = colors,
            )
        }
        EventPaletteStrip(palette = eventTheme?.palette.orEmpty(), height = EVENT_BRAND_RULE_HEIGHT)
    }
}

@Composable
private fun TopBarActions(
    ourNode: Node?,
    showNodeChip: Boolean,
    actions: @Composable () -> Unit,
    onClickChip: (Node) -> Unit,
) {
    AnimatedVisibility(visible = showNodeChip, enter = fadeIn(), exit = fadeOut()) {
        ourNode?.let { node ->
            NodeChip(modifier = Modifier.padding(horizontal = 16.dp), node = node, onClick = onClickChip)
        }
    }

    actions()
}
