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

- **Manual next hop limit: done in FW+137 13718 / app 137.27** (the firmware now reports `max_routes`, keeps 32 on every board, and the app pages and chunks lists longer than 12 entries; see the 137.27 entry).
- **Node list: single nodes missing although the map shows them (TestFlight report, 2026-12-11): solved, user error.**
  The tester had "Exclude infrastructure" on, which hides routers and repeaters, and did not notice. The "Filters hide
  N nodes" row with "Show all" (this series) now says so. No bug in the list query; a temporary diagnostic was added
  and removed again.
- **ESP32 OTA loader with a new BLE address per OTA boot: wanted again (user, 2026-12-18), for the PC session.** The
  2026-12-06 decision to drop the loader update is reversed: Bluetooth OTA of an ESP32 from an iPhone cannot work with
  the released loader v1.0.1. Prepare a FW+ loader release; details and the app change it needs in the entry "From the
  Mac session (2026-12-18)" below. (The nRF52 bootloader update over Bluetooth is done on both platforms: 137.21, iOS
  tested 2026-12-06.)

## Change log for the iOS port

### From the PC session (2027-01-02): the 3D Chirpy wears M+ (shared, iOS gets it with the next build)

- `files/models/chirpy.glb` (the device model viewer's easter egg, seven taps on the title) was the stock green Chirpy
  with the Meshtastic logo. It is now rebuilt from `plus137/chirpy3d/` (the 3d-assets drawing and spec, light blue
  `#5bc8f5` body, the M+ mark of `img_chirpy.xml`) with meshtastic/3d-assets' `svg2usdz.py` and `usdz2glb.py --static`:
  4 meshes, 0.56 MB instead of 12 meshes and 1.7 MB. The rebuild steps are in the spec's header. The notice keeps
  Meshtastic LLC and the GPL and says what was modified.

### From the Mac session (2027-01-01): shared code touched with iOS build 12

- `config/detekt/detekt.yml` `AbsentOrWrongFileLicense` now also accepts a year range (`2026-2027`). Since the new
  year, spotless (ratchet from origin/main) writes `2026-2027` into every file it touches, and detekt rejected that.
- New node notifications with several cards: `NodeManagerImpl` claims `n:<node num>` through
  `claimSharedNotification` before notifying, so only the first card announces a new node (Android too). The claim
  lasts 15 minutes, like the message claims.
- `FirmwareUsbManager.bleBootloaderUpgradeNeedsRepairing` (default false, iOS true): after an nRF52 bootloader upgrade
  over Bluetooth the node comes back under a new MAC, and iOS cannot reconnect until the user forgets the node in
  Settings > Bluetooth and pairs again. The BLE bootloader card, its confirmation and every screen after the start
  say so (`fwplus_ble_bootloader_repair_ios`, `FirmwareUpdateViewModel.bleRepairNote`).
- `img_chirpy.xml` updated (same drawing as `img_chirpy_hop_dazed`). Android screenshot test references of the
  Chirpy assistant need re-recording.

### From the Mac session (2026-12-18, later): Hydra Bluetooth drops on iOS come from light sleep (firmware)

The TestFlight tester whose Hydra (module from another factory) drops the Bluetooth link on the iPhone, not on
Android, sent serial logs after flashing FW. **The node enters ESP32 light sleep about every 30 s, and the link fails
right when it does; after the wake the BLE advertising does not come back.** So this is firmware, not the app (the
app-side ATT-refusal fix of 2026-12-17 covers a different failure).

From the tester's monitor (no phone connected, after boot):

```
DEBUG | 4  [PowerFSM] BLE Advertising started
WARN  | 7  [PowerFSM] Detaching power interrupts for sleep
INFO  | 7  [PowerFSM] Wake on LoRa DIO1 (GPIO33) gpio interrupt
INFO  | 37 [PowerFSM] Exit light sleep cause: 4
WARN  | 37 [PowerFSM] Detaching power interrupts for sleep
...
INFO  | 38 [Power] Power: battery hardware absent (USB-only)
...
INFO  | 68 [PowerFSM] Exit light sleep cause: 4
```

And while the phone was connecting (the two lines are interleaved in the original output):

```
WARN  | 342 [PowerFSM] Detaching power interrupts for sleep
[342393][E][BLEServer.cpp:798] handleGATTServerEvent(): Connection failed
INFO  | 342 [PowerFSM] Wake on LoRa DIO1 (GPIO33) gpio interrupt
[372411][E][BLEAdvertising.cpp:1792] start(): Error enabling advertising; rc=6
```

Reading:

- Cause 4 is `ESP_SLEEP_WAKEUP_TIMER`: the node sleeps in ~30 s slices and wakes on the timer or on LoRa DIO1.
- At 342 s the GATT server reports "Connection failed" in the same moment the node goes to sleep: the link (or the
  connection being set up) dies with the sleep.
- At 372 s, after the wake, re-enabling advertising fails with rc=6, which in NimBLE is `BLE_HS_ENOMEM`. Without
  advertising the phone cannot reconnect until advertising is restarted some other way (or the node reboots).
- The node runs from USB ("battery hardware absent"), yet it light-sleeps. Unknown yet whether the tester has power
  saving on or a role that implies it, or whether this Hydra variant sleeps by default. Asked the tester to turn
  Power saving off and check the role; if the sleep lines disappear and the drops stop, the cause is confirmed.
- Why iOS more than Android: iOS keeps stricter connection supervision and reconnects differently; a link that
  pauses for a sleep slice is dropped there first. Our own Hydras do not sleep, so they never showed it.

**For the PC session (firmware):**

1. Do not enter light sleep while a phone is connected over Bluetooth or a connection is being set up (PowerFSM:
   the BLE-connected state should keep the CPU awake, as it does for the serial/API client case).
2. After a wake, handle a failed advertising start (`rc=6` / ENOMEM): retry after a short delay, or tear down and
   re-init advertising, instead of leaving the node invisible.
3. Check why a USB-powered Hydra light-sleeps at all (config default for the variant, role, or power saving), and
   whether `battery hardware absent (USB-only)` should rule light sleep out.
4. Then ask the tester to retest on the iPhone (iOS 27) with TestFlight build 6.

### From the Mac session (2026-12-18): ESP32 Bluetooth OTA from an iPhone, the loader has to change

**Result:** Bluetooth OTA of an ESP32 node (tested on Hydra, firmware 2.8.3.13722Hy -> 13724) fails on iOS in every
app, the stock Meshtastic iOS app included (same error: "The request is not supported"). The cause is the OTA loader
(`meshtastic/esp32-unified-ota`, released v1.0.1, 2026-01-20), not the apps. Wi-Fi OTA from the iPhone works. Android
works because it can clear its GATT cache (`refreshGattCache`), and iOS gives apps no such call.

**What happens, step by step (from the iPhone link log):**

1. The node reboots into the loader. The loader advertises under the chip's public address, the same one the main
   firmware uses, so iOS takes it for the same peripheral (same CoreBluetooth identifier).
2. A full service discovery (Kable, `discoverServices(nil)`) is answered from the iOS attribute cache: the main
   firmware's table (`6ba1b218-...` Meshtastic + `180f` battery), no OTA service `4fafc201-...`. "Forget This Device"
   and Bluetooth off/on do not help: the app connects to the main firmware first, which fills the cache again.
3. A targeted discovery (`discoverServices([4fafc201-...])`, as the stock iOS app does) finds the OTA service, both
   characteristics (`...0003` notify with its CCCD `2902`, `...0005` write) and the descriptor.
4. Enabling notifications on `...0003` (the CCCD write) is refused by the loader: ATT error 6, Request Not Supported.
   Same with PIN or without PIN (bond forgotten on the phone). The stock iOS app stops at exactly this step.
5. After a failed attempt iOS keeps the loader's table and serves it to the main firmware later: the app saw only
   `180f` + `4fafc201`, could not find the Meshtastic service and could not connect ("Ts" shown as the name). The app
   now repairs that itself (see "App side, done" below).

**The fix exists upstream but is not released:** PR meshtastic/esp32-unified-ota#14 "Advertise a new BLE address on
each OTA boot" (jake-b, opened 2026-10-05, still open, CLA not signed). In `src/ble_ota.cpp`, right after
`NimBLEDevice::init(...)`, `useOtaRandomAddress()` picks a new static random address
(`esp_fill_random`, top two bits of `addr[5]` set to `11`, rejects an all-0 / all-1 random part, up to 5 tries,
`NimBLEDevice::setOwnAddr` + `setOwnAddrType(BLE_OWN_ADDR_RANDOM)`, falls back to the public address). The phone sees
a new peripheral with no cached table and no bond, finds it by the OTA service UUID and connects unencrypted. Bonds of
the main firmware stay in NVS and apply again when the main firmware boots on the public address. The NVS SHA-256 of
the expected image still decides what may be flashed. The PR also reports the `esp_err` of a failed `esp_ota_begin`
(`ERR OTA Begin Failed (<code>)`, `ota_processor.cpp`). The diff is small (29 lines + 6/2 lines); patch:
`https://patch-diff.githubusercontent.com/raw/meshtastic/esp32-unified-ota/pull/14.diff`.

Also unreleased on the loader's main branch: stack overflow fix for Wi-Fi OTA on ESP32-S3 (issue #8, `02e63d91`, merged
in #9 on 2026-10-05). Open and worth knowing before shipping: issue #17, an upload that is not an app image erases
ota_0 first and leaves the node stuck in the loader until it is reflashed over USB (#16 is related).

**For the PC session (firmware side):**

- Build a FW+ loader from the loader's current main + PR #14 (and, if cheap, a guard for #17: validate the first chunk
  before `esp_ota_begin`, or do not erase before the image header is checked) for the ESP32 chips FW+ ships (Hydra is
  ESP32-S3; check the others). Version it so the firmware's loader check (`OTA Loader does not support ...`) and the
  app can tell it from v1.0.1.
- Decide how it reaches nodes: the loader sits in its own partition, so the normal OTA does not replace it. Probably a
  USB flash (web flasher / release zip) once; document that in the release notes.
- Test on a node: Bluetooth OTA from Android (after the app change below), from the iPhone (Mac session), and Wi-Fi
  OTA, plus reconnecting to the main firmware afterwards on both phones.

**App side, needed with that loader (shared code, `BleScanSupport.kt`):** the app finds the loader by the node's MAC or
MAC + 1 (`scanForOtaDevice` in `BleOtaTransport.kt`). With a random address neither matches. iOS already falls back to
the only device advertising the OTA service (`soleCandidateWithoutMac`), but that fallback skips MAC addresses, so
**Android would no longer find the new loader**. Fix: also take the sole OTA candidate when its address is a static
random address (first octet of Android's `AA:BB:...` string has the top bits `11`, i.e. `C0`-`FF`), still only when
exactly one device advertises the OTA service. **Done on the Mac with this note** (`soleCandidateWithoutMac`, tests in
`BleScanSupportTest`). Caveat: some Espressif public MACs also start with C0-FF, so with the old loader an Android phone
may now take the only node in update mode it sees even when it is not the one it sent there; this needs exactly one
foreign node in update mode in range and the own node not found, and matches what iOS already does.

**App side, done on the Mac (iOS only paths, committed with this note):**

- `Esp32OtaUpdateHandler.isBleTarget()`: a CoreBluetooth identifier (UUID) counts as a Bluetooth target. Before, an
  iPhone's Bluetooth OTA went down the Wi-Fi path and failed with a Wi-Fi error. Test in `Esp32OtaRoutingTest`.
- `CoreBluetoothBleConnection` (core/ble iosMain): a `BleConnection` straight on CoreBluetooth with its own
  `CBCentralManager`, used only for ESP32 OTA on iOS (`esp32OtaConnectionFactory()`, expect/actual in feature/firmware;
  Android and desktop keep Kable). It asks for the OTA service by UUID, like the stock iOS app. Kable cannot: on Apple
  it discovers only with a nil filter, and calling CoreBluetooth on Kable's peripheral would break Kable's response
  queue.
- `refreshServiceCache()` (expect/actual in core/ble, iOS only; Android/desktop return false): when Kable's discovery
  lacks the service a profile asks for, the iPhone looks that service up with a targeted discovery, which makes iOS
  re-read the table; the reconnect that follows sees the right services. Fixes the "cannot connect after an OTA
  attempt" case in step 5 above; seen working on Hydra (one failed attempt, then connected).

### 137.33 (firmware FW+137 13724): one test mechanism for manual and backup next hops, BM-NODE, Bluetooth signal on tap

All shared code; iOS picks it up with the next merge. Nothing here needs iOS-only work, but the items marked "check on
iOS" need a look on a device.

- Protocol: OnDemandType `REQUEST_BACKUP_ROUTE_TEST` = 39 / `RESPONSE_BACKUP_ROUTE_TEST` = 40 (`fwplus.proto`), answered
  like 37/38: a RoutingTable with one entry; `confidence` 0 = the trace went out through the main hop, 1 = through
  another hop (`backup_next_hop_node`, saved as the backup), 2 = no reply, 3 = no route. Needs FW+ 13724.
- `ManualRouteTestViewModel` now takes two `@InjectedParam` (`destNum`, `RouteTestKind.MANUAL`/`BACKUP`); the screen
  `FwPlusManualRoutesScreen` creates one per kind (`parametersOf(targetNum, kind)`), `ManualRouteTestCard(kind = ...)`
  shows both. Check on iOS that the Koin annotation with two injected parameters resolves (it does on Android and
  desktop). Removed: `BackupCheckViewModel`, `BackupCheckDialogs` (the phone-side traceroute check and its dialogs), the
  "Refresh backup routes" button and its state in `OnDemandScreen` / `OnDemandViewModel`, six strings
  (`fwplus_backup_check_*` except the title and summary, `fwplus_od_bt_*`).
- Texts: card "Test manual next hops" (was "Test permanent routes"), "Waiting for a traceroute to return takes up to
  90 s", traceroutes of a series 15 s apart. New strings `fwplus_bkt_*`; `fwplus_mrt_no_answer` takes the FW+ version.
- BM-NODE: `FW_PLUS_FIRMWARE_VERSION` in `FwPlusFirmware.kt` accepts the `nB` suffix (it matched only `nF`), so the app
  takes a BM-NODE for FW+ (options shown, update channel FW+). Test in `FwPlusFirmwareTest`.
- Connection card (`CurrentlyConnectedInfo`): the app no longer reads the Bluetooth signal from the live link every
  3 s (apk-plus137 had made that poll work in 137.17; stock never reads, because the list entry's own state stays
  Disconnected). It reads once when the signal icon is tapped (`BluetoothSignalButton`; before the first tap the value
  shows "unknown"). Reason: one Hydra node dropped its Bluetooth link on the Android app of 137.17 or later, not on
  stock. Check on iOS: `readRssi()` on an active iOS link (Kable `peripheral.rssi()`), and the tap target size.
- After 137.33 (commit 775aa3aef7, not released yet): the route test requests (manual and backup) are sent to the node 
  15 s apart (was 3 s; `ManualRouteTestViewModel`, constant `SPACING` removed). The node already spaces its traces by 15 s
  and queued the rest, so the "sent" counter ran ahead of the real traces. Shared code only; check on iOS that the counter
  and the arriving results keep pace, also when testing a remote node.
- OnDemand: the long-value layout (`KeyValue`, e.g. the clock line) is right-aligned like the short rows.
- Related to the Mac session's note below: the ATT-refusal fix covers only iOS. On Android the same overload (GATT
  status 0x11, insufficient resources, from an ESP32 NimBLE node) still cycles the link; this may be part of the Hydra
  drops with the heavier traffic of this app. Not changed yet.

### 137.30 - 137.32 (firmware FW+137 13721 - 13723), short

- 137.30: Stats tab: app counts the packets it sends itself once; own-node phone-fed position/telemetry and the app's
  own OnDemand/admin traffic are left out of the app-counted stats; long values go under their label.
- 137.31: backup trace on request (OnDemand `REQUEST_BACKUP_TRACE` = 32), admin key remembered, a single noise chart on
  stock firmware, scrollable channel dialog.
- 137.32: test of the permanent manual next hops (OnDemand 37/38, `ManualRouteTestViewModel`, `ManualRouteCooldown`:
  10 minutes, process-wide), replace a dead entry in one tap, the backup test as its own card.

### From the Mac session (2026-12-17): iOS Bluetooth fixes in shared BLE code

Both changes are in commonMain, but only iOS takes the new paths; Android behaves as before. They follow what the stock
Meshtastic iOS app does (`BLEConnection.swift`, `AccessoryManager+Connect.swift`).

- A write the radio refuses with an ATT error no longer cycles the link (`isAttRefusalOnLiveLink()` in
  `BleExceptionClassifier.kt`, used in `BleRadioTransport.writePacket`). ESP32 NimBLE radios answer a larger write
  with `insufficientResources` when briefly out of buffers while the link is fine; after the usual retries only that
  packet is dropped. Kable on Apple reports it as an IOException with the NSError description, so it is matched by
  `CBATTErrorDomain`, which no other platform produces. Reported by TestFlight testers as unstable Bluetooth on one
  ESP32 board (Hydra with a module from another factory), fine on Android.
- First pairing on iOS: the FROMNUM subscription wait is 90 s instead of 5 s when the platform reports no bond
  (`PAIRING_SUBSCRIPTION_TIMEOUT` in `BleRadioTransport.kt`). iOS shows the PIN sheet during the connection and holds
  the subscription until the PIN is typed; the 5 s wait cut the pairing off, and only a manual reconnect helped.
  Android bonds before connecting, so it keeps 5 s. Test fake: `BondOutcome.PairsDuringConnection`.

### 137.29 (firmware FW+137 13720, not released yet): Stats tab, sender table

- Added later in 137.29 (all shared code): frame to ignore a node picked in the sender table locally or remotely
  ("Ignore remotely" sends `set_ignored_node` to every ticked admin node, one retry, failed ones stay listed);
  frame with ignored nodes (trash button = `radioController.setIgnored(n, false)`) and nodes punished for flooding
  (`SenderTable.flood_penalties`); the other OnDemand charts; sender table open to non-admins (10 min cooldown).
- Stock firmware: `SenderTracker` (`@Single`, collects `serviceRepository.meshPacketFlow`, last hour, own node excluded)
  builds a sender table in the app; noise floor chart and node statistics come from the LocalStats telemetry in the log
  (`StockStats.kt`). FW+ nodes show the app-counted table at the bottom for comparison.

Shared code (iOS picks it up); "check on iOS" items need a look on a device.

- New main tab "Stats" between Settings and Connect (`TopLevelDestination.Stats`, `StatsRoute.Stats` registered in
  `NavigationConfig`, entry in `nodesGraph` so every platform gets it, icon `ic_stats.xml` from the user's SVG, six tabs
  now: check on iOS how the bottom bar looks with six items). `StatsScreen` asks the connected node (`OnDemandViewModel`
  of our own node, `load()`): node statistics (`ResultCard` of `NODE_STATS`) and the sender table.
- Sender table (OnDemand `REQUEST_SENDER_TABLE` = 35 / `RESPONSE_SENDER_TABLE` = 36, `OnDemandResponse.sender_table`
  field 17, `fwplus.proto`): the loudest senders of the last hour (3 per kind of packet, 7 kinds, 4 bins of 15 min, 5
  slots each in the firmware), admin key needed, FW+ 13720 (`FW_PLUS_SENDER_TABLE_MIN_VERSION`). `SenderTableContent`
  shows the window, the totals and the top 3 with their share, and a warning when one sender has 40% or more of at
  least 30 packets (`isDominated`). Also available as a query on the OnDemand screen.
- Not done yet (next steps): flood warnings from the penalty list, nodes that remote nodes punished, blocking a node on
  all nodes whose admin key we hold.

### 137.28 (firmware FW+137 13719): next hop checks, FW+ update card, version pick, BMnode

Mostly shared code (iOS picks it up); the items marked "check on iOS" need a look on a device.

- Manual next hops, "Check next hop routes" (was "Check backup next hops"): a dialog picks destinations and traces them
  one by one, 10.5 s apart (`BackupCheckViewModel`, `BackupCheckDialogs`, `fwplus.proto`
  `ONDEMAND_REQUEST_BACKUP_TRACE` = 32, `target_node`). It works on the connected node (no admin key needed) and, with an
  admin key, on a remote one. New setting "Check automatically" with "Every how many hours (3 to 168)"
  (`ManualRoutesConfig.auto_trace_hours`, field 6, off by default, 6 h when switched on; the minimum is applied on save
  and on Done because typing "12" passes through "1"). Needs FW+ 13719. Check on iOS: the dialog and the number field.
- "Check inactive" on the manual next hop and Favorites/ignored screens (`InactiveNodesBar`): the hour picker
  (`OnlineWindowPickerDialog`) now has OK and Cancel when `confirmText` is given; the node inactivity setting keeps the
  old tap-to-apply behaviour. On the manual list a row is marked when its destination or its next hop is inactive.
- Connections card "Firmware update available" (`ConnectionsViewModel.firmwareUpdateNotice`): a FW+ node is offered
  the newest FW+ release (compared by the FW+ build number, `FirmwareUpdateNoticePolicy.createFwPlusNotice`), a stock
  node still the stable one. The FW+ card appears only where the app can update the hardware itself (never the
  Flasher, which installs stock). The notification text is `firmware_update_notification_fwplus` (Android and desktop
  notification managers use it; iOS has no firmware update notification yet, so reuse `FirmwareUpdateNotice.isFwPlus`
  there when it gets one). Check on iOS: the card on the Connections tab for a FW+ node.
- Firmware update screen, FW+ release: new button "Choose another FW+ version" lists the releases published on GitHub
  (`FirmwareReleaseRepository.listFwPlusReleases`, `HttpClientDefaults.FWPLUS_RELEASES_URL`) and updates to the pick
  instead of the latest one. Release files of 13719 and later are named `firmware-<env>-2.8.3.<build>.<ext>`
  (ESP32 `.factory.bin` + `.bin`, nRF52 `.uf2` + `-ota.zip`, RP2040 `.uf2`); older releases use other names and may not
  update. Check on iOS: the button and the list dialog.
- BM-NODE (`nrf52_promicro_diy_bmnode`): updates resolve it as the Pro Micro board but download its own files
  (`fwPlusBaseEnv`, `withFwPlusVariantTarget` in `FwPlusFirmware.kt`); no bridge variant, so no build choice.
- Modem preset names stay in English in the Polish locale (`ModemPresetNames.kt`, used by the LoRa settings, the
  Connections card and the radio setup pages).
- Neighbor info is shown for FW+ nodes regardless of the stock exclusion bit (`ModuleRoute`); the settings screens
  (`SettingsScreen`, `IosSettingsScreen`, `DesktopSettingsScreen`) pass the known FW+ state to
  `unavailableFwPlusRoutes` and show `FwPlusVersionPrompt`. Check on iOS: after reconnecting to the same node the
  setting is still there.
- Environment charts: up to three charts share one time axis (`EnvironmentCharts.kt`).
- Compact message reactions (no minimum touch size on the reaction row).
- Fixed position: `Position`/`Node` use `/ 1e7` and round when saving; the screen saves when the position changed or
  fixed position is not yet on.
- "Restarting" state ends when the user picks another device (`MeshConnectionManagerImpl`).
- RAM wording in Polish (OnDemand node statistics, FW+ status, local stats).


### 137.27: manual next hops beyond 10 (FW+137 13718)

- Firmware 13718 keeps up to 32 manual next hops (same on every board: the compile-time FromRadio limit of 512 bytes
  rules out a bigger static array, and a PSRAM-only size is not possible). It fills `ManualRoutesConfig.max_routes` in
  every answer, plus `total` (entries held). An admin message holds 233 bytes, so a list of more than 12 entries is
  exchanged in parts; shared code in `core/fwplus` (`toUploadChunks`, `withPage`, `isIncomplete`) and the view model.
- Read: a `get_module_config` for type `1000 + n` (`FwPlusModuleConfigType.MANUAL_ROUTES_PAGE_BASE`) returns the page
  starting at entry n (12 entries); type 137 is page 0. The view model asks for the next page while `total` exceeds
  the entries held, inside the same loading overlay.
- Write: `RadioConfigViewModel.setManualRoutes` sends chunks of 12 with `offset` and `more`; the node assembles them
  and applies the list with the last chunk (a chunk that does not follow the previous one is answered with an error).
  A list of up to 12 entries is one plain message, so builds 13714-13717 still accept it. Older firmware silently
  keeps only the first 10 entries; the screen's limit comes from `max_routes` (10 when the node reports nothing).
- If a read stops partway the screen disables saving (`isIncomplete`) so missing entries are not dropped; Fetch
  still works.
- iOS: nothing to do beyond picking up shared code; check a list of 13+ entries on a 13718 node.
- Settings, "App" section: new item "Node inactivity time" (1, 2, 4, 6, 8, 12, 24, 48 or 72 hours, default 2). Shared
  code: `OnlineWindow` (core:model) replaces the fixed 2 hours behind `onlineTimeThreshold()` / `ONLINE_WINDOW_SECONDS`,
  `UiPrefs.onlineWindowHours` feeds it, `OnlineWindowPickerDialog` is the dialog; `IosSettingsScreen` has the item
  next to Units (check the row and the dialog on iOS). The node list and the online count re-query when it changes.
- Broadcast Assist: the "Max extra hops" field is gone from the screen (the firmware never used it; raising hops risks
  loops). The proto field stays.

### From the Mac session (2026-12-11), TestFlight fixes: shared code touched

- Node list: `HiddenByFiltersRow` ("Filters hide N nodes" + "Show all") and `NodeFilterPreferences.clearFilters()`;
  `NodeFilterSearchBar` takes `resetKey`.
- `LocalKeyboardOpen` (core:ui `BottomBarExtra.kt`): iOS tells the navigation suite whether its own keyboard tracker
  reports an open keyboard; Android/desktop leave it null and keep the `WindowInsets.ime` check.
- Polish `save_and_restart` is now "Zapisz i zrestartuj"; traceroute round-trip info uses the new string
  `fwplus_traceroute_round_trip_definition` (the old one showed a raw `%1$s`).
- `RadioConfigItemList(showDiscoveryLink)`: iOS passes false (it has its own Local Mesh Discovery section).
- `deviceModelViewerAvailable` (feature:node, expect/actual): false on iOS, so the node icon does not open the 3D
  viewer there. Android and desktop unchanged.
- `DeviceHardwareRepositoryImpl.resolveHardware`: a reported build env that is only the model name (old stock, e.g.
  `XIAO_NRF52_KIT`) is ignored in favour of the catalog's PlatformIO target; before, firmware updates of such nodes
  failed with "Could not find firmware".

### From the Mac session (2026-12-08), for the next release

- Manual next hops: "up to 10 entries" is gone from the description and "(10 entries)" from the full-list message;
  the number now comes from the node (`max_routes`, see the open item). Strings EN and PL, new plural
  `fwplus_mr_capacity`.
- Connections list, Bluetooth (shared code; Android looks the same as before):
  - The last advertised name of each radio is remembered (`UiPrefs.rememberedBleNames`, "ble-name:<address>"), so an
    advertisement without its name (common on iOS, where the name comes in the scan response) shows that name instead
    of "unnamed-<address>". The fallback is now "unnamed-" + 8 characters.
  - `DeviceListEntry.displayAddress` / `displayDeviceAddress()`: an iOS peripheral UUID (36 characters) shows as its
    first 8 characters + "…" in the list and in the connecting card. MAC and IP addresses are unchanged.
- iOS: `MainAppBar` without the node chip and without a subtitle (settings screens) takes the 30pt text-only height,
  so all chipless bars match and their titles meet the Dynamic Island.

### From the Mac session (2026-12-07): slimmer iOS top bars (iOS only, `LocalCompactTopBar`)

- `MainAppBar.kt`: the compact bar is 40pt (was 44) and starts 17pt above the status inset's bottom (was 15), so the
  node chip meets the Dynamic Island (iPhone 15 Pro Max: island bottom ~48pt, inset 59pt).
- `compactTopBarHeight(textOnly = true)`: 30pt for bars with only a title and 24dp icons (conversation bar, message
  selection bar, contacts selection bar); their titles start right at the island's bottom edge. The conversation
  search bar keeps 40pt (its TextField needs the height).
- `MessageTopBar`: on iOS the channel lock (an `IconButton`, 48dp touch minimum) is held to the bar's height with
  `LocalMinimumInteractiveComponentSize` 0; a title taller than its bar was laid out from the bar's top and sat lower.
  The lock sits 3pt below the title's centre (`LOCK_ISLAND_CLEARANCE`) so the island does not cover its top.
- Android and desktop are unchanged (every path is behind `LocalCompactTopBar`). Checked with 137.26 merged.

### 137.26: background behind the card shells (status bar, empty detail pane)

- `RailWithExtraShell` (rail with the card buttons) and `CompactNavigationBarShell` (bottom bar with the cards) in
  `MeshtasticNavigationSuite.kt` now draw `NavigationSuiteScaffoldDefaults.containerColor` behind everything, as the
  stock `NavigationSuiteScaffold` does. Screens sit inside the safe drawing area, so without it the window showed
  through under the status bar and in an empty list-detail pane (grey on Android tablets and phones). Shared code: iOS
  uses these shells too (`IosCardButtons` as the extra), so check the area under the Dynamic Island and an empty detail
  pane on the iPad; they should now be the app background.
- The 137.25 attempt (Android window background set in `MainActivity`) did not help and is reverted.

### 137.25: node suggestions in manual next hops, Android status bar colour

- Manual next hops (FW+ Configuration): the destination and next hop fields take a `!id` or a name and list matching
  nodes from the app's own node database right under them, as on the Favorites and ignored screen (new shared
  `NodeInputField.kt`, used by both screens; the target node's NodeDB is not fetched). Picking a neighbour from the
  neighbour list fills the next hop as `Name (!id)`. Shared code, so iOS gets it; check the fields on iOS.
- Android only: `MainActivity` sets the window background to `colorScheme.background`, so the transparent status bar
  (network icons, notch) shows the app's background and not the theme's window colour (#1B1B1F in dark mode). Ask the
  user whether iOS shows a different shade there too.

### 137.24: desktop crash at connect fixed, node filter header colour

Shared code; check the top bar on iOS (it should look the same as in 137.23).

- `MainAppBar` calls `TopAppBar` with `expandedHeight` / `windowInsets` only when `LocalCompactTopBar` is true (iOS).
  Elsewhere it is the stock call again: passing them, even at their default values, made the desktop app crash at
  connect from 137.20 on ("visitSubtreeIf called on an unattached node": a `windowInsetsPadding` node updated while
  Navigation 3 moved the node list entry between scenes). The other `compactTopBarInsets()` callers (conversation and
  contacts bars) are unchanged; watch them if a similar crash shows up there.
- Node list: the sticky header with the counts and the filter field uses `colorScheme.background` (was `surfaceDim`,
  darker than the screen in the dark theme).

### 137.23 (firmware FW+137 13716): Favorites and ignored screen, airtime sliders trimmed

Shared code, so iOS gets it with the build; check the screen on iOS (text field suggestions, buttons wrapping).

- New module settings screen **Favorites and ignored** (`ModuleRoute.FW_PLUS_FAVORITES_IGNORED`,
  `SettingsRoute.FwPlusFavoritesIgnored`, `FwPlusFavoritesIgnoredScreen.kt`, `FavoritesIgnoredViewModel.kt`). Offered
  for every node, stock too: changes are the stock admin messages `set/remove_favorite_node` and
  `set/remove_ignored_node`, sent with `sendAdminAwait` (the status line says whether the node confirmed). Opening it
  reads only `SESSIONKEY_CONFIG` (remote admin needs the session key), not a module config.
- Whole lists: FW+ 13716 answers OnDemand `REQUEST_NODE_ID_LISTS` (30) with `RESPONSE_NODE_ID_LISTS` (31) and the new
  `NodeIdLists` (`OnDemandResponse` field 16: `favorite_ids`, `ignored_ids` as fixed32, `flood_penalties` as
  `FloodPenalty` node / seconds left / strikes), about 40 ids per packet, joined by `packet_index`. Admin key needed for
  another node (otherwise `RESPONSE_NOT_AUTHORIZED`, shown as such); cooldown 60 s remote, 5 s own node, which is read
  on opening. Older FW+ and stock: the "Read lists" button is replaced by a note; for the connected node the screen shows
  the lists from the app's node database (favorite / ignored flags sent at connection, `localNodeLists`).
- Typing a node: one field takes `!id`, 8 hex digits or a name; known nodes matching it (names, short names, ids;
  prefix matches first, then most recently heard) are listed right under the field, a tap fills `Name (!id)`
  (`NodeSuggestions.kt`: `resolveNodeInput`, `nodeSuggestions`, `nodeInputText`). Add and remove buttons for both lists,
  so a remote stock node can be edited without its lists.
- The old 20-node favorite and ignored lists (1377: types 30-33, `NodeEntry` fields 10-12) are gone from the app, the
  firmware and both protos; 30/31 now carry the new lists. The OnDemand screen no longer offers them; flood guard
  penalties are shown on the new screen, each with an "Add to ignored" button (hidden once the node is ignored) that
  makes the passing penalty a lasting ignore.
- FW+ Configuration, airtime limits: slider ranges stop where a higher value changes nothing. TX allowance up to
  `100 - region duty cycle` (from `current_tx_util_limit`, rounded up; EU 868: 90), hidden with a note in regions
  without a duty cycle (100%), where the TX and polite gates are off; ChUtil up to 60 (40 + 60 = 100); polite up to 50
  (the polite share reaches the whole TX limit). A stored value above the range shows as the maximum.
- Desktop only, nothing for iOS: the desktop app bundles Noto Color Emoji (`desktopApp/src/main/resources/fonts`, SIL
  OFL 1.1) and registers it with each window's font resolver (`BundledEmojiFallback`), so emoji the system font lacks
  (Windows 10 stops at Emoji 12 and has no flags) no longer draw as boxes. Skipped on macOS; iOS uses Apple Color
  Emoji.

### 137.22: bootloader update on iOS, Bluetooth -> UDP bridge builds, OnDemand admin nodes remembered

Shared code, so Android gets it too. All but the first entry come from the Mac session (2026-12-06).

- The "_bleudp" builds (BnF, BRak, BXn, BRK2) take their board's bootloader package (`bootloaderTargetOf` in
  `MaintenanceUf2.kt` strips the suffix before the alias lookup), over BLE and in the USB maintenance gate.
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

## iOS batch after 137.28 (not yet committed/built)

- Firmware update notification on iOS: `IosMeshNotificationManager.showFirmwareUpdateNotification` (FW+ text via `isFwPlus`).
- Device time zone on iOS: `rememberSystemTimeZonePosixString()` now builds a real POSIX TZ string (was a `GMT0` stub).
- Done bar above numeric/decimal/phone keyboards (iOS has no Return key there): `IosKeyboard.needsDoneBar`, `KeyboardDoneBar`, string `keyboard_done`.
- Removed the iOS `RaisedTextToolbar` (it raised the edit menu above the text). With the on-screen keyboard it made Compose's hide/show requests loop, so the menu flickered or never showed; the platform toolbar works everywhere. The paste icons added with it are gone again (the menu works). Only the message field uses `RaisedTextMenu` (`core/ui/.../RaisedMenu.kt`, enabled on iOS by `LocalRaiseTextMenu`): it passes everything to the platform toolbar and just moves the menu rectangle up, because that field is state-based and its menu sat on the text.
- Landscape split (list + detail): `MeshtasticNavDisplay` now uses an 8dp pane spacer and a decorator (`InteriorEdgeInsetsDecorator`) that stops a pane not touching a window edge from reserving that edge's safe area again. Single-pane behaviour is unchanged.
- Landscape split: the list pane starts at 45% of the window (`PaneSplitMemory` in `MeshtasticNavDisplay.kt`) and remembers where the user drags the divider for the life of the process; the saveable-state decorator (`rememberTransitionSafeSaveableDecorator`) no longer crashes with "Key ... was used multiple times" when a rotation shows one entry in two scenes at once. iOS gives back 17 dp (left) and 23 dp (right) of the landscape side safe area; the divider position is restored each time the drag handle appears (rotation back to landscape).

## Open question for the iOS session (next build): previously connected Bluetooth nodes not remembered on iOS

Reported on iOS after the Bluetooth fixes of 137.34 (build 6/7): the app no longer remembers nodes connected before. Checked on the shared code (cf479f28b8..9dcf77862c): nothing there touches the lists of remembered nodes. `ScannerViewModel`, `UiPrefsImpl`, `CommonGetDiscoveredDevicesUseCase` and the Android bonded list (`AndroidGetDiscoveredDevicesUseCase`, system bond table) are unchanged, so Android is not affected. On iOS the shared code has no list of earlier nodes at all: `IosGetDiscoveredDevicesUseCase` has no bonded source (iOS lists no bonded devices), so a Bluetooth node shows only while it advertises, or while it is the selected device. Only the last advertised name is kept (`UiPrefs.rememberedBleNames`).
What did change on the iOS side: `CoreBluetoothBleConnection` (its own CBCentralManager for the ESP32 OTA) and `refreshServiceCache` (a targeted service lookup when the expected service is missing). Please check on a device whether that second central manager or the lookup disturbs the scan or the selected-device address (`currentDeviceAddressFlow`), and whether the node came back as before under 137.33 (build 5). If it did, the cause is in that code; if it never worked on iOS, a list of earlier nodes would be a new feature (keep the last connected addresses and names in `UiPrefs`, list them under "show remembered devices").

**Answer from the Mac session (2026-12-23): not a regression, the list never existed on iOS.** The remembered
Bluetooth list in the shared code comes only from the system's bonded devices (`AndroidGetDiscoveredDevicesUseCase`);
`IosGetDiscoveredDevicesUseCase` has had no Bluetooth source since the first iOS client (8d6acede8), so on iOS a radio
showed only while advertising or while selected. The CoreBluetooth code of builds 6/7 runs only for the ESP32 OTA and
when a connection lacks the Meshtastic service; it touches neither the scan nor `currentDeviceAddressFlow`.

New on the Mac (next iOS build): `UiPrefs.connectedBleAddresses` (newest first, `MAX_CONNECTED_BLE` = 10,
`rememberConnectedBle` / `forgetConnectedBle`, key `connected-ble` in the shared `ui` store). The iOS card records each
Bluetooth radio it reaches Connected on (`IosCard.start`), and `IosGetDiscoveredDevicesUseCase` lists them as Bluetooth
entries (`MeshtasticBleDevice(address, rememberedName)`), so "show remembered devices" and the selected-device rule
work as on Android; a long press removes one (`DeviceList(forgettableBle, onForgetBle)`). Android never fills the list,
so nothing changes there; the `UiPrefs` interface and `FakeAppPreferences` gained the three members.

**Shared UI changes from the Mac session (2026-12-23), also on Android:**
- Bluetooth names: iOS can report only the start of the advertised name ("Me" of "Meshtastic_835c").
  `UiPrefsImpl.rememberBleName` no longer overwrites a remembered name with its own prefix, `DeviceListEntry.Ble` shows
  the remembered name when it extends the advertised one, and the iOS card records the firmware's name
  (`Shortname_abcd` / `Meshtastic_abcd`, the suffix being the low 16 bits of the node number) once connected over BLE.
- Device rows (`DeviceListItem`): the RSSI moved under the address. In the trailing row it left the name and MAC a
  column a few letters wide with large fonts (seen on Android).
- Message input: the byte counter sits at the right end of the formatting toolbar while that shows; under the field
  only when the toolbar is hidden and the message is near the limit (no empty supporting-text slot any more).
- Message list: a translucent "Unread" button (arrow up, `JumpToUnreadButton`) when messages that poured in at the
  bottom were marked read there; it keeps the oldest one that was unread and scrolls up to it, gone once it is on
  screen. Opening a conversation still scrolls to the first unread by itself, as before.
- Message top bar: back is any tap in the first 120 dp of the bar, its status-bar strip included; the arrow itself is
  unchanged. Taps are logged as "BackTap" (debug).
- iOS edit menu of the message field (`RaisedTextMenu(text, focused)`): the state-based field calls the `showMenu`
  overload with autofill, which iOS drops when moved off the field, so it goes through unmoved; a caret menu is held
  back for 1 s after focusing and after each edit (Compose re-showed it dozens of times while the keyboard came up).
- For the PC: the full check on the Mac fails only on `PositionConfigScreen.kt:171` (UnnecessaryLaunchedEffect, from
  c0bf91cf6, build 35); left untouched here.
- PC answer (2026-12-23): fixed in 93f8f07601 (`@Suppress("UnnecessaryLaunchedEffect")` with a reason; moving the sync
  into the composition body would write state that the same composition reads). Behaviour unchanged.

## Open issue for the iOS session: Mesh+ on iOS does not reconnect to a Hydra (the official iOS app does)

Reported by a tester (2026-12-22/23), Hydra (ESP32, FW+ 13726Hy and 13727Hy), role Client, the tester's iPhone:
- The first pairing with the PIN works and the app connects.
- After a node restart or a manual disconnect, Mesh+ on iOS keeps connecting forever.
- On the same node and iPhone the **official Meshtastic iOS app connects after several tries** (slower than usual).
- Android (Mesh+) reconnects at once, without the PIN. Other boards (T-Beam, Heltec V3 on 13727) reconnect from an
  iPhone without trouble, tested many times.

Serial log of the node (13726Hy, after the role change to Client):
```
  5 s  BLE Advertising started
  6 s  BLE incoming connection 94:89:78:e9:47:13      <- the iPhone, one second after the node started
  6 s  BLE conn 0 peer MTU 23
 36 s  Encryption failed: handle=0, rc=13             <- 30 s pairing/encryption timeout, the iPhone never answered
 48 s  BLE disconnected                               <- the iPhone drops the link ~12 s later
 48 s  BLE Advertising started
 48 s  BLE incoming connection 94:89:78:e9:47:13
 48.9  Pairing complete; Encryption enabled: encrypted=1, authenticated=1, bonded=1
 48.9  subscribe attr 23: true, subscribe attr 20: true, mtu=517
 49-61 s  nothing: no "BLE onWrite", no "Client wants config"
```
On 13727 (role Client) the same cycle (link, 30 s timeout, drop) repeated every ~42 s, three times, without success.

What follows:
1. The first link after a restart or disconnect: iOS does not answer the encryption request and times out after 30 s.
   This is between iOS and the node; the official app hits it too, it just sits it out.
2. **On our side:** once a later link is encrypted, subscribed and at MTU 517, Mesh+ never writes ToRadio
   `want_config_id` (the node receives no write at all). The official app moves on at that point.

To check in the app (iOS):
- The connection state machine after a failed attempt (iOS drops the link after the encryption failure): does the app
  stay on the previous session (old connection object, waiting for a read or a service discovery that never comes)
  and so never start the config on the new link?
- Is `want_config` sent only after an event that a resumed link (encrypted at once from the bond) never produces,
  e.g. a PIN prompt or a pairing completion?
- Safety net: when the link is connected and subscribed but the config has not started within a few seconds, send
  `want_config` again, or drop the link and connect afresh.
- CoreBluetooth errors such as encryption timed out / peer removed pairing information: cancel and start a new
  connection instead of waiting.
- `IosLinkJournal` entries for each step (connect, service discovery, subscriptions, the first `want_config` write), so
  the next test shows where the app stops.

Firmware context (no change for this issue):
- On an encryption failure the node does not drop the link: the failure reaches the library's default handler
  (`Using default onAuthenticationComplete`), so the iPhone drops after ~12 s. Dropping at once in the firmware is a
  possible later mitigation.
- Coming in FW 13728: Hydra without the ROUTER_LATE default role, and the `hydra_blegrace` variant (no light sleep
  while pairing and for 60 s after a connect or disconnect). Not related to this issue: as Client the node never naps.
- Android side, to do on the PC after the Mac commit: add `hydra_blegrace` to `core/model/.../FwPlusFirmware.kt`
  (`withFwPlusVariantTarget`, `fwPlusBaseEnv`), so an app update does not switch that variant to plain `hydra`.

Test after a fix: Hydra as Client, iPhone paired with the PIN. Restart the node, reconnect from Mesh+; then disconnect
by hand and reconnect. Each time a serial log of the node, and the same with the official iOS app for comparison.

Mac answer (2026-12-23), uncommitted until the next iOS build:
- Where the app stopped: iOS never reports a bond, so every BLE attempt on iOS waited the full 90 s pairing window for
  the FROMNUM subscription. When the iPhone dropped the link after the failed encryption (~48 s), Kable kept the
  observation alive (observation failures are suppressed) and the transport sat in that wait on a dead link, so it
  never set up the node's next, already encrypted link (no `want_config`). The wait could only end at 90 s, by which
  time the node was in its next 30 s encryption timeout.
- Fix in `BleRadioTransport` (common, no change on Android): the subscription wait also ends as soon as the link drops
  (after having been up), so the reconnect loop starts a new attempt at once.
- As the stock iOS app does, iOS now remembers the radios whose FROMNUM subscription confirmed
  (`BluetoothRepository.hasPairedBefore` / `recordPairing`, NSUserDefaults on iOS; Android keeps the system bond).
  Those get the short 5 s wait and 30 s profile budget instead of 90 s + 120 s, so a stuck link is dropped before the
  node's 30 s encryption timeout. A remembered radio that stays silent for the short wait is forgotten, so the next
  attempt allows a PIN again (reflashed or reset node).
- Test: `a link that drops during the PIN window ends the wait at once and reconnects`.
- Not done: dropping the link on a CoreBluetooth "encryption timed out" / "peer removed pairing information" error
  (Kable does not surface CBError codes to the transport); the drop-aware wait covers the first.

## iOS build 10 (on top of 137.38): changes the PC session should know about

- `DatabaseManager.withDb` (common, also Android): the 30 s wedge deadline is now counted in 1 s slices
  (`awaitAwake`), so a process freeze costs one slice, and a block that completed as the deadline fired is not treated
  as wedged. Found in iOS logs: a write frozen by an iOS suspension woke up past its deadline (`withDb took 918311ms
  ... held 3127ms`), was abandoned, and the pool reopens and quarantines that followed left session operations admitted
  forever, so `Transport teardown blocked ... waiting for 620 admitted session operation(s)` and no TCP card reconnected
  after a wake. Android Doze can freeze the process the same way. `core:database` jvmTest passes unchanged.
- iOS crash seen once (TestFlight build 9): Ktor's selector `File descriptor 1058 is larger or equal to FD_SETSIZE
  (1024)`. Likely a descriptor leak from those pool reopens; iOS now logs the open descriptor count on each return and
  background refresh to confirm.
- Fourth node card on iOS (`IosCardHost.MAX_CARDS = 4`); PL `fwplus_slot_card` is now "Nod %1$d" (shorter, fits four
  buttons; shared with Android).
- iOS: the "Provide phone location to mesh" switch (the common `PrivacySettingsContent`), with background location
  (`UIBackgroundModes` location, blue indicator) while it is on.
- iOS: Settings > Debug > app logs (`IosLogBuffer`, in memory): a switch "Keep app logs" (off by default) in release
  builds, always on in debug builds. `AppLogCaptureSwitch` is a no-op on Android/desktop.

## For the PC session (after iOS build 10)

- **Shared code, Android gets it with the next build:**
  - Notifications: a card that sends a message or reaction claims its notification keys first
    (`CommandSenderImpl.claimOwnNotifications`, keys `m:<id>:<packetId>` / `r:<id>:<packetId>`, the same keys
    `MeshDataHandlerImpl` claims), so another card whose node hears our own message over LoRa stays quiet; it still
    stores it. `MeshDataHandlerImpl` now claims for direct messages and their reactions too, not only broadcasts.
  - Node list FAB: third item "Add node by ID" (`MeshtasticImportFAB(onAddNodeById)`, `parseNodeIdInput`: `!a1b2c3d4`,
    8 hex digits, or the decimal number; 0 and broadcast refused). `NodeListViewModel.addNodeById` installs a placeholder
    node ("Meshtastic c3d4"), asks it once for its user info, and opens its details; name and key arrive with the answer
    or its next NodeInfo broadcast. A known node is only opened.
- **To do on Android (iOS done):** a tester's nRF52 Bluetooth DFU broke off on iOS with several nodes connected over
  Bluetooth at once (the 2026-12-06 Android DFU test also saw the other cards drop). iOS now lets the other cards'
  Bluetooth links go while one card runs a firmware update (`progress != null || isOtaUpdateActive`) that may use
  Bluetooth (the card's link at the start is not TCP or serial: the DFU moves the card's address to the bootloader and
  back, so it is read once), and reconnects them once the update has been over for 2 s (right after the success
  message; the delay only rides out a step change), unless the user picked another node meanwhile; TCP and serial cards stay connected
  (`IosCard.pauseBluetooth` / `resumeBluetooth`, `IosCardHost.onFirmwareUpdate`).
  Android cards live in separate processes, so this needs a cross-process signal, e.g. per-slot receivers like
  `CloseCardReceiver` (pause / resume actions, card 1 included), with each card remembering its paused address.
