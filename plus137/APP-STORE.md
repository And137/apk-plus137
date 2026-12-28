# Mesh+ 137 — App Store Connect texts

Ready-to-paste texts for the App Store listing (iOS 1.0). Limits from App Store Connect are noted per field.
Do not use "Meshtastic" in the name, subtitle or keywords (trademark; App Review guideline 2.3.7); the description may
say "Meshtastic®-compatible" with the disclaimer.

## General

| Field | Value |
|---|---|
| Name (30) | Mesh+ 137 |
| Bundle ID | io.github.and137.meshplus137 |
| Primary category | Utilities |
| Secondary category | Navigation |
| Price | Free (0) |
| Support URL | https://github.com/And137/apk-plus137/issues |
| Marketing URL | https://github.com/And137/apk-plus137 |
| Privacy Policy URL | https://github.com/And137/apk-plus137/blob/main/plus137/PRIVACY.md |
| Copyright | 2026 And137 (GPL v3; based on Meshtastic-Android) |
| Version / build | 1.0 (3) |

## App Privacy (nutrition label)

"Data Not Collected". No tracking. Matches `iosApp/MeshPlus137/MeshPlus137/PrivacyInfo.xcprivacy`.

## Age rating

All answers "None" / "No" except: user-generated content — messages between users over the user's own radio mesh,
peer-to-peer, no server and no public feed. Expected rating 4+ (Apple may set 12+ for unmoderated messaging).

## Export compliance

Uses only standard encryption of the Meshtastic protocol (AES-CTR for channels, Curve25519/X25519 + AES-CCM for direct
messages), no proprietary cryptography. Declared exempt: `ITSAppUsesNonExemptEncryption = NO` in `iosApp/MeshPlus137/
Info.plist`, so App Store Connect does not ask on every upload.

---

## English (en-US)

**Subtitle (30):** LoRa mesh radio client

**Promotional text (170):**
Off-grid messaging over your own LoRa mesh radios. Full support for FW+ firmware: on-demand node statistics, manual
next hops, packet viewer and more.

**Keywords (100):**
lora,mesh,off-grid,radio,emergency,offline,messaging,node,firmware,ham,sos,network,hiking

**Description (4000):**
Mesh+ 137 connects your iPhone or iPad to LoRa mesh radios and lets you message, share positions and look after your
network without mobile coverage or the internet. The LoRa mesh is the network: messages hop from radio to radio, so it
keeps working where phones do not — in the mountains, during outages and in emergencies.

Works with Meshtastic®-compatible radios over Bluetooth or Wi-Fi/Ethernet. It is the only iPhone and iPad app with
full support for the advanced features of the FW+ (firmware-plus137) builds.

MESSAGING AND MAP
• Channel and direct messages, reactions, replies and delivery status
• Nodes on the map with distance, signal, battery and telemetry
• Optional: your phone's position for a radio without GPS, also in the background
• Offline-friendly: your data stays on your phone and your radios

UP TO FOUR RADIOS AT ONCE
• Node cards: keep up to four radios connected and switch between them with one tap
• Each card keeps its own messages; node databases are shared

FW+ FEATURES
• On-demand statistics from any FW+ node: traffic, air activity, noise floor, routing table, neighbours
• Manual next hops, favorites and ignored lists, flood guard and Broadcast Assist settings
• Packet viewer with filters and statistics
• FW+ status messages on the node list

RADIO MANAGEMENT
• Full radio, module and channel configuration, also for remote nodes with an admin key
• Firmware updates over Bluetooth (nRF52, including the bootloader) and Wi-Fi (ESP32)

PRIVACY
No accounts, no ads, no analytics, no tracking. Free and open source (GNU GPL v3):
https://github.com/And137/apk-plus137

Requires a LoRa radio with Meshtastic®-compatible firmware. Meshtastic® is a registered trademark of Meshtastic LLC;
Mesh+ 137 is an independent project, not affiliated with or endorsed by Meshtastic LLC.

**What's new (4000):** First release on the App Store.

---

## Polski (pl)

**Podtytuł (30):** Klient radiowej sieci LoRa

**Tekst promocyjny (170):**
Wiadomości bez zasięgu przez Twoje własne radia LoRa mesh. Pełna obsługa firmware FW+: statystyki na żądanie,
ręczne następne skoki, podgląd pakietów i więcej.

