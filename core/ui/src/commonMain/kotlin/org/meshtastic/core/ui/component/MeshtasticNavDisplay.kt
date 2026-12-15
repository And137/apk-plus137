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

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDragHandle
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneExpansionState
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldScope
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import co.touchlab.kermit.Logger
import org.meshtastic.core.navigation.MultiBackstack
import org.meshtastic.core.navigation.rumViewName
import org.meshtastic.core.repository.PlatformAnalytics

/**
 * Shared [NavDisplay] wrapper that configures the standard Meshtastic entry decorators, scene strategies, and
 * transition animations for all platform hosts.
 *
 * This version supports multiple backstacks by accepting a [MultiBackstack] state holder. Every tab's stack is
 * decorated with that tab's own saveable-state and ViewModel-store decorators and only the active tab's entries reach
 * [NavDisplay], so showing another tab clears nothing while an entry removed from any stack is still cleared.
 * [entryProvider] must resolve the keys of every tab, not only the active one.
 */
@Composable
fun MeshtasticNavDisplay(
    multiBackstack: MultiBackstack,
    entryProvider: (key: NavKey) -> NavEntry<NavKey>,
    modifier: Modifier = Modifier,
    analytics: PlatformAnalytics? = null,
) {
    val activeTab = multiBackstack.currentTabRoute
    MeshtasticNavDisplayHost(
        backStack = multiBackstack.activeBackStack,
        onBack = { multiBackstack.goBack() },
        modifier = modifier,
        analytics = analytics,
    ) {
        val entriesByTab =
            multiBackstack.backStacks.mapValues { (tab, stack) ->
                key(tab) {
                    val keys = stack.toList()
                    val isActive = tab == activeTab
                    // Host providers close over the active stack, so a tab's entries are rebuilt when it activates.
                    val entries = remember(keys, isActive) { keys.map(entryProvider) }
                    rememberDecoratedNavEntries(entries, rememberMeshtasticEntryDecorators())
                }
            }
        entriesByTab.getValue(activeTab)
    }
}

/** Shared [NavDisplay] wrapper for a single backstack. */
@Composable
fun MeshtasticNavDisplay(
    backStack: NavBackStack<NavKey>,
    entryProvider: (key: NavKey) -> NavEntry<NavKey>,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    analytics: PlatformAnalytics? = null,
) {
    val decorators = rememberMeshtasticEntryDecorators()
    MeshtasticNavDisplayHost(
        backStack = backStack,
        onBack =
        onBack
            ?: {
                if (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
            },
        modifier = modifier,
        analytics = analytics,
    ) {
        rememberDecoratedNavEntries(backStack, decorators, entryProvider)
    }
}

@Composable
private fun rememberMeshtasticEntryDecorators(): List<NavEntryDecorator<NavKey>> {
    val saveableDecorator = rememberTransitionSafeSaveableDecorator()
    val vmStoreDecorator = rememberViewModelStoreNavEntryDecorator<NavKey>()
    return remember(saveableDecorator, vmStoreDecorator) {
        listOf(saveableDecorator, vmStoreDecorator, InteriorEdgeInsetsDecorator)
    }
}

/**
 * Stops a pane that does not touch a window edge from reserving that edge's safe area again.
 *
 * In a landscape split, the detail pane's own scaffold pads for the notch / home indicator on its left, although that
 * edge lies in the middle of the screen, and the list pane does the same on its right. That leaves wide empty bands
 * between the panes. A pane that sits at a window edge keeps the inset for that edge.
 */
private val InteriorEdgeInsetsDecorator =
    NavEntryDecorator<NavKey>(
        decorate = { entry ->
            var bounds by remember { mutableStateOf<Rect?>(null) }
            var windowWidth by remember { mutableIntStateOf(0) }
            val insetSides = WindowInsetsSides.Start + WindowInsetsSides.End
            val sides = bounds?.let { rect ->
                val atStart = rect.left < EDGE_TOLERANCE_PX
                val atEnd = rect.right > windowWidth - EDGE_TOLERANCE_PX
                when {
                    !atStart && !atEnd -> insetSides
                    !atStart -> WindowInsetsSides.Start
                    !atEnd -> WindowInsetsSides.End
                    else -> null
                }
            }
            val consume = sides?.let { Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(it)) } ?: Modifier
            Box(
                Modifier.onGloballyPositioned {
                    bounds = it.boundsInWindow()
                    windowWidth = it.findRootCoordinates().size.width
                }
                    .then(consume),
            ) {
                entry.Content()
            }
        },
    )

