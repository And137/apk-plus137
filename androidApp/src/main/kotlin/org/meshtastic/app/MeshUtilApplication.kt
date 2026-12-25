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
package org.meshtastic.app

import android.app.ActivityManager
import android.app.Application
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.ContentProvider
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StrictMode
import androidx.annotation.RequiresApi
import androidx.collection.intSetOf
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import coil3.ImageLoader
import coil3.SingletonImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.factory.KoinWorkerFactory
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.plugin.module.dsl.startKoin
import org.meshtastic.app.di.AndroidKoinApp
import org.meshtastic.app.slots.CardActivities
import org.meshtastic.app.slots.SlotRegistry
import org.meshtastic.app.slots.SlotState
import org.meshtastic.core.common.ContextServices
import org.meshtastic.core.common.SlotContext
import org.meshtastic.core.common.log.RoomPoolTimeoutLog
import org.meshtastic.core.common.publishCardDevice
import org.meshtastic.core.database.DatabaseManager
import org.meshtastic.core.model.ConnectionState
import org.meshtastic.core.repository.MeshPrefs
import org.meshtastic.core.repository.NodeRepository
import org.meshtastic.core.repository.PlatformAnalytics
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.core.resources.Res
import org.meshtastic.core.resources.discovery_interrupted_scan_restored
import org.meshtastic.core.resources.getStringSuspend
import org.meshtastic.core.service.MeshLogCleanup
import org.meshtastic.core.service.worker.MeshLogCleanupWorker
import org.meshtastic.feature.discovery.DiscoveryScanEngine
import org.meshtastic.feature.widget.LocalStatsWidgetReceiver
import org.meshtastic.feature.widget.TelemetryWidgetReceiver
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * [android.app.ApplicationExitInfo.getDescription] reported by Android 17's per-app memory ceiling (zram-swap kill).
 */
private const val MEMORY_LIMITER_ANON_SWAP_REASON = "MemoryLimiter:AnonSwap"
private const val MEMORY_LIMITER_PREFS_NAME = "memory_limiter_exit_check"
private const val KEY_LAST_REPORTED_EXIT_TIMESTAMP = "last_reported_exit_timestamp"
private const val MEMORY_LIMITER_SCAN_DEPTH = 5

/** Providers a card 2+ process starts itself (see MeshUtilApplication.startProvidersInSlotProcess). */
private val SLOT_PROCESS_PROVIDERS =
    listOf(
        "androidx.startup.InitializationProvider",
        "org.jetbrains.compose.resources.AndroidContextProvider",
        "org.maplibre.compose.mlnffi.AndroidContextProvider",
    )

/** MeshPrefs value for "no device selected" (core:prefs MeshPrefsImpl.NO_DEVICE_SELECTED). */
private const val NO_DEVICE_ADDRESS = "n"

/**
 * The main application class for Meshtastic.
 *
 * This class initializes core application components using Koin for dependency injection.
 */
open class MeshUtilApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {

    // SupervisorJob alone only isolates siblings: a failed child still reaches the global uncaught
    // handler. These launches are best-effort background init, so report rather than escalate.
    private val applicationScopeExceptionHandler = CoroutineExceptionHandler { context, throwable ->
        Logger.e(throwable) { "Background application init failed in $context" }
    }

