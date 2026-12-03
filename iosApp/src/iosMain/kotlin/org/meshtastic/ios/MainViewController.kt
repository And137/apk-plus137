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

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath
import org.koin.compose.koinInject
import org.koin.core.KoinApplication
import org.koin.plugin.module.dsl.startKoin
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.model.DeviceAddress
import org.meshtastic.core.navigation.TopLevelDestination
import org.meshtastic.core.navigation.rememberMultiBackstack
import org.meshtastic.core.repository.MeshNotificationManager
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.core.service.MeshLogCleanup
import org.meshtastic.core.service.MeshServiceOrchestrator
import org.meshtastic.core.ui.component.MeshtasticAppShell
import org.meshtastic.core.ui.component.MeshtasticNavDisplay
import org.meshtastic.core.ui.component.MeshtasticNavigationSuite
import org.meshtastic.core.ui.theme.AppTheme
import org.meshtastic.core.ui.util.LocalEventBranding
import org.meshtastic.core.ui.viewmodel.UIViewModel
import org.meshtastic.feature.settings.navigation.rememberSettingsRadioConfigViewModelProvider
import org.meshtastic.ios.di.IosKoinApp
import org.meshtastic.ios.map.ProvideIosMaps
import org.meshtastic.ios.navigation.iosNavGraph
import org.meshtastic.ios.platform.IosAppLifecycle
import org.meshtastic.ios.platform.IosBackgroundRefresh
import org.meshtastic.ios.platform.IosLinkJournal
import platform.UIKit.UIViewController

private const val MEMORY_CACHE_MAX_BYTES = 64L * 1024L * 1024L // 64 MiB
private const val DISK_CACHE_MAX_BYTES = 32L * 1024L * 1024L // 32 MiB

/** Started once per process; UIKit may create the view controller more than once (e.g. scene reconnects). */
private val koinApp: KoinApplication by lazy {
    installCrashLog()
    Logger.i { "Mesh+ 137 iOS — Starting" }
    IosLinkJournal.log("app process started")
    startKoin<IosKoinApp> {}.also { app ->
        // Nothing in the shared code asks for notification permission on iOS; this also installs the delegate that
        // shows banners while the app is in front.
        app.koin.get<MeshNotificationManager>().initChannels()
        appLifecycle = IosAppLifecycle(app.koin.get()).also { it.install() }
    }
}

/** Held for the process lifetime, so its notification observers stay alive. */
private var appLifecycle: IosAppLifecycle? = null

/**
 * Called from the Swift shell's initializer, the only point at which iOS accepts a background task registration. A wake
 * may launch the process with no UI, so the handler starts Koin and the mesh service itself; both starts are no-ops
 * when the app is already running.
 */
fun registerBackgroundRefresh() {
    IosBackgroundRefresh.register {
        koinApp.koin.get<MeshServiceOrchestrator>().start()
        appLifecycle
    }
}

/** Entry point for the Swift shell: `MainViewControllerKt.MainViewController()`. */
@Suppress("FunctionName")
fun MainViewController(): UIViewController {
    val koin = koinApp.koin
    // DoNothing: by default Compose pans the whole view to lift a focused field over the keyboard. That left a gap above
    // the keyboard, and the text edit menu (Paste, Select All) landed on the text instead of above it, because it is
    // placed from the unpanned position. IosMainScreen pads for the keyboard instead.
    return ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
        MeshPlusApp(koin.get())
    }
}

@Suppress("ViewModelForwarding")
@Composable
private fun MeshPlusApp(uiViewModel: UIViewModel) {
    MeshServiceLifecycle()
    // No WorkManager on iOS, so the hourly mesh log cleanup runs as long as the composition.
    val meshLogCleanup = koinInject<MeshLogCleanup>()
    LaunchedEffect(Unit) { withContext(ioDispatcher) { meshLogCleanup.runHourly() } }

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

/** Starts [MeshServiceOrchestrator] on composition and stops it on disposal. */
@Composable
private fun MeshServiceLifecycle() {
    val meshServiceController = koinInject<MeshServiceOrchestrator>()
    DisposableEffect(Unit) {
        meshServiceController.start()
        onDispose { meshServiceController.stop() }
    }
}

/** The shared app shell, navigation suite and nav display, as on desktop. */
@Suppress("ViewModelForwarding")
@Composable
private fun IosMainScreen(uiViewModel: UIViewModel) {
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
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().imePadding()) {
            MeshtasticAppShell(multiBackstack = multiBackstack, uiViewModel = uiViewModel) {
                MeshtasticNavigationSuite(
                    multiBackstack = multiBackstack,
                    uiViewModel = uiViewModel,
                    modifier = Modifier.fillMaxSize(),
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
