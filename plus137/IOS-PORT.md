# Mesh+ 137 on iOS: port notes and changes to carry over

This file travels with the source, so a Mac clone of `origin/main` has it. It
replaces the handover note that used to live only on the Windows build PC.
Every app release that changes something the iOS port has to know about adds a
section to the change log at the end (newest first).

## How the iOS port relates to this repo

- Mesh+ 137 is a rebranded fork of `meshtastic/Meshtastic-Android` (Kotlin
  Multiplatform + Compose Multiplatform) with client support for the
  firmware-plus137 (FW+137) firmware. App: `And137/apk-plus137`; firmware:
  `And137/firmware-plus137`.
- The iOS app is meant to be built from the same shared modules (KMP/Compose),
  not rewritten in Swift. The upstream Swift app
  <https://github.com/meshtastic/Meshtastic-Apple> is a reference for
  CoreBluetooth (UUIDs, MTU, reconnect, background) and TCP only.
- Anything in `commonMain` reaches iOS without extra work. What needs iOS work
  is platform code: `androidMain`, `jvmMain`/desktop, the Android manifest and
  services. The change log below says so per change.
- FW+ protocol: `core/fwplus/src/commonMain/proto/meshtastic/fwplus/fwplus.proto`
  (Wire) plus FW+ fields carried as unknown fields in upstream messages
  (`FwPlusProtoExtensions.kt`, `UnknownFields.kt`). Every `.proto` change is
  made on both sides (app and firmware) and ships together.

## State of the codebase for iOS

- KMP iOS target: only `iosSimulatorArm64()`, for compile checks
  (`build-logic/convention/.../KotlinAndroid.kt`); `./gradlew kmpSmokeCompile`
  compiles common, JVM, iOS simulator and iOS tests. No device target, no
  framework export.
- No `iosApp/`, no Xcode project, no `ComposeUIViewController` entry point.
- BLE: `BleRadioTransport.kt` (commonMain) uses Kable, which supports
  CoreBluetooth. `core/ble/src/iosMain` has only small actuals; Kable's
  `Filter.Address` is not supported on Apple.
- TCP: `TcpTransport.kt` (commonMain) on Ktor sockets, which support iOS. The
  TCP connect must accept any IP, not only the local subnet: nodes are reached
  across routed subnets (VPN gateways).
- Serial/USB: Android and desktop only; plan BLE + TCP on iOS.
- Persistence: Room 3 + bundled SQLite (`core/database/src/iosMain/DatabaseBuilder.kt`
  exists); DataStore supports iOS.
- DI: Koin with annotations. Many `iosMain` folders hold `NoopStubs.kt` with
  `actual` placeholders; each needs a real implementation or a deliberate no-op.

## Likely work list (scoping, not a plan)

1. Add `iosArm64()` and export a framework from an app-level shared module
   (like `desktopApp` aggregates the features).
2. `iosApp/` Xcode project: SwiftUI shell hosting `ComposeUIViewController`;
   Info.plist `NSBluetoothAlwaysUsageDescription`,
   `NSLocalNetworkUsageDescription`, `NSLocationWhenInUseUsageDescription` (if
   location sharing stays), `UIBackgroundModes` = `bluetooth-central`.
3. Koin start-up for iOS (mirror the desktop `main`).
4. Replace the stubs that matter: BLE scan/connect, local notifications,
   locale/formatting, file export, map (MapLibre native, or start without a map).
5. Keep iOS out of the release workflow (`plus-release.yml`) until it builds;
   iOS builds need macOS and Xcode.
6. Signing and distribution need an Apple developer account; agree on
   TestFlight / App Store with the maintainer first.

## Rules

- Licence and trademarks: GPL-3.0-or-later; keep licence headers, the About
  copyright notice and source link. No "Meshtastic" in the app name, icon or
  store title.
- Never commit signing material: keystores, `keystore.properties`, Apple
  certificates or provisioning profiles.