private const val EDGE_TOLERANCE_PX = 4f

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun MeshtasticNavDisplayHost(
    backStack: NavBackStack<NavKey>,
    onBack: () -> Unit,
    analytics: PlatformAnalytics?,
    modifier: Modifier = Modifier,
    decorateEntries: @Composable () -> List<NavEntry<NavKey>>,
) {
    // Root captured at first composition; a stale entry back handler can drain the stack mid-transition
    // and NavDisplay rejects an empty backstack (fatal in the field), so self-heal back to the root.
    val fallbackRoot = remember(backStack) { backStack.firstOrNull() }
    if (backStack.isEmpty() && fallbackRoot != null) {
        Logger.e { "Backstack self-healed to root (NavDisplay): root=${fallbackRoot::class.simpleName}" }
        backStack.add(fallbackRoot)
    }

    // Track the top-of-backstack destination as a RUM view. Datadog's dd-sdk-android-compose
    // NavigationViewTrackingEffect only supports Jetpack Navigation, so Nav3 is wired manually here.
    // No-op when [analytics] is null (fdroid/desktop hosts and the intro flow pass nothing).
    if (analytics != null) {
        val currentKey = backStack.lastOrNull()
        val tracker = remember(analytics) { ScreenViewTracker(analytics) }
        LaunchedEffect(currentKey, tracker) { tracker.onCurrentKeyChanged(currentKey) }
        DisposableEffect(tracker) { onDispose { tracker.dispose() } }
    }

    val entries = decorateEntries()

    // The default gap between the list and detail panes is wide; on a phone in landscape every dp counts for the detail
    // pane, so the gap is cut down to what the drag handle needs.
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val directive = calculatePaneScaffoldDirective(adaptiveInfo).copy(horizontalPartitionSpacerSize = PANE_SPACER)
    // The list pane starts at a share of the window instead of a fixed width, so the split scales with the screen size.
    // It is a starting point only: an anchor would snap the divider back after every drag.
    val paneExpansionState = rememberPaneExpansionState()
    val listDetailSceneStrategy =
        rememberListDetailSceneStrategy<NavKey>(
            directive = directive,
            paneExpansionState = paneExpansionState,
            paneExpansionDragHandle = { state -> PaneExpansionDragHandle(state) },
        )

    // Fades are alpha, not movement, so they follow the theme's effects spec rather than a spatial one.
    val fadeSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    // No screen declares shared elements; NavDisplay itself uses this scope to animate an entry that moves between
    // scenes, such as a detail going from a single pane to the list-detail split on resize.
    SharedTransitionLayout {
        NavDisplay(
            entries = entries,
            onBack = onBack,
            // NavDisplay falls back to SinglePaneSceneStrategy automatically when this computes no Scene.
            sceneStrategies = listOf(listDetailSceneStrategy),
            sharedTransitionScope = this@SharedTransitionLayout,
            transitionSpec = meshtasticTransitionSpec(fadeSpec),
            popTransitionSpec = meshtasticTransitionSpec(fadeSpec),
            predictivePopTransitionSpec = meshtasticPredictivePopTransitionSpec(fadeSpec),
            modifier = modifier,
        )
    }
}

private val PANE_SPACER = 8.dp

private const val LIST_PANE_PROPORTION = 0.45f

/**
 * Where the user last left the list/detail divider, as a share of the window width; kept for the life of the process so
 * a rotation or a screen change starts from the same split. The expansion state does not expose its proportion, so it
 * is read from where the drag handle ended up.
 */
private object PaneSplitMemory {
    var proportion: Float = LIST_PANE_PROPORTION
        private set

    fun remember(handleCenterX: Float, windowWidth: Int) {
        if (windowWidth <= 0) return
        proportion = (handleCenterX / windowWidth).coerceIn(MIN_LIST_PANE_PROPORTION, MAX_LIST_PANE_PROPORTION)
    }
}

private const val MIN_LIST_PANE_PROPORTION = 0.25f
private const val MAX_LIST_PANE_PROPORTION = 0.65f

