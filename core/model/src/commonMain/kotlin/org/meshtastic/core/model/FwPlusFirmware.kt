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

/**
 * firmware-plus137 firmware versions end in "137<build>" plus a board suffix: up to build 1371 only P (E22P) / R
 * (PSRAM), e.g. "2.8.3.1371PR"; from 1372 a board code first ("Hy", "HyPR", "nF", "nB", "Xn", "Xs", "HeW", "He3", ...).
 * A board code starts with a capital letter, or is "n" and a capital ("nF" Pro Micro, "nB" BMnode), which keeps
 * upstream versions ending in a lowercase hex commit hash out.
 */
private val FW_PLUS_FIRMWARE_VERSION = Regex("""^\d+\.\d+\.\d+\.(137\d+)(?:n[A-Z]|[A-Z][A-Za-z0-9]{0,4})?$""")

/**
 * The first FW+ version with the flood guard, the ignored / favorite OnDemand lists and the routing table reset admin
 * command.
 */
const val FW_PLUS_FLOOD_GUARD_MIN_VERSION = 1377

/**
 * The first FW+ version that answers routing errors, the packet log and Broadcast Assist stats only to nodes holding
 * one of its admin keys, and makes every other node wait three times as long between OnDemand answers.
 */
const val FW_PLUS_ADMIN_ONDEMAND_MIN_VERSION = 13713

/** The first FW+ version with manual next hops (`ModuleConfig.manual_routes`) and the routing table's manual flag. */
const val FW_PLUS_MANUAL_ROUTES_MIN_VERSION = 13714

/** The first FW+ version answering OnDemand REQUEST_NODE_ID_LISTS (whole favorite and ignored lists). */
const val FW_PLUS_NODE_ID_LISTS_MIN_VERSION = 13716

/** The first FW+ build that answers the OnDemand sender table (loudest senders of the last hour). */
const val FW_PLUS_SENDER_TABLE_MIN_VERSION = 13720

/**
 * The first FW+ build whose `set_favorite_node` marks any node, also one it has not heard. Older FW+ and stock firmware
 * mark only a node in their node list, and confirm the change for any other node all the same.
 */
const val FW_PLUS_FAVORITE_ANY_NODE_MIN_VERSION = 13730

/**
 * True for FW+ builds with the Bluetooth -> UDP bridge for RecoveryGateway (PlatformIO envs ending in "_bleudp"). The
 * bridge follows the network config's UDP switch.
 */
fun isFwPlusBleUdpBridgeBuild(pioEnv: String?): Boolean = pioEnv?.endsWith(BLE_UDP_SUFFIX) == true

private const val BLE_UDP_SUFFIX = "_bleudp"

/**
 * The PlatformIO env of the board a FW+ variant build is made for ("rak4631_bleudp" -> "rak4631", "hydra_blegrace" ->
 * "hydra"), which the hardware catalog and the bootloader / SoftDevice tables know; any other env unchanged.
 */
fun fwPlusBaseEnv(pioEnv: String?): String? =
    FW_PLUS_OWN_FILE_VARIANTS[pioEnv] ?: pioEnv?.removeSuffix(BLE_UDP_SUFFIX)?.ifEmpty { null }

/**
 * The BMnode build of the Pro Micro board: same nRF52840 hardware and bootloader as [FW_PLUS_PROMICRO_ENV], but its own
 * FW+ release files ("firmware-nrf52_promicro_diy_bmnode-..."), so it is looked up as the Pro Micro and keeps its own
 * files.
 */
private const val FW_PLUS_BMNODE_ENV = "nrf52_promicro_diy_bmnode"
private const val FW_PLUS_PROMICRO_ENV = "nrf52_promicro_diy_tcxo"

/**
 * The Hydra build with the Bluetooth link grace (FW+ 13728, suffix "HyG"): same board as "hydra" (hardware model 39),
 * but its own release files ("firmware-hydra_blegrace-..."), so an update keeps the variant.
 */
private const val FW_PLUS_HYDRA_BLEGRACE_ENV = "hydra_blegrace"

/** FW+ variant builds with their own release files, by env, mapped to the env of their board. */
private val FW_PLUS_OWN_FILE_VARIANTS =
    mapOf(FW_PLUS_BMNODE_ENV to FW_PLUS_PROMICRO_ENV, FW_PLUS_HYDRA_BLEGRACE_ENV to "hydra")