- Public commits use the `And137` identity with the GitHub noreply address.
- Before a push: `./gradlew spotlessApply spotlessCheck detekt detektTypeResolved assembleDebug test allTests`,
  plus `kmpSmokeCompile` for KMP changes.
- Decisions already made: no DTN overlay (never add it); no web browser over
  the mesh; zero-hop options stay in FW+ Configuration.

## Open items (shared code, do them together with the iOS work)

- **Bootloader update over the air (firmware first, then the app on both platforms).** The user wants it for nRF52
  over Bluetooth and ESP32 over Wi-Fi. Do the firmware part on the PC, then come back to the app (Mac session) so
  both sides match.
  - *nRF52 over BLE, firmware:* the app (upstream code) already has a BLE bootloader upgrade
    (`bleBootloaderUpgradeFor` in `feature/firmware/.../UsbMaintenance.kt`, packages from
    `androidApp/src/main/assets/maintenance_uf2.json`, `otafixBleDfuByTarget`). It is offered only when the node
    reports `DeviceMetadata.bootloader_version` older than the manifest's `otafixReleaseTag`
    (`FirmwareUpdateViewModel`, `bootloaderStatus()` in `BootloaderStatus.kt`; packed as major<<16 | minor<<8 | patch,
    0.9.2 = "older than the first numbered"). FW+ 2.8.3 never fills `bootloader_version` (not in firmware-plus137's
    protobufs or src), so the offer never shows on FW+ nodes. Wanted: port upstream's `bootloader_version` reporting
    (read from the bootloader on nRF52, sent in DeviceMetadata) into FW+.
  - *nRF52, app afterwards:* manifest still points at meshtastic/nRF52_Bootloader 2.6.1, while FW+ 13712 ships
    2.6.2 (`update-*_bootloader-2.6.2_nosd.uf2`); move the manifest to 2.6.2 (new sha256s). XIAO nRF52840 is missing
    from `otafixBleDfuByTarget`; 2.6.2 has `xiao_nrf52840_ble[_sense]_bootloader-2.6.2_s140_7.3.0.zip`. Check that
    the SoftDevice in that package matches what FW+ XIAO builds use before adding it.
  - *ESP32 (both parts):* postponed by the user on 2026-12-05; do not start it without asking.
  - *ESP32 over Wi-Fi, firmware:* the "bootloader" here is the OTA loader app in partition `ota_1`
    (`src/platform/esp32/MeshtasticOTA.cpp`: `getAppPartition()` = ota_1, `trySwitchToOTA()` boots it, the loader
    writes the new main firmware into ota_0). Today the main firmware can only switch to the loader; nothing can
    replace the loader itself. Wanted: the main firmware accepts a loader image (over the same Wi-Fi/TCP path the app
    already uses for OTA, or a new admin request), checks it (esp_app_desc / project name of a known loader, size,
    hash), writes it to ota_1 and reports the loader version (`MeshtasticOTA::getVersion()` already reads it) so the
    app can tell when an update is due. Releases must also publish the loader binary on its own (today it exists
    only inside `*-ota.factory.bin`).
  - *ESP32, app afterwards:* a "update OTA loader" mode in Wi-Fi OTA (`WifiOtaTransport`), shown only when the
    firmware advertises the capability and the loader version is older than the release's.

## Change log for the iOS port

### From the Mac session (2026-12-06), for the next release (shared code, so Android gets it too)

