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

import org.meshtastic.buildlogic.isIosDeviceBuild
import org.meshtastic.buildlogic.resolveVersionInfo

// The iOS host shell: aggregates the shared KMP graph into one static framework (`MeshPlus`) that the Xcode
// project in `iosApp/MeshPlus137` links and hosts through `MainViewControllerKt.MainViewController()`.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.meshtastic.koin)
    alias(libs.plugins.meshtastic.detekt)
    alias(libs.plugins.meshtastic.spotless)
}

private val frameworkName = "MeshPlus"

// ── Generate IosBuildConfig ──────────────────────────────────────────────────
// Same values the desktop shell gets from generateDesktopBuildConfig, derived from config.properties.
@CacheableTask
abstract class GenerateIosBuildConfigTask : DefaultTask() {
    @get:Input abstract val content: Property<String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        dir.resolve("IosBuildConfig.kt").writeText(content.get())
    }
}

val versionInfo = resolveVersionInfo()
val resolvedIsDebug: Boolean = providers.gradleProperty("ios.release").map { !it.toBoolean() }.getOrElse(true)
val buildConfigOutputDir = layout.buildDirectory.dir("generated/buildconfig")

val generateBuildConfig =
    tasks.register<GenerateIosBuildConfigTask>("generateIosBuildConfig") {
        group = "build"
        description = "Generate Mesh+ 137 iOS build configuration."
        content.set(
            """
            |package org.meshtastic.ios
            |
            |/** Auto-generated from config.properties and git at build time. Do not edit. */
            |object IosBuildConfig {
            |    const val VERSION_CODE: Int = ${versionInfo.versionCode}
            |    const val VERSION_NAME: String = "${versionInfo.versionName}"
            |    const val PLUS_BUILD: Int = ${versionInfo.plusBuild}
            |    const val IS_DEBUG: Boolean = $resolvedIsDebug
            |    const val APPLICATION_ID: String = "io.github.and137.meshplus137"
            |    const val MIN_FW_VERSION: String = "${versionInfo.minFwVersion}"
            |    const val ABS_MIN_FW_VERSION: String = "${versionInfo.absMinFwVersion}"
            |}
            """
                .trimMargin(),
        )
        outputDir.set(buildConfigOutputDir.map { it.dir("org/meshtastic/ios") })
    }

kotlin {
    val iosTargets = buildList {
        add(iosSimulatorArm64())
        if (isIosDeviceBuild()) add(iosArm64())
    }
    iosTargets.forEach { target ->
        target.binaries.framework {
            baseName = frameworkName
            isStatic = true
        }
    }

    compilerOptions { optIn.add("kotlinx.cinterop.ExperimentalForeignApi") }

    sourceSets {
        iosMain {
            kotlin.srcDir(generateBuildConfig.map { buildConfigOutputDir })
            dependencies {
                implementation(projects.core.common)
                implementation(projects.core.di)
                implementation(projects.core.model)
                implementation(projects.core.navigation)
                implementation(projects.core.repository)
                implementation(projects.core.domain)
                implementation(projects.core.data)
                implementation(projects.core.database)
                implementation(projects.core.datastore)
                implementation(projects.core.prefs)
                implementation(projects.core.network)
                implementation(projects.core.takserver)
                implementation(projects.core.resources)
                implementation(projects.core.service)
                implementation(projects.core.ui)
                implementation(projects.core.ble)
                implementation(projects.core.fwplus)
                implementation(libs.meshtastic.protobufs)

                implementation(projects.feature.settings)
                implementation(projects.feature.docs)
                implementation(projects.feature.node)
                // Its iOS SceneViewer draws through a factory the app registers (DeviceModelBridge.kt).
                implementation("io.github.sceneview:sceneview-compose:${libs.versions.sceneview.get()}")
                implementation(projects.feature.messaging)
                implementation(projects.feature.connections)
                implementation(projects.feature.map)
                // The MapLibre map surfaces, as on desktop; maplibre-compose links its own Metal renderer on iOS.
                implementation(projects.feature.mapMaplibre)
                implementation(projects.feature.discovery)
                implementation(projects.feature.firmware)
                implementation(projects.feature.wifiProvision)
                implementation(projects.feature.intro)

                implementation(libs.compose.multiplatform.runtime)
                implementation(libs.compose.multiplatform.foundation)
                implementation(libs.compose.multiplatform.material3)
                implementation(libs.compose.multiplatform.ui)
                implementation(libs.compose.multiplatform.resources)
                implementation(libs.jetbrains.navigation3.ui)
                implementation(libs.jetbrains.lifecycle.viewmodel.navigation3)
                implementation(libs.jetbrains.lifecycle.viewmodel.compose)
                implementation(libs.jetbrains.lifecycle.runtime.compose)

                implementation(libs.koin.core)
                implementation(libs.koin.compose.viewmodel)

                implementation(libs.coil)
                implementation(libs.coil.network.ktor3)
                implementation(libs.coil.svg)

                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.core)
                implementation(libs.kermit)
                implementation(libs.okio)

                implementation(libs.ktor.client.darwin)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.client.logging)
                implementation(libs.ktor.serialization.kotlinx.json)

                implementation(libs.androidx.datastore.preferences)
                implementation(libs.androidx.datastore)
                implementation(libs.androidx.room.runtime)
                implementation(libs.androidx.sqlite.bundled)
            }
        }
    }
}
