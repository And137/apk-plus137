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
package org.meshtastic.ios

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import co.touchlab.kermit.Logger
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import io.ktor.client.HttpClient
import okio.Path.Companion.toPath
import org.koin.compose.KoinIsolatedContext
import org.koin.compose.koinInject
import org.meshtastic.core.common.log.IosLogBuffer
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.model.DeviceAddress
import org.meshtastic.core.navigation.TopLevelDestination
import org.meshtastic.core.navigation.rememberMultiBackstack
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.app_too_old
import org.meshtastic.core.resources.must_update_ios
import org.meshtastic.core.ui.component.LocalBottomBarExtra
import org.meshtastic.core.ui.component.LocalBottomBarExtraFillsBottomInset
import org.meshtastic.core.ui.component.LocalCompactTopBar
import org.meshtastic.core.ui.component.LocalKeyboardOpen
import org.meshtastic.core.ui.component.LocalRaiseTextMenu
import org.meshtastic.core.ui.component.MeshtasticAppShell
import org.meshtastic.core.ui.component.MeshtasticNavDisplay
import org.meshtastic.core.ui.component.MeshtasticNavigationSuite
import org.meshtastic.core.ui.theme.AppTheme
import org.meshtastic.core.ui.util.LocalEventBranding
import org.meshtastic.core.ui.viewmodel.UIViewModel
import org.meshtastic.feature.settings.navigation.rememberSettingsRadioConfigViewModelProvider
import org.meshtastic.ios.cards.IosCardButtons
import org.meshtastic.ios.cards.IosCardHost
import org.meshtastic.ios.map.ProvideIosMaps
import org.meshtastic.ios.navigation.iosNavGraph
import org.meshtastic.ios.platform.DONE_BAR_HEIGHT
import org.meshtastic.ios.platform.IosBackgroundRefresh
import org.meshtastic.ios.platform.IosKeyboard
import org.meshtastic.ios.platform.KeyboardDoneBar
import org.meshtastic.ios.platform.rememberKeyboardPadding
import platform.UIKit.UIViewController

private const val MEMORY_CACHE_MAX_BYTES = 64L * 1024L * 1024L // 64 MiB
private const val DISK_CACHE_MAX_BYTES = 32L * 1024L * 1024L // 32 MiB

/**
 * Started once per process; UIKit may create the view controller more than once (e.g. scene reconnects). Opens the
 * multi-node cards ([IosCardHost]): card 1 always, and the cards that were open last time. Main thread only.
 */
private fun startApp() {
    if (appStarted) return
    appStarted = true
    // The Debug screen's log viewer: always on in a debug build, behind the user's switch in a release build.
    IosLogBuffer.install(alwaysOn = IosBuildConfig.IS_DEBUG)
    installCrashLog()
    Logger.i { "Mesh+ 137 iOS — Starting" }
    IosCardHost.startUp()
}

private var appStarted = false

/**
 * Called from the Swift shell's initializer, the only point at which iOS accepts a background task registration. A wake
 * may launch the process with no UI, so the handler starts the cards itself (on the main thread); that is a no-op when
 * the app is already running.
 */
fun registerBackgroundRefresh() {
    IosBackgroundRefresh.register {
        startApp()
        IosCardHost.openCards.value.values.map { it.lifecycle }
    }
}

/** Entry point for the Swift shell: `MainViewControllerKt.MainViewController()`. */
@Suppress("FunctionName")
fun MainViewController(): UIViewController {
    startApp()
    // DoNothing: by default Compose pans the whole view to lift a focused field over the keyboard. That left a gap
    // above
    // the keyboard, and the text edit menu (Paste, Select All) landed on the text instead of above it, because it is
    // placed from the unpanned position. IosMainScreen pads for the keyboard instead.
    IosKeyboard.start()
    return ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) { IosCardsRoot() }
}

/**
 * The card on screen. Each card's UI runs inside its own Koin application, so every `koinInject` and view model below
 * resolves from that card; the other cards keep running without UI. The card buttons go in the navigation bar or rail.
 * A card's saveable UI state is kept while another card is shown.
 */
@Composable
private fun IosCardsRoot() {
    val activeSlot by IosCardHost.activeSlot.collectAsState()
    val openCards by IosCardHost.openCards.collectAsState()
    val card = openCards[activeSlot] ?: return
    val stateHolder = rememberSaveableStateHolder()
    key(activeSlot) {
        stateHolder.SaveableStateProvider(activeSlot) {
            KoinIsolatedContext(context = card.koinApp) {
                CompositionLocalProvider(
                    LocalViewModelStoreOwner provides card.viewModelStoreOwner,
                    LocalBottomBarExtra provides { modifier, vertical -> IosCardButtons(modifier, vertical) },
                    LocalBottomBarExtraFillsBottomInset provides true,
                    LocalCompactTopBar provides true,
                ) {
                    MeshPlusApp(koinInject())
                }
            }
        }
    }
}

@Suppress("ViewModelForwarding")
@Composable
private fun MeshPlusApp(uiViewModel: UIViewModel) {
    val uiPrefs = koinInject<UiPrefs>()
    val themePref by uiPrefs.theme.collectAsState(initial = 0)
    val isDarkTheme =
        when (themePref) {
            1 -> false
            2 -> true
            else -> isSystemInDarkTheme()
        }

    CoilImageLoaderSetup()
    val eventEdition by uiViewModel.eventEdition.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalEventBranding provides eventEdition) {
        ProvideIosMaps { AppTheme(darkTheme = isDarkTheme) { IosMainScreen(uiViewModel) } }
    }
}

