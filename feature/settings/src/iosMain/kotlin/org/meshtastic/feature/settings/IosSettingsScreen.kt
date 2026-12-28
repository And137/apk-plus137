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
package org.meshtastic.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.meshtastic.core.common.util.UnitsOverride
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.navigation.DiscoveryRoute
import org.meshtastic.core.navigation.FirmwareRoute
import org.meshtastic.core.navigation.Route
import org.meshtastic.core.navigation.SettingsRoute
import org.meshtastic.core.navigation.WifiProvisionRoute
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.about
import org.meshtastic.core.resources.app_notifications
import org.meshtastic.core.resources.app_settings
import org.meshtastic.core.resources.bottom_nav_settings
import org.meshtastic.core.resources.device_links
import org.meshtastic.core.resources.discovery_local_mesh
import org.meshtastic.core.resources.export_configuration
import org.meshtastic.core.resources.help_and_documentation
import org.meshtastic.core.resources.import_configuration
import org.meshtastic.core.resources.info
import org.meshtastic.core.resources.node_layout_section_title
import org.meshtastic.core.resources.online_window_title
import org.meshtastic.core.resources.preferences_language
import org.meshtastic.core.resources.theme
import org.meshtastic.core.resources.units
import org.meshtastic.core.resources.wifi_devices
import org.meshtastic.core.ui.component.ListItem
import org.meshtastic.core.ui.icon.ChevronRight
import org.meshtastic.core.ui.icon.Device
import org.meshtastic.core.ui.icon.Distance
import org.meshtastic.core.ui.icon.FormatPaint
import org.meshtastic.core.ui.icon.HelpOutline
import org.meshtastic.core.ui.icon.History
import org.meshtastic.core.ui.icon.Info
import org.meshtastic.core.ui.icon.Language
import org.meshtastic.core.ui.icon.List
import org.meshtastic.core.ui.icon.MeshtasticIcons
import org.meshtastic.core.ui.icon.Notifications
import org.meshtastic.core.ui.icon.PermScanWifi
import org.meshtastic.core.ui.icon.Wifi
import org.meshtastic.core.ui.util.rememberOpenFileLauncher
import org.meshtastic.core.ui.util.rememberSaveFileLauncher
import org.meshtastic.feature.settings.component.AppVersionRows
import org.meshtastic.feature.settings.component.CacheLimitPreference
import org.meshtastic.feature.settings.component.ExpressiveSection
import org.meshtastic.feature.settings.component.FullMessageTimestampsSetting
import org.meshtastic.feature.settings.component.FwPlusVersionPrompt
import org.meshtastic.feature.settings.component.OnlineWindowPickerDialog
import org.meshtastic.feature.settings.component.PrivacySettingsContent
import org.meshtastic.feature.settings.component.RadioAdminAppBar
import org.meshtastic.feature.settings.component.ThemePickerDialog
import org.meshtastic.feature.settings.component.UnitsOption
import org.meshtastic.feature.settings.component.UnitsPickerDialog
import org.meshtastic.feature.settings.component.onlineWindowSummary
import org.meshtastic.feature.settings.navigation.ConfigRoute
import org.meshtastic.feature.settings.navigation.ModuleRoute
import org.meshtastic.feature.settings.radio.RadioConfigItemList
import org.meshtastic.feature.settings.radio.RadioConfigViewModel
import org.meshtastic.feature.settings.radio.component.EditDeviceProfileDialog
import org.meshtastic.feature.settings.radio.rememberDatabaseBackupActions
import org.meshtastic.feature.settings.search.SettingsSearchBar
import org.meshtastic.feature.settings.search.SettingsSearchViewModel
import org.meshtastic.feature.settings.util.deviceProfileExportFileName
import org.meshtastic.proto.DeviceProfile
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString
import platform.UIKit.UIApplicationOpenSettingsURLString
import kotlin.time.Instant.Companion.fromEpochMilliseconds

/**
 * iOS top-level settings screen, based on `DesktopSettingsScreen` (the Android `SettingsScreen` uses Activity and
 * Intent APIs).
 *
 * Shows radio configuration entry points that are fully shared in commonMain, plus app-level settings (theme,
 * homoglyph, DB cache limit) and an App Info section (About link, version easter egg).
 */