/** Drag handle for the list-detail scene strategy, with a 48.dp touch-target floor. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun ThreePaneScaffoldScope.PaneExpansionDragHandle(state: PaneExpansionState) {
    val interactionSource = remember { MutableInteractionSource() }
    var dragging by remember { mutableStateOf(false) }
    // The handle only exists while both panes are shown, so the split is restored every time they come back (a
    // rotation to portrait and back resets the expansion state to its default).
    LaunchedEffect(state) {
        state.setFirstPaneProportion(PaneSplitMemory.proportion)
    }
    // While a drag is on, every move of the handle is remembered, and the last one before the release stays.
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> dragging = true

                is DragInteraction.Stop,
                is DragInteraction.Cancel,
                -> {
                    // Not read again here: by the time the release arrives the handle may already have been re-laid
                    // out.
                    dragging = false
                }
            }
        }
    }
    VerticalDragHandle(
        modifier =
        Modifier.onGloballyPositioned {
            val position = it.boundsInWindow().center.x to it.findRootCoordinates().size.width
            if (dragging) PaneSplitMemory.remember(position.first, position.second)
        }
            .paneExpansionDraggable(
                state = state,
                minTouchTargetSize = 48.dp,
                interactionSource = interactionSource,
            ),
        interactionSource = interactionSource,
    )
}

internal class ScreenViewTracker(private val analytics: PlatformAnalytics) {
    private var activeName: String? = null

    fun onCurrentKeyChanged(currentKey: NavKey?) {
        val name = currentKey?.rumViewName()
        if (name == activeName) return
        activeName?.let { analytics.stopScreenView(key = it) }
        activeName = name
        if (name != null) analytics.startScreenView(key = name, name = name)
    }

    fun dispose() {
        activeName?.let { analytics.stopScreenView(key = it) }
        activeName = null
    }
}

/** Shared crossfade [ContentTransform] used for both forward and pop navigation. */
private fun meshtasticTransitionSpec(
    fadeSpec: FiniteAnimationSpec<Float>,
): AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform = {
    ContentTransform(fadeIn(animationSpec = fadeSpec), fadeOut(animationSpec = fadeSpec))
}

/** Crossfade transition for predictive back gestures (Android 14+). */
private fun meshtasticPredictivePopTransitionSpec(
    fadeSpec: FiniteAnimationSpec<Float>,
): AnimatedContentTransitionScope<Scene<NavKey>>.(Int) -> ContentTransform = {
    ContentTransform(fadeIn(animationSpec = fadeSpec), fadeOut(animationSpec = fadeSpec))
}

/**
 * A saveable-state decorator that survives one entry being shown twice at once.
 *
 * A rotation flips the list-detail split to a single pane (or back) with a crossfade, and for that moment the same
 * entry is composed in the outgoing and in the incoming scene. The stock decorator registers the entry's content key in
 * its [SaveableStateHolder] each time and throws "Key ... was used multiple times", which crashed the app on iOS. Here
 * the second concurrent instance gets its own slot (`key#1`), so both can exist; the first keeps the plain key.
 */
@Composable
private fun rememberTransitionSafeSaveableDecorator(): NavEntryDecorator<NavKey> {
    val holder = rememberSaveableStateHolder()
    val slots = remember { SlotRegistry() }
    return remember(holder, slots) {
        NavEntryDecorator<NavKey>(
            onPop = { contentKey -> slots.knownSlots(contentKey).forEach { holder.removeState(it) } },
            decorate = { entry ->
                val lease = remember(entry.contentKey) { slots.lease(entry.contentKey) }
                holder.SaveableStateProvider(lease.slotKey) { entry.Content() }
            },
        )
    }
}

/** Hands out one saveable-state slot per concurrently composed instance of a content key. */
private class SlotRegistry {
    private val inUse = mutableMapOf<Any, MutableSet<Int>>()
    private val everUsed = mutableMapOf<Any, MutableSet<Any>>()

    fun knownSlots(contentKey: Any): Set<Any> = everUsed[contentKey].orEmpty()

    fun lease(contentKey: Any): Lease {
        val taken = inUse.getOrPut(contentKey) { mutableSetOf() }
        val index = generateSequence(0) { it + 1 }.first { it !in taken }
        taken += index
        val slotKey: Any = if (index == 0) contentKey else "$contentKey#$index"
        everUsed.getOrPut(contentKey) { mutableSetOf() } += slotKey
        return Lease(slotKey) { inUse[contentKey]?.remove(index) }
    }

    /** Frees its slot when the composition that took it leaves, or is abandoned before it is applied. */
    class Lease(val slotKey: Any, private val release: () -> Unit) : RememberObserver {
        override fun onRemembered() = Unit

        override fun onForgotten() = release()

        override fun onAbandoned() = release()
    }
}
