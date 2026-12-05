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

- **OnDemand: show a partial multi-packet answer.** `OnDemandAssembler` (`OnDemandProtocol.kt`) returns a routing
  table or node list only when every `packet_index` 1..`packet_total` has arrived; one lost part means "No response"
  after `RESPONSE_TIMEOUT` (45 s, `OnDemandViewModel.kt`). The old FW+ (musznik's, 2.7.x) sends its whole routing
  table in one burst (each node twice, DV-ETX and LEGACY), so over LoRa parts get lost and its table never shows;
  the same node answers fine when the phone is connected to it directly. FW+137 from 13711 paces the parts (one a
  second) and lists each node once. Wanted: on timeout, merge the parts that did arrive, show them, and add "received
  X of N packets" to the result card. Shared code only (commonMain); no firmware or protocol change.

## Change log for the iOS port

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