@Suppress("LongMethod", "CyclomaticComplexMethod", "ModifierMissing") // a full screen, placed by the nav graph
@Composable
fun IosSettingsScreen(
    radioConfigViewModel: RadioConfigViewModel,
    settingsViewModel: SettingsViewModel,
    onNavigate: (Route) -> Unit,
) {
    val state by radioConfigViewModel.radioConfigState.collectAsStateWithLifecycle()
    val databaseBackup = rememberDatabaseBackupActions()
    val destNode by radioConfigViewModel.destNode.collectAsStateWithLifecycle()
    val localConfig by settingsViewModel.localConfig.collectAsStateWithLifecycle()
    val homoglyphEnabled by radioConfigViewModel.homoglyphEncodingEnabledFlow.collectAsStateWithLifecycle(false)
    val hiddenFeaturesUnlocked by settingsViewModel.hiddenFeaturesUnlocked.collectAsStateWithLifecycle()
    val cacheLimit by settingsViewModel.dbCacheLimit.collectAsStateWithLifecycle()
    val isOtaCapable by settingsViewModel.isOtaCapable.collectAsStateWithLifecycle()
    val showFullMessageTimestamps by settingsViewModel.showFullMessageTimestamps.collectAsStateWithLifecycle()

    var showThemePickerDialog by remember { mutableStateOf(false) }
    var showUnitsPickerDialog by remember { mutableStateOf(false) }
    var showOnlineWindowDialog by remember { mutableStateOf(false) }
    val onlineWindowHours by settingsViewModel.onlineWindowHours.collectAsStateWithLifecycle()
    if (showOnlineWindowDialog) {
        OnlineWindowPickerDialog(
            currentHours = onlineWindowHours,
            onSelect = settingsViewModel::setOnlineWindowHours,
            onDismiss = { showOnlineWindowDialog = false },
        )
    }
    val unitsOverride = UnitsOverride.fromValue(settingsViewModel.unitsOverride.collectAsStateWithLifecycle().value)
    if (showUnitsPickerDialog) {
        UnitsPickerDialog(
            current = unitsOverride,
            onClickUnits = { settingsViewModel.setUnitsOverride(it) },
            onDismiss = { showUnitsPickerDialog = false },
        )
    }
    if (showThemePickerDialog) {
        ThemePickerDialog(
            onClickTheme = { settingsViewModel.setTheme(it) },
            onDismiss = { showThemePickerDialog = false },
        )
    }

    // Device profile import/export, as on Android: import reads the file and opens the dialog to pick what to
    // install; export opens the dialog first, then saves the chosen fields to a file.
    var deviceProfile by remember { mutableStateOf<DeviceProfile?>(null) }
    var showEditDeviceProfileDialog by remember { mutableStateOf(false) }
    val importConfigLauncher = rememberOpenFileLauncher { uri ->
        if (uri != null) {
            showEditDeviceProfileDialog = true
            radioConfigViewModel.importProfile(uri) { profile -> deviceProfile = profile }
        }
    }
    val exportConfigLauncher = rememberSaveFileLauncher { uri ->
        deviceProfile?.let { radioConfigViewModel.exportProfile(uri, it) }
    }

    if (showEditDeviceProfileDialog) {
        EditDeviceProfileDialog(
            title =
            if (deviceProfile != null) {
                stringResource(Res.string.import_configuration)
            } else {
                stringResource(Res.string.export_configuration)
            },
            deviceProfile = deviceProfile ?: radioConfigViewModel.currentDeviceProfile,
            onConfirm = {
                showEditDeviceProfileDialog = false
                if (deviceProfile != null) {
                    radioConfigViewModel.installProfile(it)
                } else {
                    deviceProfile = it
                    val dateStr =
                        fromEpochMilliseconds(nowMillis)
                            .toLocalDateTime(TimeZone.currentSystemDefault())
                            .format(
                                LocalDateTime.Format {
                                    year()
                                    monthNumber()
                                    day()
                                },
                            )
                    exportConfigLauncher(
                        deviceProfileExportFileName(it.long_name, it.short_name, dateStr),
                        "application/octet-stream",
                    )
                }
            },
            onDismiss = {
                showEditDeviceProfileDialog = false
                deviceProfile = null
            },
        )
    }

    FwPlusVersionPrompt(destNum = destNode?.num, isLocal = state.isLocal)

    Scaffold(
        topBar = {
            RadioAdminAppBar(
                title = stringResource(Res.string.bottom_nav_settings),
                isLocal = state.isLocal,
                destNode = destNode,
                onNavigateUp = {},
                localSubtitle = null,
                canNavigateUp = false,
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier.padding(paddingValues).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsSearchBar(
                viewModel = koinViewModel<SettingsSearchViewModel>(),
                onNavigate = onNavigate,
                // This phone's own settings are hidden below while administering another node; search hides them too.
                includeAppLocal = state.isLocal,
                hiddenRoutes =
                remember(
                    state.metadata,
                    state.radioConfig.device?.role,
                    destNode?.fwPlusSeen,
                    destNode?.fwPlusVersion,
                ) {
                    ModuleRoute.unavailableFwPlusRoutes(
                        state.metadata,
                        state.radioConfig.device?.role,
                        knownFwPlus = destNode?.fwPlusSeen == true,
                        knownFwPlusVersion = destNode?.fwPlusVersion,
                    )
                },
            )

            RadioConfigItemList(
                state = state,
                isManaged = localConfig.security?.is_managed ?: false,
                isOtaCapable = isOtaCapable,
                showDiscoveryLink = false,
                onRouteClick = { route ->
                    val navRoute =
                        when (route) {
                            is ConfigRoute -> route.route
                            is ModuleRoute -> route.route
                            else -> null
                        }
                    navRoute?.let { onNavigate(it) }
                },
                databaseBackupAvailable = databaseBackup.available,
                onBackupDatabase = databaseBackup.onBackup,
                onRestoreDatabase = databaseBackup.onRestore,
                onNavigate = onNavigate,
                onImport = {
                    radioConfigViewModel.clearPacketResponse()
                    deviceProfile = null
                    importConfigLauncher("*/*")
                },
                onExport = {
                    radioConfigViewModel.clearPacketResponse()
                    deviceProfile = null
                    showEditDeviceProfileDialog = true
                },
            )

            // App-local settings are only relevant when configuring the local node
            if (state.isLocal) {
                val provideLocation by settingsViewModel.provideLocation.collectAsStateWithLifecycle()
                ExpressiveSection(title = stringResource(Res.string.app_settings)) {
                    // As on Android: the phone's position for a node without GPS, and the homoglyph switch.
                    PrivacySettingsContent(
                        analyticsAvailable = false,
                        analyticsEnabled = false,
                        onToggleAnalytics = {},
                        provideLocation = provideLocation,
                        onToggleLocation = { settingsViewModel.setProvideLocation(it) },
                        homoglyphEnabled = homoglyphEnabled,
                        onToggleHomoglyph = { radioConfigViewModel.toggleHomoglyphCharactersEncodingEnabled() },
                        startProvideLocation = { settingsViewModel.startProvidingLocation() },
                        stopProvideLocation = { settingsViewModel.stopProvidingLocation() },
                    )

                    ListItem(
                        text = stringResource(Res.string.theme),
                        leadingIcon = MeshtasticIcons.FormatPaint,
                        trailingIcon = null,
                    ) {
                        showThemePickerDialog = true
                    }

                    ListItem(
                        text = stringResource(Res.string.preferences_language),
                        leadingIcon = MeshtasticIcons.Language,
                        trailingIcon = null,
                    ) {
                        // The in-app picker did not take effect on iOS; the system settings page does.
                        openIosAppSettings()
                    }

                    ListItem(
                        text = stringResource(Res.string.units),
                        supportingText =
                        stringResource(UnitsOption.entries.first { it.override == unitsOverride }.label),
                        leadingIcon = MeshtasticIcons.Distance,
                        trailingIcon = null,
                    ) {
                        showUnitsPickerDialog = true
                    }

                    ListItem(
                        text = stringResource(Res.string.online_window_title),
                        supportingText = onlineWindowSummary(onlineWindowHours),
                        leadingIcon = MeshtasticIcons.History,
                        trailingIcon = null,
                    ) {
                        showOnlineWindowDialog = true
                    }

                    FullMessageTimestampsSetting(
                        checked = showFullMessageTimestamps,
                        onCheckedChange = settingsViewModel::setShowFullMessageTimestamps,
                    )

                    CacheLimitPreference(
                        cacheLimit = cacheLimit,
                        onCheckEvictionCount = { settingsViewModel.cachedDeviceCountExceeding(it) },
                        onSetCacheLimit = { settingsViewModel.setDbCacheLimit(it) },
                    )
                }

                ExpressiveSection(title = stringResource(Res.string.node_layout_section_title)) {
                    ListItem(
                        text = stringResource(Res.string.node_layout_section_title),
                        leadingIcon = MeshtasticIcons.List,
                    ) {
                        onNavigate(SettingsRoute.NodeList)
                    }
                }

                ExpressiveSection(title = stringResource(Res.string.discovery_local_mesh)) {
                    ListItem(
                        text = stringResource(Res.string.discovery_local_mesh),
                        leadingIcon = MeshtasticIcons.PermScanWifi,
                    ) {
                        onNavigate(DiscoveryRoute.DiscoveryGraph)
                    }
                }

                ExpressiveSection(title = stringResource(Res.string.device_links)) {
                    ListItem(text = stringResource(Res.string.device_links), leadingIcon = MeshtasticIcons.Device) {
                        onNavigate(SettingsRoute.DeviceLinks)
                    }
                }

                ExpressiveSection(title = stringResource(Res.string.wifi_devices)) {
                    ListItem(text = stringResource(Res.string.wifi_devices), leadingIcon = MeshtasticIcons.Wifi) {
                        onNavigate(WifiProvisionRoute.WifiProvision())
                    }
                }

                // apk-plus137: as on Android, the system decides about notifications. The in-app switches (copied
                // from desktop) did nothing on iOS; this opens Mesh+ 137's page in the iOS Settings app instead.
                ExpressiveSection(title = stringResource(Res.string.app_notifications)) {
                    ListItem(
                        text = stringResource(Res.string.app_notifications),
                        leadingIcon = MeshtasticIcons.Notifications,
                        trailingIcon = null,
                    ) {
                        openIosNotificationSettings()
                    }
                }

                ExpressiveSection(title = stringResource(Res.string.help_and_documentation)) {
                    ListItem(
                        text = stringResource(Res.string.help_and_documentation),
                        leadingIcon = MeshtasticIcons.HelpOutline,
                    ) {
                        onNavigate(SettingsRoute.HelpDocs)
                    }
                }

                IosAppInfoSection(
                    appVersionName = settingsViewModel.appVersionName,
                    hiddenFeaturesUnlocked = hiddenFeaturesUnlocked,
                    onUnlockHiddenFeatures = { settingsViewModel.unlockHiddenFeatures() },
                    onNavigateToAbout = { onNavigate(SettingsRoute.About) },
                    onPlayChirpyHop = { onNavigate(FirmwareRoute.ChirpyHop) },
                )
            }
        }
    }
}

/** App Info section: About link and version with hidden-features unlock easter egg. */
@Composable
private fun IosAppInfoSection(
    appVersionName: String,
    hiddenFeaturesUnlocked: Boolean,
    onUnlockHiddenFeatures: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onPlayChirpyHop: () -> Unit,
) {
    ExpressiveSection(title = stringResource(Res.string.info)) {
        ListItem(
            text = stringResource(Res.string.about),
            leadingIcon = MeshtasticIcons.Info,
            trailingIcon = MeshtasticIcons.ChevronRight,
        ) {
            onNavigateToAbout()
        }

        AppVersionRows(
            hiddenFeaturesUnlocked = hiddenFeaturesUnlocked,
            appVersionName = appVersionName,
            onUnlockHiddenFeatures = onUnlockHiddenFeatures,
            onPlayChirpyHop = onPlayChirpyHop,
        )
    }
}

/** Opens this app's notification page in the iOS Settings app (iOS 16+). */
private fun openIosNotificationSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenNotificationSettingsURLString) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}

/** Opens this app's page in the iOS Settings app, where the app's language is chosen. */
private fun openIosAppSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}
