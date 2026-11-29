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
package org.meshtastic.ios.di

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.koin.core.annotation.Module
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single
import org.meshtastic.core.common.BuildConfigProvider
import org.meshtastic.core.common.di.PROCESS_LIFECYCLE
import org.meshtastic.ios.IosBuildConfig

/**
 * Process-wide [LifecycleOwner] that stays [Lifecycle.State.RESUMED], the iOS stand-in for Android's
 * `ProcessLifecycleOwner` (same as the desktop shell). Foreground/background tracking comes later with BLE background
 * work.
 */
internal class IosProcessLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)

    init {
        registry.currentState = Lifecycle.State.RESUMED
    }

    override val lifecycle: Lifecycle
        get() = registry
}

/** iOS platform infrastructure: [BuildConfigProvider] and the process [Lifecycle]. */
@Module
class IosPlatformModule {

    /** Values generated at build time by `generateIosBuildConfig`. */
    @Single
    fun buildConfigProvider(): BuildConfigProvider = object : BuildConfigProvider {
        override val isDebug: Boolean = IosBuildConfig.IS_DEBUG
        override val applicationId: String = IosBuildConfig.APPLICATION_ID
        override val versionCode: Int = IosBuildConfig.VERSION_CODE
        override val versionName: String = IosBuildConfig.VERSION_NAME
        override val absoluteMinFwVersion: String = IosBuildConfig.ABS_MIN_FW_VERSION
        override val minFwVersion: String = IosBuildConfig.MIN_FW_VERSION
        override val plusBuild: Int = IosBuildConfig.PLUS_BUILD
    }

    // LifecycleRegistry holds its owner weakly, so the owner is a definition too.
    @Single internal fun processLifecycleOwner(): IosProcessLifecycleOwner = IosProcessLifecycleOwner()

    @Single
    @Named(PROCESS_LIFECYCLE)
    internal fun processLifecycle(owner: IosProcessLifecycleOwner): Lifecycle = owner.lifecycle
}
