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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.DeviceType
import org.meshtastic.core.model.MeshActivity
import org.meshtastic.core.navigation.ContactsRoute
import org.meshtastic.core.navigation.MultiBackstack
import org.meshtastic.core.navigation.NodesRoute
import org.meshtastic.core.navigation.TopLevelDestination
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.connected
import org.meshtastic.core.resources.connecting
import org.meshtastic.core.resources.device_sleeping
import org.meshtastic.core.resources.disconnected
import org.meshtastic.core.resources.node_restarting
import org.meshtastic.core.resources.reconnecting
import org.meshtastic.core.ui.navigation.icon
import org.meshtastic.core.ui.viewmodel.UIViewModel

/**
 * Shared adaptive navigation shell using [NavigationSuiteScaffold].
 *
 * This implementation uses the [MultiBackstack] state holder to manage independent histories for each tab, aligning
 * with Navigation 3 best practices for state preservation during tab switching.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeshtasticNavigationSuite(
    multiBackstack: MultiBackstack,
    uiViewModel: UIViewModel,
    modifier: Modifier = Modifier,
    /**
     * apk-plus137: hide the bottom bar while the on-screen keyboard is open. iOS sets it: its app ends where the
     * keyboard begins, so the bar would otherwise ride above the keyboard and take room from the conversation.
     */
    hideBottomBarWithKeyboard: Boolean = false,
    content: @Composable () -> Unit,
) {
    val adaptiveInfo = currentWindowAdaptiveInfoV2()

    val currentTabRoute = multiBackstack.currentTabRoute
    val topLevelDestination = TopLevelDestination.fromNavKey(currentTabRoute)

    val adaptiveLayoutType =
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(adaptiveInfo).coerceNavigationType()
    // isImeVisible is not in common Compose; a keyboard of any height counts as open.
    val keyboardOpen = LocalKeyboardOpen.current ?: (WindowInsets.ime.getBottom(LocalDensity.current) > 0)
    val hideBar = hideBottomBarWithKeyboard && adaptiveLayoutType == NavigationSuiteType.NavigationBar && keyboardOpen
    val layoutType = if (hideBar) NavigationSuiteType.None else adaptiveLayoutType
    val showLabels = layoutType == NavigationSuiteType.NavigationRail

    val extra = LocalBottomBarExtra.current
    val onSelect: (TopLevelDestination) -> Unit = {
        handleNavigation(it, topLevelDestination, multiBackstack, uiViewModel)
    }
    // One movable content for both layouts, so switching between them keeps the screen's state.
    val stableContent = remember(content) { movableContentOf(content) }
    val tabIcon = rememberTabIcon(uiViewModel)
    when {
        extra != null && adaptiveLayoutType == NavigationSuiteType.NavigationBar ->
            CompactNavigationBarShell(
                selected = topLevelDestination,
                onSelect = onSelect,
                tabIcon = tabIcon,
                extra = extra,
                showBar = !hideBar,
                modifier = modifier,
                content = stableContent,
            )

        extra != null && layoutType == NavigationSuiteType.NavigationRail ->
            RailWithExtraShell(
                selected = topLevelDestination,
                onSelect = onSelect,
                tabIcon = tabIcon,
                extra = extra,
                modifier = modifier,
                content = stableContent,
            )

        else ->
            NavigationSuiteScaffold(
                modifier = modifier,
                layoutType = layoutType,
                navigationSuiteItems = {
                    TopLevelDestination.entries.forEach { destination ->
                        val isSelected = destination == topLevelDestination
                        item(
                            selected = isSelected,
                            onClick = { onSelect(destination) },
                            icon = { tabIcon(destination, isSelected) },
                            label =
                            if (showLabels) {
                                { Text(stringResource(destination.label)) }
                            } else {
                                null
                            },
                        )
                    }
                },
            ) {
                Row { stableContent() }
            }
    }
}