/**
 * Points [DeviceHardware.platformioTarget] at the node's own FW+ variant build, so an update downloads the files of
 * that variant ("firmware-rak4631_bleudp-...", "firmware-nrf52_promicro_diy_bmnode-...", "firmware-hydra_blegrace-...")
 * and the node keeps it.
 */
fun DeviceHardware.withFwPlusVariantTarget(pioEnv: String?): DeviceHardware =
    if (pioEnv != null && (isFwPlusBleUdpBridgeBuild(pioEnv) || pioEnv in FW_PLUS_OWN_FILE_VARIANTS)) {
        copy(platformioTarget = pioEnv)
    } else {
        this
    }

/** Boards (PlatformIO envs) that FW+ releases ship in two builds: standard and with the Bluetooth -> UDP bridge. */
private val FW_PLUS_BLE_UDP_BOARDS =
    setOf("nrf52_promicro_diy_tcxo", "rak4631", "seeed_xiao_nrf52840_kit", "rak_killer_v2")

/** True when FW+ releases have both a standard and a "_bleudp" build for the board of [pioEnv] (either variant). */
fun fwPlusHasBleUdpVariant(pioEnv: String?): Boolean =
    pioEnv !in FW_PLUS_OWN_FILE_VARIANTS && fwPlusBaseEnv(pioEnv) in FW_PLUS_BLE_UDP_BOARDS

/**
 * The PlatformIO env of the FW+ build to install on the board of [pioEnv]: its "_bleudp" build when [bridge] is true,
 * the standard build otherwise ("rak4631_bleudp", false -> "rak4631"); null without an env.
 */
fun fwPlusVariantEnv(pioEnv: String?, bridge: Boolean): String? =
    fwPlusBaseEnv(pioEnv)?.let { if (bridge) it + BLE_UDP_SUFFIX else it }

/** The FW+ version ("1371") inside a firmware-plus137 firmware version string, or null for any other firmware. */
fun fwPlusVersionOf(firmwareVersion: String?): Int? =
    firmwareVersion?.let { FW_PLUS_FIRMWARE_VERSION.matchEntire(it) }?.groupValues?.get(1)?.toIntOrNull()

/**
 * True when a node reporting [reported] runs the release whose version is [expected]: equal, or (FW+) the release
 * version followed by the node's board suffix ("2.8.3.1373" -> "2.8.3.1373He3").
 */
fun firmwareVersionMatches(reported: String?, expected: String): Boolean = reported == expected ||
    (
        reported != null &&
            fwPlusVersionOf(reported) != null &&
            reported.startsWith(expected) &&
            reported.getOrNull(expected.length)?.isLetter() == true
        )

private data class FwPlusPrivateBoard(val displayName: String, val architecture: String)

/** FW+ boards built as PRIVATE_HW (255) that the hardware catalog does not list, by PlatformIO env. */
private val FW_PLUS_PRIVATE_BOARDS =
    mapOf(
        "hydraE22P" to FwPlusPrivateBoard("HydraE22P", "esp32"),
        "hydraE22P_psram" to FwPlusPrivateBoard("HydraE22P PSRAM", "esp32"),
        "rak_killer_v2" to FwPlusPrivateBoard("RAK Killer v2", "nrf52840"),
    )

/**
 * A stand-in catalog entry for a FW+ board the hardware catalog does not know ([hwModel] 255 builds such as
 * "hydraE22P_psram"), so firmware updates can still pick the release file named after [pioEnv]; null for any other
 * board.
 */
fun fwPlusFallbackHardware(hwModel: Int, pioEnv: String?): DeviceHardware? {
    val board = pioEnv?.let { FW_PLUS_PRIVATE_BOARDS[it] } ?: return null
    val nrf52 = board.architecture.startsWith("nrf52")
    return DeviceHardware(
        activelySupported = true,
        architecture = board.architecture,
        displayName = board.displayName,
        hwModel = hwModel,
        hwModelSlug = pioEnv.uppercase(),
        platformioTarget = pioEnv,
        requiresDfu = nrf52.takeIf { it },
        tags = listOf("DIY"),
    )
}