/** The shared app shell, navigation suite and nav display, as on desktop. */
@Suppress("ViewModelForwarding")
@Composable
private fun IosMainScreen(uiViewModel: UIViewModel) {
    IosAppVersionCheck(uiViewModel)
    val multiBackstack =
        rememberMultiBackstack(
            // Land on Connections for first-run / no-device-selected; otherwise on Nodes.
            if (DeviceAddress.parse(uiViewModel.currentDeviceAddressFlow.value) == null) {
                TopLevelDestination.Connect.route
            } else {
                TopLevelDestination.Nodes.route
            },
        )
    val backStack = multiBackstack.activeBackStack
    val settingsRadioConfigViewModelProvider = rememberSettingsRadioConfigViewModelProvider(backStack)

    // The app ends where the keyboard begins, like Android's adjustResize. MainViewController turns off Compose's own
    // keyboard handling, which panned the whole view instead; the Surface still paints the strip behind the keyboard.
    // The height comes from UIKit (IosKeyboard), not from Compose's ime inset, which could stay up after a rotation;
    // that inset is consumed here so screens that pad for it themselves (remote shell, Chirpy) do not pad twice.
    val keyboardPadding by rememberKeyboardPadding()
    val keyboardHeight by IosKeyboard.height.collectAsState()
    val keyboardOpen = keyboardHeight > 0.0
    // A number, decimal or phone pad has no Return key: a Done bar above it closes the keyboard (see KeyboardDoneBar).
    val needsDoneBar by IosKeyboard.needsDoneBar.collectAsState()
    val doneBarPadding by animateDpAsState(if (needsDoneBar) DONE_BAR_HEIGHT else 0.dp, label = "doneBar")
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(bottom = keyboardPadding)) {
            if (needsDoneBar) KeyboardDoneBar(Modifier.align(Alignment.BottomCenter))
        }
        Box(
            Modifier.fillMaxSize()
                .padding(bottom = keyboardPadding + doneBarPadding)
                .consumeWindowInsets(WindowInsets.ime)
                // In landscape the notch / home-indicator side inset (about 59 pt) leaves a wide empty band; take
                // part of it back so the content gets closer to the edges while staying clear of the Dynamic Island.
                .consumeWindowInsets(PaddingValues(start = LANDSCAPE_SIDE_INSET_TRIM, end = LANDSCAPE_END_INSET_TRIM)),
        ) {
            CompositionLocalProvider(
                LocalKeyboardOpen provides keyboardOpen,
                LocalRaiseTextMenu provides true,
            ) {
                MeshtasticAppShell(multiBackstack = multiBackstack, uiViewModel = uiViewModel) {
                    MeshtasticNavigationSuite(
                        multiBackstack = multiBackstack,
                        uiViewModel = uiViewModel,
                        modifier = Modifier.fillMaxSize(),
                        // The app shrinks above the keyboard (padding above), so the bar would ride on top of it.
                        hideBottomBarWithKeyboard = true,
                    ) {
                        val provider =
                            entryProvider<NavKey> {
                                iosNavGraph(
                                    backStack = backStack,
                                    uiViewModel = uiViewModel,
                                    multiBackstack = multiBackstack,
                                    settingsRadioConfigViewModel = settingsRadioConfigViewModelProvider,
                                )
                            }
                        MeshtasticNavDisplay(
                            multiBackstack = multiBackstack,
                            entryProvider = provider,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The radio's firmware names the oldest app it can talk to (`min_app_version`, an Android version code). The iOS app is
 * built from the same sources, so it carries the same version code; when the radio asks for a newer one, tell the user
 * to update from the App Store and drop the connection, as the Android app does. Skipped in debug builds, like Android.
 */
@Suppress("ViewModelForwarding")
@Composable
private fun IosAppVersionCheck(uiViewModel: UIViewModel) {
    val connectionState by uiViewModel.connectionState.collectAsStateWithLifecycle()
    val myNodeInfo by uiViewModel.myNodeInfo.collectAsStateWithLifecycle()
    LaunchedEffect(connectionState, myNodeInfo) {
        val info = myNodeInfo ?: return@LaunchedEffect
        if (connectionState != ConnectionState.Connected || IosBuildConfig.IS_DEBUG) return@LaunchedEffect
        if (info.minAppVersion > IosBuildConfig.VERSION_CODE) {
            Logger.w { "App too old: radio wants ${info.minAppVersion}, app is ${IosBuildConfig.VERSION_CODE}" }
            uiViewModel.showAlert(
                titleRes = Res.string.app_too_old,
                messageRes = Res.string.must_update_ios,
                onConfirm = { uiViewModel.setDeviceAddress("n") },
            )
        }
    }
}

/** Configures the Coil singleton [ImageLoader] with Ktor networking, SVG decoding, and caching. */
@Composable
@OptIn(ExperimentalCoilApi::class)
private fun CoilImageLoaderSetup() {
    val httpClient = koinInject<HttpClient>()
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components {
                add(
                    KtorNetworkFetcherFactory(
                        httpClient = httpClient,
                        concurrentRequestStrategy = DeDupeConcurrentRequestStrategy(),
                    ),
                )
                add(SvgDecoder.Factory())
            }
            .memoryCache { MemoryCache.Builder().maxSizeBytes(MEMORY_CACHE_MAX_BYTES).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory((iosDataDir() + "/image_cache_v3").toPath())
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}

/**
 * How much of the landscape side safe-area inset is given back to the content, on both sides. The two sides are trimmed
 * alike so the content is symmetric; the trim is small enough to keep it clear of the Dynamic Island.
 */
private val LANDSCAPE_SIDE_INSET_TRIM = 17.dp

// The detail card has its own inner padding on the right, so that side gets a larger trim to look as wide as the left.
private val LANDSCAPE_END_INSET_TRIM = 23.dp