/** The icon of each tab, with the live connection state and unread badge it shows. */
@Composable
private fun rememberTabIcon(uiViewModel: UIViewModel): @Composable (TopLevelDestination, Boolean) -> Unit {
    val connectionState by uiViewModel.connectionState.collectAsStateWithLifecycle()
    val nodeRestartExpected by uiViewModel.nodeRestartExpected.collectAsStateWithLifecycle()
    val watchdogReconnectInFlight by uiViewModel.watchdogReconnectInFlight.collectAsStateWithLifecycle()
    val unreadMessageCount by uiViewModel.unreadMessageCount.collectAsStateWithLifecycle()
    val selectedDevice by uiViewModel.currentDeviceAddressFlow.collectAsStateWithLifecycle()
    return { destination, isSelected ->
        NavigationIconContent(
            destination = destination,
            isSelected = isSelected,
            connectionState = connectionState,
            nodeRestartExpected = nodeRestartExpected,
            watchdogReconnectInFlight = watchdogReconnectInFlight,
            unreadMessageCount = unreadMessageCount,
            selectedDevice = selectedDevice,
            meshActivityFlow = uiViewModel.meshActivity,
        )
    }
}

/**
 * apk-plus137: on a rail (tablets, wide windows) [extra] (the card buttons) sits in the rail's free space under the
 * tabs.
 */
@Composable
internal fun RailWithExtraShell(
    selected: TopLevelDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    tabIcon: @Composable (TopLevelDestination, Boolean) -> Unit,
    extra: @Composable (Modifier, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // The background NavigationSuiteScaffold draws in the stock layout: screens sit inside the safe drawing area, so
    // without it the window showed through under the status bar and in an empty detail pane.
    Row(modifier.fillMaxSize().background(NavigationSuiteScaffoldDefaults.containerColor)) {
        NavigationRail {
            TopLevelDestination.entries.forEach { destination ->
                val isSelected = destination == selected
                NavigationRailItem(
                    selected = isSelected,
                    onClick = { onSelect(destination) },
                    icon = { tabIcon(destination, isSelected) },
                    label = { Text(stringResource(destination.label)) },
                )
            }
            Spacer(Modifier.height(RailExtraGap))
            // A fixed width: the rail's column is unbounded, so a fill-width child would take the whole screen.
            extra(Modifier.width(RailExtraWidth).padding(horizontal = 8.dp), true)
        }
        Box(Modifier.weight(1f)) { Row { content() } }
    }
}

/**
 * apk-plus137: one compact bar with the tab icons and, under them, [extra] (the multi-node card buttons), about as tall
 * as the stock icon-only bar, so the screen above loses no space.
 */
@Composable
private fun CompactNavigationBarShell(
    selected: TopLevelDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    tabIcon: @Composable (TopLevelDestination, Boolean) -> Unit,
    extra: @Composable (Modifier, Boolean) -> Unit,
    showBar: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxSize().background(NavigationSuiteScaffoldDefaults.containerColor)) {
        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) { Row { content() } }
        if (!showBar) return@Column
        val extraFillsBottomInset = LocalBottomBarExtraFillsBottomInset.current
        Surface(color = NavigationBarDefaults.containerColor, tonalElevation = NavigationBarDefaults.Elevation) {
            val barInsets =
                if (extraFillsBottomInset) {
                    // The extra reaches into the bottom inset itself (iOS: under the home indicator).
                    Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                } else {
                    Modifier.navigationBarsPadding()
                }
            Column(Modifier.fillMaxWidth().then(barInsets)) {
                Row(Modifier.fillMaxWidth().height(CompactTabHeight), verticalAlignment = Alignment.CenterVertically) {
                    TopLevelDestination.entries.forEach { destination ->
                        val isSelected = destination == selected
                        Box(
                            modifier =
                            Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) {
                                onSelect(destination)
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.background(
                                    if (isSelected) colorScheme.secondaryContainer else Color.Transparent,
                                    RoundedCornerShape(CompactIndicatorRadius),
                                )
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            ) {
                                tabIcon(destination, isSelected)
                            }
                        }
                    }
                }
                val extraPadding =
                    if (extraFillsBottomInset) Modifier else Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
                extra(Modifier.fillMaxWidth().then(extraPadding), false)
            }
        }
    }
}

private val CompactTabHeight = 48.dp
private val CompactIndicatorRadius = 16.dp
private val RailExtraGap = 24.dp
private val RailExtraWidth = 80.dp

/**
 * Caps [NavigationSuiteType] so that expanded/extra-large widths still use a NavigationRail instead of promoting to a
 * permanent NavigationDrawer.
 */
private fun NavigationSuiteType.coerceNavigationType(): NavigationSuiteType = when (this) {
    NavigationSuiteType.NavigationDrawer -> NavigationSuiteType.NavigationRail
    else -> this
}

