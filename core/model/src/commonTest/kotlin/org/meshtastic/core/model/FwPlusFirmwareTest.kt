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
package org.meshtastic.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FwPlusFirmwareTest {

    @Test
    fun fwPlusVersionIsReadFromOldAndBoardSuffixedVersions() {
        assertEquals(1371, fwPlusVersionOf("2.8.3.1371PR"))
        assertEquals(1373, fwPlusVersionOf("2.8.3.1373He3"))
        assertEquals(1373, fwPlusVersionOf("2.8.3.1373nF"))
        // BMnode (nrf52_promicro_diy_bmnode) reports "nB" after the build.
        assertEquals(13723, fwPlusVersionOf("2.8.3.13723nB"))
        // Build 10 and later keep the 137 prefix: "137" + "10".
        assertEquals(13710, fwPlusVersionOf("2.8.3.13710HyPR"))
        assertEquals(137123, fwPlusVersionOf("2.8.3.137123nF"))
        assertNull(fwPlusVersionOf("2.8.2.d5f1619"))
        assertNull(fwPlusVersionOf("2.8.3.1372abc"))
        assertNull(fwPlusVersionOf(null))
    }

    @Test
    fun aFwPlusNodeMatchesTheReleaseVersionWithItsBoardSuffix() {
        assertTrue(firmwareVersionMatches("2.8.3.1373He3", "2.8.3.1373"))
        assertTrue(firmwareVersionMatches("2.8.3.13723nB", "2.8.3.13723"))
        assertTrue(firmwareVersionMatches("2.8.3.1373HyPR", "2.8.3.1373"))
        assertTrue(firmwareVersionMatches("2.7.26.54e0d8d", "2.7.26.54e0d8d"))
        assertFalse(firmwareVersionMatches("2.8.3.1372He3", "2.8.3.1373"))
        assertFalse(firmwareVersionMatches("2.8.3.13730He3", "2.8.3.1373")) // another build, not a suffix
        assertTrue(firmwareVersionMatches("2.8.3.13710Hy", "2.8.3.13710"))
        assertFalse(firmwareVersionMatches("2.8.3.13710Hy", "2.8.3.1371")) // build 10 is not build 1
        assertFalse(firmwareVersionMatches(null, "2.8.3.1373"))
    }

    @Test
    fun aGitHubReleaseBecomesAFirmwareRelease() {
        val release =
            NetworkFwPlusRelease(
                tagName = "v2.8.3.1373",
                name = "firmware+ build 1373 (2.8.3.1373)",
                body = "notes",
                htmlUrl = "https://github.com/And137/firmware-plus137/releases/tag/v2.8.3.1373",
            )
                .asFirmwareRelease()
        assertEquals("v2.8.3.1373", release?.id)
        assertEquals("firmware+ build 1373 (2.8.3.1373)", release?.title)
        assertEquals("", release?.zipUrl)
        assertNull(NetworkFwPlusRelease(tagName = "v2.8.3.1374", draft = true).asFirmwareRelease())
    }

    @Test
    fun privateHwFwPlusBoardsGetAFallbackEntry() {
        val hw = fwPlusFallbackHardware(255, "hydraE22P_psram")
        assertEquals("hydraE22P_psram", hw?.platformioTarget)
        assertEquals(true, hw?.isEsp32Arc)
        val rakKiller = fwPlusFallbackHardware(255, "rak_killer_v2")
        assertEquals("rak_killer_v2", rakKiller?.platformioTarget)
        assertEquals(true, rakKiller?.isNrf52Arc)
        assertEquals(true, rakKiller?.requiresDfu)
        assertNull(fwPlusFallbackHardware(255, "unknown-board"))
        assertNull(fwPlusFallbackHardware(255, null))
    }

    @Test
    fun bleUdpBridgeBuildsAreKnownByTheirPioEnv() {
        assertTrue(isFwPlusBleUdpBridgeBuild("seeed_xiao_nrf52840_kit_bleudp"))
        assertTrue(isFwPlusBleUdpBridgeBuild("rak4631_bleudp"))
        assertFalse(isFwPlusBleUdpBridgeBuild("seeed_xiao_nrf52840_kit"))
        assertFalse(isFwPlusBleUdpBridgeBuild(""))
        assertFalse(isFwPlusBleUdpBridgeBuild(null))
    }

    @Test
    fun bleUdpBuildsResolveAsTheirBoardAndKeepTheirOwnUpdateFiles() {
        assertEquals("rak4631", fwPlusBaseEnv("rak4631_bleudp"))
        assertEquals("rak4631", fwPlusBaseEnv("rak4631"))
        assertNull(fwPlusBaseEnv(null))
        val xiao = DeviceHardware(architecture = "nrf52840", platformioTarget = "seeed_xiao_nrf52840_kit")
        assertEquals(
            "seeed_xiao_nrf52840_kit_bleudp",
            xiao.withFwPlusVariantTarget("seeed_xiao_nrf52840_kit_bleudp").platformioTarget,
        )
        assertEquals(
            "seeed_xiao_nrf52840_kit",
            xiao.withFwPlusVariantTarget("seeed_xiao_nrf52840_kit").platformioTarget,
        )
        assertEquals("seeed_xiao_nrf52840_kit", xiao.withFwPlusVariantTarget(null).platformioTarget)
        // PRIVATE_HW RAK Killer: the stand-in entry comes from the base env.
        val killer =
            fwPlusFallbackHardware(255, fwPlusBaseEnv("rak_killer_v2_bleudp"))
                ?.withFwPlusVariantTarget("rak_killer_v2_bleudp")
        assertEquals("rak_killer_v2_bleudp", killer?.platformioTarget)
    }

    @Test
    fun bmnodeResolvesAsTheProMicroAndKeepsItsOwnUpdateFiles() {
        assertEquals("nrf52_promicro_diy_tcxo", fwPlusBaseEnv("nrf52_promicro_diy_bmnode"))
        val promicro = DeviceHardware(architecture = "nrf52840", platformioTarget = "nrf52_promicro_diy_tcxo")
        assertEquals(
            "nrf52_promicro_diy_bmnode",
            promicro.withFwPlusVariantTarget("nrf52_promicro_diy_bmnode").platformioTarget,
        )
        // No bridge build exists for it, so no standard / bridge choice.
        assertFalse(fwPlusHasBleUdpVariant("nrf52_promicro_diy_bmnode"))
        assertTrue(fwPlusHasBleUdpVariant("nrf52_promicro_diy_tcxo"))
    }

    @Test
    fun hydraBlegraceResolvesAsTheHydraAndKeepsItsOwnUpdateFiles() {
        assertEquals("hydra", fwPlusBaseEnv("hydra_blegrace"))
        assertEquals("hydra", fwPlusBaseEnv("hydra"))
        val hydra = DeviceHardware(architecture = "esp32", platformioTarget = "hydra")
        assertEquals("hydra_blegrace", hydra.withFwPlusVariantTarget("hydra_blegrace").platformioTarget)
        assertEquals("hydra", hydra.withFwPlusVariantTarget("hydra").platformioTarget)
        assertFalse(fwPlusHasBleUdpVariant("hydra_blegrace"))
        assertEquals(13728, fwPlusVersionOf("2.8.3.13728HyG"))
        assertTrue(firmwareVersionMatches("2.8.3.13728HyG", "2.8.3.13728"))
    }

    @Test
    fun variantChoiceIsOfferedOnlyForBoardsWithBothBuilds() {
        assertTrue(fwPlusHasBleUdpVariant("seeed_xiao_nrf52840_kit"))
        assertTrue(fwPlusHasBleUdpVariant("seeed_xiao_nrf52840_kit_bleudp"))
        assertTrue(fwPlusHasBleUdpVariant("nrf52_promicro_diy_tcxo"))
        assertTrue(fwPlusHasBleUdpVariant("rak_killer_v2_bleudp"))
        assertFalse(fwPlusHasBleUdpVariant("t-echo"))
        assertFalse(fwPlusHasBleUdpVariant("heltec-v3"))
        assertFalse(fwPlusHasBleUdpVariant(null))
    }

    @Test
    fun variantEnvSwitchesBetweenTheTwoBuilds() {
        assertEquals("rak4631_bleudp", fwPlusVariantEnv("rak4631", bridge = true))
        assertEquals("rak4631_bleudp", fwPlusVariantEnv("rak4631_bleudp", bridge = true))
        assertEquals("rak4631", fwPlusVariantEnv("rak4631_bleudp", bridge = false))
        assertEquals("rak4631", fwPlusVariantEnv("rak4631", bridge = false))
        assertNull(fwPlusVariantEnv(null, bridge = true))
    }

    @Test
    fun fwPlusChannelsNeedBuild13729() {
        assertEquals(16, fwPlusMaxChannels(13729))
        assertEquals(8, fwPlusMaxChannels(13728))
        assertEquals(8, fwPlusMaxChannels(null))
        assertTrue(isFwPlusExtChannel(8))
        assertTrue(isFwPlusExtChannel(15))
        assertFalse(isFwPlusExtChannel(7))
        assertFalse(isFwPlusExtChannel(16))
    }

    @Test
    fun fwPlusSlotsSkipThePkiMessageChannel() {
        for (slot in 0..7) assertEquals(slot, messageChannelOfSlot(slot))
        assertEquals(9, messageChannelOfSlot(8))
        assertEquals(16, messageChannelOfSlot(15))
        for (slot in 0..15) assertEquals(slot, slotOfMessageChannel(messageChannelOfSlot(slot)))
        assertNull(slotOfMessageChannel(NodeAddress.PKC_CHANNEL_INDEX))
    }

    @Test
    fun contactKeysReadTwoDigitChannels() {
        assertEquals(16, ContactKey("16^all").channelOrNull)
        assertEquals("^all", ContactKey("16^all").addressString)
        assertEquals(10, ContactKey("10!a1b2c3d4").channelOrNull)
        assertEquals("!a1b2c3d4", ContactKey("10!a1b2c3d4").addressString)
        assertEquals(8, ContactKey("8!a1b2c3d4").channelOrNull)
        assertEquals(0, ContactKey("0^all").channelOrNull)
        assertEquals("16^all", ContactKey.broadcast(16).value)
        assertNull(ContactKey("!a1b2c3d4").channelOrNull)
    }

    @Test
    fun theMeshPlusHelloMatchesTheFirmwareNonce() {
        assertEquals(0xF137C4A9L, FW_PLUS_CLIENT_HEARTBEAT_NONCE.toLong() and 0xFFFFFFFFL)
    }
}