- **Chirpy Hop: Chirpy wears Mesh+ colours.** The firmware-update game's runner sprites
  (`img_chirpy_hop_*.png`) are light blue (#5BC8F5, the launcher icon's) with the icon's "M+" instead of the
  Meshtastic logo; the knocked-out pose uses its own copy, `img_chirpy_hop_dazed.xml`. The stock `img_chirpy` stays
  for the docs assistant and the update warning. **Do not mention this in the release notes or the changelog: the
  user wants it to be a surprise.**
- OnDemand: a node that answered an admin-only query is remembered as admin-confirmed across app restarts
  (`UiPrefs.onDemandAdminNodes`, "ourNodeNum:theirNodeNum", our radio's key). Its key icons go away and its
  cooldowns are the admin ones (a third) from the first tap. A refusal (`RESPONSE_NOT_AUTHORIZED`) removes the
  entry, e.g. after a key change. Replaces the in-process `adminConfirmedNodes` set.
- `FirmwareUsbManager.supportsBleBootloaderUpgrade` (default true) gates the BLE bootloader update per platform;
  `bleBootloaderUpgradeFor` takes it. iOS: on, tested 2026-12-06 on a Seeed XIAO nRF52840 Sense (OTAFIX 0.9.2 ->
  2.6.2 in 67 s, then FW+ 13715 in 4 min 17 s at ~2.7 KB/s; the bootloader found again by name, `XIAO_DFU`; the card
  reconnected by itself).
- iOS cards: the same lock as Android while a firmware update runs (dimmed cards, toast, no long-press close).
- iOS BLE write length: `negotiatedMaxWriteLength()` was a stub returning null on iOS, so every write (Legacy DFU
  packets too) stayed at 20 bytes and the "slow bootloader" hint showed even with bootloader 2.6.2. Kable offers
  CoreBluetooth's limit only as a suspending call, so `KableBleConnection` now reads it once after connecting
  (`fetchMaxWriteLength`, Android/desktop unchanged): 244 bytes on an iPhone 15 Pro Max.

### 137.21 (firmware FW+137 13715): bootloader update over Bluetooth, OTA screen, FW+ defaults

- Protocol: `DeviceMetadata` field 19 `bootloader_version` (packed `major << 16 | minor << 8 | patch`, the upstream
  field), sent by FW+ 13715 on nRF52 (0 elsewhere). The OTA screen shows the installed bootloader from it.
- Bootloader update over Bluetooth for nRF52 boards with a verified package (`maintenance_uf2.json`, now Meshtastic
  nRF52 Bootloader 2.6.2; FW+ rows for Seeed Xiao and `rak_killer_v2` as an alias of the pro-micro package; every zip
  pinned by SHA-256). Legacy DFU in two upload sessions (`SecureDfuHandler.upgradeBootloader`): the bootloader package,
  then, after the bootloader swaps itself in, the application again, because staging the bootloader erases it.
  - Xiao: the Sense bootloader is an alternative variant; the app reads the DIS model in the old bootloader and writes
    the matching zip (`selectBootloaderVariant`).
  - Stage two installs what the user chose: the selected release, or with "File" a local `…-ota.zip` picked after
    confirming the bootloader update (nothing is written before the file is confirmed).
  - The progress shows "Step 1/2" / "Step 2/2" (`ProgressState.stage`). From the first bootloader bytes onward the node
    has no application, and the stop dialog says so (`ProgressState.noFirmwareIfStopped`).
  - A bootloader that still reports its old version after the swap ends as Success with a note, not an error.
  - **iOS:** all shared code, but it rests on Kable doing Legacy DFU writes over CoreBluetooth (write without response,
    packet receipt notifications, reconnect to MAC+1, which iOS does not expose: match by name / service instead).
    Test this on a real board before offering the bootloader update on iOS; hide it there until it works.
- OTA screen: no firmware type is preselected ("Choose the firmware type"), FW+ is the last button with a warning that
  it is for experienced Meshtastic network administrators, and a general warning that every OTA update carries risk.
- OnDemand: a live "x/y" packet counter while a multi-part answer arrives; the wait is re-armed for every part.
- FW+ settings: Broadcast Assist descriptions; the airtime extras card is collapsed behind an "experiments only"
  warning (13715 defaults both extras to 0, the stock limits). Manual next hops help text says "up to 10 entries".
- Settings search hides the FW+ screens the configured node does not offer (`ModuleRoute.unavailableFwPlusRoutes`),
  also on desktop and iOS (`IosSettingsScreen.kt` passes `hiddenRoutes`).
- Tested on Android 2026-12-06 (Seeed Xiao nRF52840 Sense, old Seeed bootloader): the bootloader update over BLE
  installed 2.6.2; after 13715 the app shows that version.

### 137.20 (firmware FW+137 13714): manual next hops, card switching locked during firmware updates

- Protocol: new `ManualRoutesConfig` (repeated `Route { fixed32 dest; fixed32 next_hop; bool permanent }`, at most 10)
  as `ModuleConfig` / `LocalModuleConfig` field 137 and `ModuleConfigType` 137 (`FwPlusModuleConfigType.MANUAL_ROUTES_CONFIG`,
  `FwPlusFieldNumbers.MODULE_MANUAL_ROUTES`, extensions `manualRoutes` / `fwPlusModuleConfig(ManualRoutesConfig)` in
  `core/fwplus`). Not in the config dump at connect: the screen reads it with `get_module_config`. Saved without a reboot.
  `RoutingTableEntry` field 8 `manual` marks a permanent manual entry (its backup is the hop the node learned).
  Version gate `FW_PLUS_MANUAL_ROUTES_MIN_VERSION = 13714`; `ModuleRoute.minFwPlusVersion` hides the screen below it.
- Settings → Modules → "Manual next hops" (`FwPlusManualRoutesScreen.kt`): the list with delete, "fetch assigned next
  hops" (re-reads the section), a new-entry card (destination, next hop as !id, "permanent" switch; the same
  destination replaces its entry) and "Direct neighbours (OnDemand)" (`ManualRoutesNeighborsViewModel`, REQUEST_NODES_DIRECT_ONLINE,
  parts merged, 60 s wait for a remote node): tapping a neighbour fills the next hop field. The OnDemand routing table
  shows "(manual)" after a manual next hop.
- Firmware behaviour (for the help text): a permanent entry is used first; after a delivery over it stays un-ACKed
  up to the final retry the node tries its learned hop once, then floods; after 3 failures in a row the manual hop
  rests 10 minutes. A non-permanent entry is written once into the NodeDB like a learned hop.
- Android: while a firmware update runs (`FirmwareUpdateStatusRepository` progress or OTA status), the other card
  buttons are dimmed and only show a toast. A card switched to the back during an update had its process frozen or
  ended, which broke the transfer. **iOS cards need the same guard** if an update there can be interrupted by a card
  switch (check how iOS keeps the BLE / Wi-Fi OTA alive in the background).
- iOS: the new screen is shared Compose code; nothing iOS-specific beyond the card guard.
- Tested on Android 2026-12-06 (Galaxy Tab, Seeed Xiao nRF52840 on 13714): Bluetooth DFU with the card lock, manual
  entries added and deleted, shown as manual in the OnDemand routing table. Seen during the DFU: the other cards also
  lost their connections (not caused by the lock, which only blocks switching; likely the BLE stack under DFU load).
  Worth checking whether iOS cards reconnect by themselves after an update.
- A local nRF52 DFU file must be named `…-ota.zip`; any other `.zip` is treated as a release archive and searched for
  that file ("no firmware for this board in the archive"). CI release files already carry the right name.
- Released together: 137.19 / 13713 were never published (their drafts were deleted); 137.20 / 13714 carry their
  changes, and the release notes list both.

### 137.19 (firmware FW+137 13713): admin-only OnDemand queries, longer waits for others, partial answers

- Protocol: `OnDemandResponse` field 15 `refused_request` (the request a `RESPONSE_NOT_AUTHORIZED` refuses).
  Version gate `FW_PLUS_ADMIN_ONDEMAND_MIN_VERSION = 13713` (`core/model/.../FwPlusFirmware.kt`).
- OnDemand: routing errors, packet log and Broadcast Assist stats need an admin key like the routing table (key
  icon). Nodes from 13713 answer others only every 75 s / 165 s; the app waits 90 s / 180 s until the node has answered
  an admin-only query in this process (`adminConfirmedNodes` in `OnDemandViewModel`).
- A multi-packet answer that stops short is shown with "received X of N packets" (`OnDemandAssembler.partial`),
  which closes the open item above. Empty ignored and favorite lists say "no blocked / favorite nodes".
- iOS: shared code only.

### 137.18 (firmware FW+137 13712): routing table with backup hop

- Protocol: `RoutingTableEntry` field 7 `backup_next_hop` (last byte of the
  backup next hop, 0 = none). FW+137 13712 no longer sends field 6 `source`
  and lists each node once.
- `OnDemandScreen.kt` (commonMain): the routing table shows Destination, Next
  hop, Backup, Cost, Age; the Source column is gone (`fwplus_od_rt_source`
  replaced by `fwplus_od_rt_backup`). Cost 0 shows a dash (FW+137 has no DV-ETX
  cost); age shows a dash when both cost and age are 0 (old firmware's Legacy
  entries).
- iOS: nothing platform-specific.

### 137.17: one notification across cards, card actions, node guard, broadcast node info

- Shared code: own node's Actions card gets "Broadcast node info"
  (`CommandSender/QueryController.broadcastNodeInfo()`, ToRadio heartbeat with
  nonce 1; 60 s countdown). Node DB cache default 10, max 20. Connection
  notification titled with the node name; connected-device card shows the
  phone's Bluetooth signal.
- Android only (manifest, per-process services): the multi-node card
  machinery below. See 137.13.

### 137.16 / 137.14: card buttons in the navigation rail, one task

- `LocalBottomBarExtra` (core:ui) has a vertical flag; the navigation suite
  shows card buttons in the tablet rail, held to the rail's 80 dp width.
- Android only: card activities share one task (manifest). iOS: n/a.

### 137.13: node cards (up to three nodes connected at once)

- Android design: each card is its own process (`:slot2`, `:slot3`) with its
  own `MainActivity` and `MeshService`; `SlotContext`, `SlotRegistry`,
  per-card files under `files/slots/slotN`, shared stores through
  `MultiProcessDataStoreFactory`, a file-locked claim list so one notification
  is posted per channel message.
- iOS has no multiple processes per app, so this design does not carry over.
  Options: start iOS with a single node, or run several connections in one
  process (a larger refactor of the single-connection services). Decide with
  the maintainer before porting.

### 137.12 (firmware 13711): firmware build choice, routing table admin key

- Protocol: OnDemandType 34 `RESPONSE_NOT_AUTHORIZED`. The routing table of
  another node needs a PKI request with an admin key; the button shows a key
  icon and a refusal is explained.
- Firmware update: pick the standard or `_bleudp` build for boards that have
  both; nRF52 over TCP gets an explanation instead of an update. Up to 20
  recent TCP addresses.
- iOS: firmware update over BLE/DFU is platform work; the rest is shared.

### 137.11 (firmware 1378): Bluetooth -> UDP bridge switch

- Settings -> Bluetooth: "UDP over Bluetooth gateway" for `_bleudp` builds
  (network config `UDP_BROADCAST` flag), shown for a directly connected node.
- LoRa: FW+ Wi-Fi / Bluetooth TX power only for ESP32 nodes.
- iOS: shared code only.

### 137.10 (firmware 1377): flood guard, ignored/favorite lists, routing reset

- Protocol: NodeModAdminConfig 50-55 (flood guard; 50 is
  `flood_guard_disabled`, negative on purpose), OnDemandType 30-33 (ignored and
  favorite node lists), NodeEntry 10-12, NodeStats 41-42, AdminMessage 137
  `fwplus_reset_routing_table` (written as an unknown field).
- Version gate `FW_PLUS_FLOOD_GUARD_MIN_VERSION = 1377`
  (`core/model/.../FwPlusFirmware.kt`).
- A node penalized by the flood guard is dropped by the radio like an ignored
  node; the app just stops seeing its packets for the penalty time.
- iOS: shared code only.