**Słowa kluczowe (100):**
lora,mesh,radio,offline,awaryjna,łączność,wiadomości,węzeł,firmware,krótkofalarstwo,sos,sieć

**Opis (4000):**
Mesh+ 137 łączy iPhone'a lub iPada z radiami LoRa mesh i pozwala pisać wiadomości, udostępniać pozycję i dbać o sieć
bez zasięgu komórkowego i bez internetu. Sieć LoRa mesh to Twoja sieć: wiadomości przeskakują od radia do radia, więc
działa tam, gdzie telefony milkną — w górach, podczas awarii i w sytuacjach kryzysowych.

Współpracuje z radiami z firmware zgodnym z Meshtastic® przez Bluetooth lub Wi-Fi/Ethernet. To jedyna aplikacja na
iPhone'a i iPada, która w pełni obsługuje zaawansowane funkcje firmware FW+ (firmware-plus137).

WIADOMOŚCI I MAPA
• Wiadomości na kanałach i bezpośrednie, reakcje, odpowiedzi i status doręczenia
• Węzły na mapie z odległością, sygnałem, baterią i telemetrią
• Opcjonalnie: pozycja telefonu dla radia bez GPS, także w tle
• Twoje dane zostają w telefonie i w Twoich radiach

DO CZTERECH WĘZŁÓW NARAZ
• Karty nodów: do czterech węzłów połączonych jednocześnie, przełączanie jednym dotknięciem
• Każda karta ma własne wiadomości, bazy węzłów są wspólne

FUNKCJE FW+
• Statystyki na żądanie z dowolnego węzła FW+: ruch, aktywność w eterze, poziom szumu, tablica routingu, sąsiedzi
• Ręczne następne skoki, listy ulubionych i ignorowanych, ochrona przed zalewaniem i wspomaganie rozgłoszeń
• Podgląd pakietów z filtrami i statystykami
• Statusy FW+ na liście węzłów

ZARZĄDZANIE RADIEM
• Pełna konfiguracja radia, modułów i kanałów, także zdalnych węzłów z kluczem administratora
• Aktualizacja firmware przez Bluetooth (nRF52, także bootloader) i Wi-Fi (ESP32)

PRYWATNOŚĆ
Bez kont, reklam, analityki i śledzenia. Darmowa i otwarta (GNU GPL v3):
https://github.com/And137/apk-plus137

Wymaga radia LoRa z firmware zgodnym z Meshtastic®. Meshtastic® jest zastrzeżonym znakiem towarowym Meshtastic LLC;
Mesh+ 137 to niezależny projekt, niezwiązany z Meshtastic LLC ani przez nią nierekomendowany.

**Co nowego:** Pierwsze wydanie w App Store.

---

## App Review notes (English)

Mesh+ 137 is a client for LoRa mesh radios (hardware). Without a radio, please use the built-in demo:

1. Open the "Connect" tab (the router icon, rightmost in the bottom bar).
2. Under "Demo Mode" tap "Demo Mode" and select it. The app then behaves as if connected to a radio with a populated
   mesh: Messages, Nodes, Map and Settings all work.

No account or login is needed. Bluetooth is used to connect to the user's radio, local network access to reach radios on
Wi-Fi, and location (when in use) to show the user on the map and, only if enabled, share the position with their own
radio. Background modes: "bluetooth-central" keeps the connection to the user's radio for incoming messages;
"fetch" (BGAppRefreshTask) lets the app pick up messages from a Wi-Fi radio; "location" is explained below.

Background location: many of these radios have no GPS. The optional setting "Provide phone location to mesh" (Settings,
off by default) sends the phone's position to the user's own radio, which shares it with the other radios in the
off-grid mesh. This is a standard feature of Meshtastic mesh networks, used for hiking, search and rescue, and emergency
communication where there is no cellular coverage. The background location mode keeps the radio's position current
while the screen is locked, which is how these devices are normally carried. Updates run only while the setting is on
and a radio is connected, and the blue location indicator is shown the whole time. The position goes only to the user's
own radio; it is never sent to a server or any third party.

The app is free and open source (GPL v3): https://github.com/And137/apk-plus137

## Screenshots

- iPhone 6.9" (1290×2796 or 1320×2868): from the iPhone 15 Pro Max (1290×2796), up to 10.
- iPad 13" (2064×2752 or 2048×2732): required because the app supports iPad.