private fun handleNavigation(
    destination: TopLevelDestination,
    topLevelDestination: TopLevelDestination?,
    multiBackstack: MultiBackstack,
    uiViewModel: UIViewModel,
) {
    val isRepress = destination == topLevelDestination
    if (isRepress) {
        val currentKey = multiBackstack.activeBackStack.lastOrNull()
        when (destination) {
            TopLevelDestination.Nodes -> {
                val onNodesList = currentKey is NodesRoute.Nodes
                if (!onNodesList) {
                    multiBackstack.navigateTopLevel(destination.route)
                } else {
                    uiViewModel.emitScrollToTopEvent(ScrollToTopEvent.NodesTabPressed)
                }
            }

            TopLevelDestination.Messages -> {
                val onConversationsList = currentKey is ContactsRoute.Contacts
                if (!onConversationsList) {
                    multiBackstack.navigateTopLevel(destination.route)
                } else {
                    uiViewModel.emitScrollToTopEvent(ScrollToTopEvent.ConversationsTabPressed)
                }
            }

            else -> {
                if (currentKey != destination.route) {
                    multiBackstack.navigateTopLevel(destination.route)
                }
            }
        }
    } else {
        multiBackstack.navigateTopLevel(destination.route)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavigationIconContent(
    destination: TopLevelDestination,
    isSelected: Boolean,
    connectionState: ConnectionState,
    unreadMessageCount: Int,
    selectedDevice: String?,
    meshActivityFlow: Flow<MeshActivity>,
    nodeRestartExpected: Boolean = false,
    watchdogReconnectInFlight: Boolean = false,
) {
    val isConnectionsRoute = destination == TopLevelDestination.Connect
    // An expected node restart (reboot-applying config save) presents as an in-progress state, not a scary
    // red disconnect: the icon borrows the Connecting treatment and the tooltip says "Restarting". A
    // watchdog-forced handshake recovery gets the same treatment with a "Reconnecting…" tooltip.
    val restarting = nodeRestartExpected && connectionState != ConnectionState.Connected
    val reconnecting = watchdogReconnectInFlight && !restarting
    val presentedState =
        if ((restarting || reconnecting) && connectionState == ConnectionState.Disconnected) {
            ConnectionState.Connecting
        } else {
            connectionState
        }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            PlainTooltip {
                Text(
                    if (isConnectionsRoute) {
                        connectionTooltipLabel(restarting, reconnecting, connectionState)
                    } else {
                        stringResource(destination.label)
                    },
                )
            }
        },
        state = rememberTooltipState(),
    ) {
        if (isConnectionsRoute) {
            AnimatedConnectionsNavIcon(
                connectionState = presentedState,
                deviceType = DeviceType.fromAddress(selectedDevice ?: "NoDevice"),
                meshActivityFlow = meshActivityFlow,
            )
        } else {
            BadgedBox(
                badge = {
                    if (destination == TopLevelDestination.Messages) {
                        var lastNonZeroCount by remember { mutableIntStateOf(unreadMessageCount) }
                        if (unreadMessageCount > 0) {
                            lastNonZeroCount = unreadMessageCount
                        }
                        AnimatedVisibility(
                            visible = unreadMessageCount > 0,
                            enter = scaleIn() + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                        ) {
                            Badge { Text(lastNonZeroCount.toString()) }
                        }
                    }
                },
            ) {
                Crossfade(isSelected, label = "BottomBarIcon") { isSelectedState ->
                    Icon(
                        imageVector = vectorResource(destination.icon),
                        contentDescription = stringResource(destination.label),
                        tint = if (isSelectedState) colorScheme.primary else LocalContentColor.current,
                    )
                }
            }
        }
    }
}

@Composable
private fun connectionTooltipLabel(
    restarting: Boolean,
    reconnecting: Boolean,
    connectionState: ConnectionState,
): String = when {
    restarting -> stringResource(Res.string.node_restarting)
    reconnecting -> stringResource(Res.string.reconnecting)
    connectionState == ConnectionState.Connected -> stringResource(Res.string.connected)
    connectionState == ConnectionState.Connecting -> stringResource(Res.string.connecting)
    connectionState == ConnectionState.DeviceSleep -> stringResource(Res.string.device_sleeping)
    else -> stringResource(Res.string.disconnected)
}
