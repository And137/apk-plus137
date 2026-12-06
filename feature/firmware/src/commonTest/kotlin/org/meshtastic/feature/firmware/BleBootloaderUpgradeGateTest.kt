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
package org.meshtastic.feature.firmware

import kotlinx.serialization.json.Json
import org.meshtastic.core.model.DeviceHardware
import org.meshtastic.core.model.MaintenanceUf2Manifest
import org.meshtastic.core.model.OtafixBleDfuEntry
import org.meshtastic.core.model.SoftDeviceVariant
import org.meshtastic.feature.firmware.ota.dfu.BootloaderIdentity
import org.meshtastic.feature.firmware.ota.dfu.DfuException
import org.meshtastic.feature.firmware.ota.dfu.requireBootloaderMatches
import org.meshtastic.feature.firmware.ota.dfu.selectBootloaderVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BleBootloaderUpgradeGateTest {

    private val manifest =
        MaintenanceUf2Manifest(
            otafixReleaseTag = "2.6.0",
            otafixBase = "https://github.com/meshtastic/nRF52_Bootloader/releases/download/2.6.0",
            otafixBleDfuByTarget =
            mapOf(
                "rak4631" to
                    OtafixBleDfuEntry(
                        otafixBoardSlug = "wiscore_rak4631_board",
                        softDevice = "6.1.1",
                        bleModel = "WisBlock RAK4631",
                        sha256 = "6241730ee6c376ea5907d7cd0a672455528129379baf72936ed395fe64446cbf",
                    ),
            ),
        )

    private val rak4631 =
        DeviceHardware(
            hwModelSlug = "RAK4631",
            platformioTarget = "rak4631",
            architecture = "nrf52840",
            softDeviceVariant = SoftDeviceVariant.S140_6_1_1,
        )

    private val latest = KotlinVersion(2, 6, 0)

    private fun gate(
        bootloader: BootloaderStatus?,
        hardware: DeviceHardware = rak4631,
        method: FirmwareUpdateMethod = FirmwareUpdateMethod.Ble,
        hasRelease: Boolean = true,
        platformSupported: Boolean = true,
    ) = bleBootloaderUpgradeFor(manifest, hardware, method, hasRelease, bootloader, platformSupported)

    @Test
    fun aPlatformWithoutTheBleBootloaderPathGetsNoOffer() {
        val older = BootloaderStatus(InstalledBootloader.Known(KotlinVersion(2, 5, 0)), latest)
        assertNull(gate(older, platformSupported = false))
    }

    @Test
    fun offersThePinnedPackageForAnOlderBootloader() {
        val zip = assertNotNull(gate(BootloaderStatus(InstalledBootloader.Known(KotlinVersion(2, 5, 0)), latest)))
        assertEquals("wiscore_rak4631_board_bootloader-2.6.0_s140_6.1.1.zip", zip.fileName)
        assertEquals("${manifest.otafixBase}/${zip.fileName}", zip.url)
        assertEquals("WisBlock RAK4631", zip.bleModel)
        assertEquals(SoftDeviceVariant.S140_6_1_1, zip.softDevice)
    }

    @Test
    fun offersForTheSharedLegacyVersion() {
        assertNotNull(gate(BootloaderStatus(InstalledBootloader.OlderThanFirstNumbered, latest)))
    }

    @Test
    fun hiddenWhenTheDeviceReportsNoBootloaderVersion() {
        assertNull(gate(null))
    }

    @Test
    fun hiddenWhenTheBootloaderIsCurrent() {
        assertNull(gate(BootloaderStatus(InstalledBootloader.Known(latest), latest)))
        assertNull(gate(BootloaderStatus(InstalledBootloader.Known(KotlinVersion(2, 7, 0)), latest)))
    }

    @Test
    fun hiddenWhenTheLatestTagHasNoOrder() {
        assertNull(gate(BootloaderStatus(InstalledBootloader.Known(KotlinVersion(2, 5, 0)), latest = null)))
    }

    @Test
    fun hiddenOffBleWithoutAReleaseOrOffNrf52() {
        val older = BootloaderStatus(InstalledBootloader.OlderThanFirstNumbered, latest)
        assertNull(gate(older, method = FirmwareUpdateMethod.Usb))
        assertNull(gate(older, hasRelease = false))
        assertNull(gate(older, hardware = rak4631.copy(architecture = "esp32-s3")))
    }

    @Test
    fun hiddenForAnUnmappedTarget() {
        val older = BootloaderStatus(InstalledBootloader.OlderThanFirstNumbered, latest)
        assertNull(gate(older, hardware = rak4631.copy(platformioTarget = "t-echo")))
    }

    @Test
    fun refusesWhenTheQuirksSoftDeviceDisagreesWithThePackage() {
        val older = BootloaderStatus(InstalledBootloader.OlderThanFirstNumbered, latest)
        assertNull(gate(older, hardware = rak4631.copy(softDeviceVariant = SoftDeviceVariant.S140_7_3_0)))
    }

    @Test
    fun refusesAnUnknownSoftDeviceOrAnUnsafeSlug() {
        val row = manifest.otafixBleDfuByTarget.getValue("rak4631")
        val badSd = manifest.copy(otafixBleDfuByTarget = mapOf("rak4631" to row.copy(softDevice = "8.0.0")))
        assertNull(bootloaderDfuZipFor(badSd, "rak4631", null))
        val badSlug = manifest.copy(otafixBleDfuByTarget = mapOf("rak4631" to row.copy(otafixBoardSlug = "../x")))
        assertNull(bootloaderDfuZipFor(badSlug, "rak4631", null))
    }

    @Test
    fun manifestsWithoutBlePackagesStillParseAndOfferNothing() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString<MaintenanceUf2Manifest>("""{"otafixReleaseTag":"2.6.0","otafixBase":"b"}""")
        assertEquals(emptyMap(), old.otafixBleDfuByTarget)
        assertNull(bootloaderDfuZipFor(old, "rak4631", null))

        val current =
            json.decodeFromString<MaintenanceUf2Manifest>(
                """
                {"otafixReleaseTag":"2.6.0","otafixBase":"b","otafixBleDfuByTarget":{"rak4631":{
                "otafixBoardSlug":"wiscore_rak4631_board","softDevice":"6.1.1","bleModel":"WisBlock RAK4631",
                "sha256":"6241730ee6c376ea5907d7cd0a672455528129379baf72936ed395fe64446cbf"}}}
                """
                    .trimIndent(),
            )
        assertEquals(manifest.otafixBleDfuByTarget, current.otafixBleDfuByTarget)
    }

    @Test
    fun identityMustNameTheBoardAndSoftDevice() {
        val zip = assertNotNull(bootloaderDfuZipFor(manifest, "rak4631", null))

        requireBootloaderMatches(BootloaderIdentity("WisBlock RAK4631", "0.9.2-OTAFIX2.5 s140 6.1.1"), zip)

        val refused =
            listOf(
                BootloaderIdentity("WisMesh Tag", "2.6.0 s140 6.1.1"),
                BootloaderIdentity("WisBlock RAK4631", "2.6.0 s140 7.3.0"),
                BootloaderIdentity(null, "2.6.0 s140 6.1.1"),
                BootloaderIdentity("WisBlock RAK4631", null),
            )
        for (identity in refused) {
            assertFailsWith<DfuException.BootloaderMismatch>(identity.toString()) {
                requireBootloaderMatches(identity, zip)
            }
        }
    }

    @Test
    fun fwPlusXiaoOffersThePlainAndTheSenseBootloaderAndTheDisModelPicks() {
        val upstream262 = manifest.copy(otafixReleaseTag = "2.6.2", otafixBase = "b")

        val zip =
            assertNotNull(bootloaderDfuZipFor(upstream262, "seeed_xiao_nrf52840_kit", SoftDeviceVariant.S140_7_3_0))
        assertEquals("xiao_nrf52840_ble_bootloader-2.6.2_s140_7.3.0.zip", zip.fileName)
        assertEquals("299bd1af94ac86be8828182e29771943db0a43b265a6bd96386130a2b4e77a30", zip.sha256)
        val sense = zip.alternatives.single()
        assertEquals("xiao_nrf52840_ble_sense_bootloader-2.6.2_s140_7.3.0.zip", sense.fileName)
        assertEquals("05b672dc986ffba3f165877101c328271a1d2494a5a5493c65b8e39bf7f6ba71", sense.sha256)

        assertEquals(zip, selectBootloaderVariant(BootloaderIdentity("XIAO nRF52840", "2.6.1 s140 7.3.0"), zip))
        assertEquals(sense, selectBootloaderVariant(BootloaderIdentity("XIAO nRF52840 Sense", "2.6.1 s140 7.3.0"), zip))
        assertFailsWith<DfuException.BootloaderMismatch> {
            selectBootloaderVariant(BootloaderIdentity("XIAO nRF52840 Sense", "2.6.1 s140 6.1.1"), zip)
        }
        assertFailsWith<DfuException.BootloaderMismatch> {
            selectBootloaderVariant(BootloaderIdentity("ProMicro NRF52840", "2.6.1 s140 7.3.0"), zip)
        }

        // The digest is pinned per release: another tag offers nothing rather than a package it cannot verify.
        assertNull(bootloaderDfuZipFor(manifest, "seeed_xiao_nrf52840_kit", null))
    }

    @Test
    fun aRowTheManifestCarriesWinsOverTheFwPlusOne() {
        val row = OtafixBleDfuEntry("xiao_nrf52840_ble", "7.3.0", "XIAO nRF52840", "a".repeat(64))
        val withXiao =
            manifest.copy(otafixReleaseTag = "2.6.2", otafixBleDfuByTarget = mapOf("seeed_xiao_nrf52840_kit" to row))

        assertEquals(row.sha256, bootloaderDfuZipFor(withXiao, "seeed_xiao_nrf52840_kit", null)?.sha256)
    }

    @Test
    fun rakKillerV2UsesThePromicroRowAndTargetList() {
        val promicro = OtafixBleDfuEntry("promicro_nrf52840", "6.1.1", "ProMicro NRF52840", "b".repeat(64))
        val withPromicro =
            manifest.copy(
                otafixBleDfuByTarget = mapOf("nrf52_promicro_diy_tcxo" to promicro),
                otafixSupportedTargets = listOf("nrf52_promicro_diy_tcxo"),
            )

        val zip = assertNotNull(bootloaderDfuZipFor(withPromicro, "rak_killer_v2", null))
        assertEquals("promicro_nrf52840_bootloader-2.6.0_s140_6.1.1.zip", zip.fileName)
        assertEquals("ProMicro NRF52840", zip.bleModel)
        assertTrue(otafixSupportsTarget(withPromicro, "rak_killer_v2"))
    }

    @Test
    fun bleUdpBridgeBuildsTakeTheBootloaderOfTheirBoard() {
        val promicro = OtafixBleDfuEntry("promicro_nrf52840", "6.1.1", "ProMicro NRF52840", "b".repeat(64))
        val rak = OtafixBleDfuEntry("wiscore_rak4631_board", "6.1.1", "WisBlock RAK4631", "c".repeat(64))
        val upstream =
            manifest.copy(
                otafixReleaseTag = "2.6.2",
                otafixBleDfuByTarget = mapOf("nrf52_promicro_diy_tcxo" to promicro, "rak4631" to rak),
                otafixSupportedTargets = listOf("nrf52_promicro_diy_tcxo", "rak4631"),
            )

        assertEquals(rak.sha256, bootloaderDfuZipFor(upstream, "rak4631_bleudp", null)?.sha256)
        assertEquals(promicro.sha256, bootloaderDfuZipFor(upstream, "nrf52_promicro_diy_tcxo_bleudp", null)?.sha256)
        assertEquals(promicro.sha256, bootloaderDfuZipFor(upstream, "rak_killer_v2_bleudp", null)?.sha256)
        assertTrue(otafixSupportsTarget(upstream, "rak4631_bleudp"))
        assertTrue(otafixSupportsTarget(upstream, "rak_killer_v2_bleudp"))

        val xiao = assertNotNull(bootloaderDfuZipFor(upstream, "seeed_xiao_nrf52840_kit_bleudp", null))
        assertEquals("xiao_nrf52840_ble_bootloader-2.6.2_s140_7.3.0.zip", xiao.fileName)
        assertEquals("xiao_nrf52840_ble_sense_bootloader-2.6.2_s140_7.3.0.zip", xiao.alternatives.single().fileName)
    }
}