    @Suppress("InjectDispatcher") // built with the Application, before Koin can inject anything
    protected val applicationScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default + applicationScopeExceptionHandler)

    /**
     * False when this device can't load the bundled SQLite that every database open goes through. Koin is then never
     * started, and MainActivity shows only [UnsupportedDeviceScreen].
     */
    var isSupportedDevice: Boolean = true
        private set

    /** apk-plus137 multi-node cards: the store every card process shares for the card bar. */
    val slotRegistry: SlotRegistry by lazy { SlotRegistry(this, applicationScope) }

    /** Supplies Coil's process-wide loader without retaining an Activity in its singleton factory. */
    override fun newImageLoader(context: Context): ImageLoader = get<ImageLoader>()

    override fun onCreate() {
        super.onCreate()
        RoomPoolTimeoutLog.install()
        if (BuildConfig.DEBUG) enableDebugVmPolicy()
        ContextServices.app = this
        configureFlavorApplication(BuildConfig.APPLICATION_ID)

        isSupportedDevice = bundledSqliteLoads(::loadBundledSqlite)
        if (!isSupportedDevice) {
            disableAppEntryPoints()
            return
        }

        if (!SlotContext.isMainSlot) {
            startProvidersInSlotProcess()
            // A card closed from another card's bar ends its own screens (apk-plus137).
            registerActivityLifecycleCallbacks(CardActivities)
        }

        // apk-plus137 multi-node cards: WorkManager belongs to card 1's process only (a card 2+ process must not
        // initialise it, or it would run card 1's jobs too).
        startKoin<AndroidKoinApp> {
            androidContext(this@MeshUtilApplication)
            if (SlotContext.isMainSlot) workManagerFactory()
        }

        if (SlotContext.isMainSlot) startBackgroundInit() else startSlotBackgroundInit()
        publishSlotState()
    }

    /** Open so a test can stand in for the device's linker; the host JVM has no `libsqliteJni.so` to load by name. */
    protected open fun loadBundledSqlite() = System.loadLibrary(BUNDLED_SQLITE_LIBRARY)

    /**
     * Launches the best-effort init that does not have to finish before the first Activity: re-enabling entry points a
     * failed SQLite load disabled, log cleanup, the previous-exit report, the widget preview, the active database, and
     * discovery-scan recovery. Open so a test can boot the real Application without any of it — chiefly the database,
     * whose connection is what makes an un-terminated Application unsafe.
     */
    protected open fun startBackgroundInit() {
        applicationScope.launch { restoreAppEntryPoints() }

        // Schedule periodic MeshLog cleanup. Off-main: WorkManager uses on-demand init here
        // (the startup provider is removed), so getInstance() opens WorkManager's Room DB.
        applicationScope.launch { scheduleMeshLogCleanup() }

        // ApplicationExitInfo requires API 30+. A "MemoryLimiter:AnonSwap" reason means Android 17's per-app
        // memory ceiling zram-swapped then killed the previous process — see reportMemoryLimiterExitIfPresent.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applicationScope.launch { reportMemoryLimiterExitIfPresent() }
        }

        // Generate and publish widget preview for Android 15+ widget picker
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            applicationScope.launch {
                suspend fun pushPreview(
                    receiver: KClass<out GlanceAppWidgetReceiver> = LocalStatsWidgetReceiver::class,
                ) {
                    try {
                        Logger.i { "Pushing generated widget preview..." }
                        val result =
                            GlanceAppWidgetManager(this@MeshUtilApplication)
                                .setWidgetPreviews(
                                    receiver,
                                    intSetOf(AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN),
                                )
                        Logger.i { "setWidgetPreviews result: $result" }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                        Logger.e(e) { "Failed to set widget preview" }
                    }
                }

                pushPreview()
                // The Telemetry preview is mock data only, so it is pushed once.
                pushPreview(TelemetryWidgetReceiver::class)

                val widgetStateProvider: org.meshtastic.feature.widget.LocalStatsWidgetStateProvider = get()
                try {
                    // Wait for real data for up to 30 seconds before pushing an updated preview
                    withTimeout(30.seconds) {
                        widgetStateProvider.state.first { it.showContent && it.nodeShortName != null }
                    }

                    Logger.i { "Real node data acquired. Pushing updated widget preview." }
                    pushPreview()
                } catch (e: TimeoutCancellationException) {
                    Logger.i(e) { "Timed out waiting for real node data for widget preview." }
                }
            }
        }

        // Initialize DatabaseManager asynchronously with current device address so DAO consumers have an active DB
        applicationScope.launch {
            val dbManager: DatabaseManager = get()
            val meshPrefs: MeshPrefs = get()
            dbManager.init(meshPrefs.deviceAddress.value)
        }

        // Restore a radio left detuned by a discovery scan that was interrupted (crash, BLE loss, process death)
        // before it could restore the home LoRa config itself. Never returns; watches reconnects for the app's life.
        // The engine stays UI-free — we localize the "restored" notice here and push it through the app-wide alert.
        applicationScope.launch {
            val scanEngine: DiscoveryScanEngine = get()
            val serviceRepository: ServiceRepository = get()
            scanEngine.restoreInterruptedSessionsOnReconnect { homePreset ->
                serviceRepository.setErrorMessage(
                    getStringSuspend(Res.string.discovery_interrupted_scan_restored, homePreset),
                    Severity.Warn,
                )
            }
        }
    }

    /**
     * apk-plus137: manifest content providers start only in the app's main process, but several libraries initialise
     * through them: androidx.startup (Kable BLE, process lifecycle, emoji, OkHttp), the Compose resources context and
     * the MapLibre context. A card 2+ process starts them itself, before anything uses them.
     */
    @Suppress("DEPRECATION") // getProviderInfo(ComponentName, Int): the flags overload needs API 33
    private fun startProvidersInSlotProcess() {
        SLOT_PROCESS_PROVIDERS.forEach { name ->
            runCatching {
                val info = packageManager.getProviderInfo(ComponentName(this, name), PackageManager.GET_META_DATA)
                val provider = Class.forName(name).getDeclaredConstructor().newInstance() as ContentProvider
                provider.attachInfo(this, info)
            }
                .onFailure { Logger.w(it) { "Card process: provider $name not started" } }
        }
    }

    /** apk-plus137: keeps this card's entry in [slotRegistry] (node, address, connection) current for the card bar. */
    private fun publishSlotState() {
        applicationScope.launch {
            val serviceRepository: ServiceRepository = get()
            val nodeRepository: NodeRepository = get()
            val meshPrefs: MeshPrefs = get()
            combine(serviceRepository.connectionState, nodeRepository.ourNodeInfo, meshPrefs.deviceAddress) {
                    state,
                    node,
                    address,
                ->
                Triple(
                    node?.user?.short_name?.takeIf { it.isNotBlank() },
                    address?.takeIf { it.isNotBlank() && it != NO_DEVICE_ADDRESS },
                    when (state) {
                        ConnectionState.Connected -> SlotState.Connected
                        ConnectionState.Connecting -> SlotState.Connecting
                        else -> SlotState.Disconnected
                    },
                )
            }
                .distinctUntilChanged()
                .collect { (name, address, state) ->
                    slotRegistry.publish(name, address, state)
                    publishCardDevice(address)
                }
        }
    }

    /**
     * apk-plus137: the init of a multi-node card (slot 2+) process. It opens its own node database and cleans its own
     * mesh log (as desktop does, without WorkManager); widgets, the exit report and discovery recovery stay with
     * card 1.
     */
    private fun startSlotBackgroundInit() {
        applicationScope.launch {
            val dbManager: DatabaseManager = get()
            val meshPrefs: MeshPrefs = get()
            dbManager.init(meshPrefs.deviceAddress.value)
        }
        applicationScope.launch { get<MeshLogCleanup>().runHourly() }
    }

    /**
     * Stops the background init launched by [startBackgroundInit]. Cancellation is not a join: work already inside an
     * uninterruptible native call (a database open) runs on past this, which is why [onTerminate] still has to close
     * the database afterwards.
     */
    private fun cancelBackgroundInit() {
        applicationScope.cancel()
    }

    override fun onTerminate() {
        // cancel() not cancelAndJoin(): joining under runBlocking on the main thread can deadlock.
        cancelBackgroundInit()
        if (!isSupportedDevice) return super.onTerminate()
        try {
            runBlocking { get<DatabaseManager>().close() }
        } finally {
            super.onTerminate()
            org.koin.core.context.stopKoin()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun reportMemoryLimiterExitIfPresent() {
        // getHistoricalProcessExitReasons() returns a persistent record, not a queue, so the timestamp
        // watermark keeps a kill from being re-reported on every cold start. Scanning a few records
        // (newest first) instead of just index 0 matters: a crash during the restart that follows a
        // limiter kill slides the AnonSwap record down the list, and the newest entry alone would miss it.
        val prefs = getSharedPreferences(MEMORY_LIMITER_PREFS_NAME, Context.MODE_PRIVATE)
        val watermark = prefs.getLong(KEY_LAST_REPORTED_EXIT_TIMESTAMP, -1L)
        val kill =
            getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(null, 0, MEMORY_LIMITER_SCAN_DEPTH)
                ?.firstOrNull {
                    // contains(), not equality: OEMs may decorate the description as the rollout expands.
                    it.description?.contains(MEMORY_LIMITER_ANON_SWAP_REASON) == true && it.timestamp > watermark
                } ?: return

        // Synchronous commit() before telemetry: this path runs precisely when the OS has been killing this
        // process, and an apply() lost to another death would re-report the same kill. Background thread.
        if (!prefs.edit().putLong(KEY_LAST_REPORTED_EXIT_TIMESTAMP, kill.timestamp).commit()) return

        // Force PlatformAnalytics construction so its Kermit log writers (Crashlytics/Datadog) are
        // registered before we log, even though nothing else has injected it yet this early in startup.
        get<PlatformAnalytics>()

        // Unlike the recoverable, environment-driven states ExpectedCondition.kt guards against (BLE off,
        // a denied permission), a memory-ceiling kill means this process's own footprint was too large —
        // an actionable engineering signal, so it is deliberately reported as a non-fatal (Error), not a
        // rate-only breadcrumb.
        // getPss()/getRss() return 0 when the system didn't capture them; don't report that as "0KB".
        fun formatKb(kiloBytes: Long) = if (kiloBytes > 0) "${kiloBytes}KB" else "unreported"
        Logger.e {
            "Previous process exit: $MEMORY_LIMITER_ANON_SWAP_REASON " +
                "pss=${formatKb(kill.pss)} rss=${formatKb(kill.rss)}"
        }
    }

    private fun scheduleMeshLogCleanup() {
        val cleanupRequest =
            PeriodicWorkRequestBuilder<MeshLogCleanupWorker>(repeatInterval = 1.hours.toJavaDuration()).build()

        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork(
                MeshLogCleanupWorker.WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                cleanupRequest,
            )
    }

    /**
     * Dead unless WorkManager falls back to on-demand init: [workManagerFactory] initializes it eagerly during
     * [startKoin]. Constructed rather than resolved because nothing declares a [WorkerFactory] in the graph.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(KoinWorkerFactory()).build()
}

/** Logs hidden-API reflection, such as the GATT cache refresh, and implicit URI permission grants. */
private fun enableDebugVmPolicy() {
    val policy = StrictMode.VmPolicy.Builder()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) policy.detectNonSdkApiUsage()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) policy.detectImplicitUriPermissionGrant()
    StrictMode.setVmPolicy(policy.penaltyLog().build())
}
