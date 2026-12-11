# Mesh+ 137 — Privacy Policy / Polityka prywatności

Last updated / Ostatnia aktualizacja: 2026-12-11

## English

Mesh+ 137 is a free, open-source client for LoRa mesh radios running Meshtastic®-compatible firmware, including the
FW+ (firmware-plus137) builds. Source code: https://github.com/And137/apk-plus137 (GNU GPL v3).

**We collect no data.** The app has no accounts, no advertising, no analytics and no tracking. The author runs no
server that receives anything from the app.

**What stays on your device.** Messages, node lists, positions, settings and logs are stored only on your phone and on
your own radios. They leave the phone only towards the radio you connect to (Bluetooth, local network or USB) and, from
there, over the LoRa mesh, as you choose to send them.

**Location.** With your permission the app uses your location to show you on the map, to measure distances to nodes
and, only if you turn it on, to share your position with your radio and the mesh. It is never sent to us.

**Bluetooth and local network.** Used only to find and connect to your radios.

**Internet connections the app can make**, each only when you use the feature:
- Map tiles and map layers (e.g. OpenFreeMap, OpenStreetMap, OpenTopoMap, Esri ArcGIS, weather and terrain layers).
  These providers see your IP address and the map area requested, under their own privacy policies.
- Firmware updates: release lists and files from GitHub (github.com, api.github.com) and the Meshtastic device catalog
  (api.meshtastic.org, release.meshtastic.org).
- MQTT: only if you configure and enable it (see "MQTT" below).
- Links you open yourself (documentation, GitHub) open in your browser.

**MQTT (optional, off unless you turn it on).** MQTT lets your radio exchange mesh messages with a server (a "broker") on the internet. The app takes part only when "MQTT" and "Proxy to client" are enabled in your radio's MQTT settings and the switch "MQTT proxy in this app" is not turned off: the radio then hands the messages to the app, and the app forwards them to the broker address you entered, and the other way round. With any of them off, the app contacts no broker. What is sent depends on your radio's settings, not on the app:
- Messages on channels whose uplink is enabled go from your radio to the broker; messages from the broker on channels whose downlink is enabled go to your radio. Channels with uplink and downlink off are not sent.
- With "Encryption enabled" on, the broker receives them encrypted with the channel's key; whoever holds the key (for the default public channels, anyone) can read them.
- With "JSON enabled" on, the broker receives readable copies of text messages, positions and telemetry.
- With "Map reporting" on, your node's name, position (with the precision you chose), hardware, region and firmware are published periodically.
- Packet metadata (sender and receiver node numbers, channel name, timestamp) accompany the messages.
The broker, its operator and anyone subscribed to it see what you send there, under their own privacy policy. Mesh+ 137 stores nothing about it and sends nothing to us. Use a broker you trust and a private channel key, or leave MQTT off.

**Children.** The app is not directed at children and collects no data from anyone.

**Contact.** Questions: open an issue at https://github.com/And137/apk-plus137/issues

Meshtastic® is a registered trademark of Meshtastic LLC. Mesh+ 137 is an independent project, not affiliated with or
endorsed by Meshtastic LLC.

## Polski

Mesh+ 137 to darmowy klient o otwartym kodzie dla radiowych sieci LoRa mesh z firmware zgodnym z Meshtastic®, w tym
z wersjami FW+ (firmware-plus137). Kod źródłowy: https://github.com/And137/apk-plus137 (GNU GPL v3).

**Nie zbieramy żadnych danych.** Aplikacja nie ma kont, reklam, analityki ani śledzenia. Autor nie prowadzi serwera,
który otrzymywałby cokolwiek z aplikacji.

**Co zostaje na urządzeniu.** Wiadomości, listy węzłów, pozycje, ustawienia i logi są przechowywane tylko w telefonie
i w Twoich radiach. Opuszczają telefon wyłącznie w stronę radia, z którym się łączysz (Bluetooth, sieć lokalna lub
USB), a stamtąd przez sieć LoRa mesh — tak, jak sam zdecydujesz.

**Lokalizacja.** Za Twoją zgodą aplikacja używa lokalizacji, aby pokazać Cię na mapie, mierzyć odległości do węzłów
i — tylko jeśli to włączysz — udostępniać Twoją pozycję radiu i sieci. Nigdy nie jest wysyłana do nas.

**Bluetooth i sieć lokalna.** Służą wyłącznie do wyszukiwania Twoich radiów i łączenia się z nimi.

**Połączenia z internetem**, każde tylko wtedy, gdy korzystasz z danej funkcji:
- Kafelki i warstwy map (np. OpenFreeMap, OpenStreetMap, OpenTopoMap, Esri ArcGIS, warstwy pogody i terenu). Ci
  dostawcy widzą Twój adres IP i żądany obszar mapy, zgodnie z własnymi politykami prywatności.
- Aktualizacje firmware: listy wydań i pliki z GitHuba (github.com, api.github.com) oraz katalog urządzeń Meshtastic
  (api.meshtastic.org, release.meshtastic.org).
- MQTT: tylko jeśli go skonfigurujesz i włączysz (zob. „MQTT” poniżej).
- Linki otwierane przez Ciebie (dokumentacja, GitHub) otwierają się w przeglądarce.

**MQTT (opcjonalnie, domyślnie wyłączone).** MQTT pozwala radiu wymieniać wiadomości sieci mesh z serwerem („brokerem”) w internecie. Aplikacja uczestniczy w tym tylko wtedy, gdy w ustawieniach MQTT radia włączone są „MQTT” i „Proxy do klienta”, a przełącznik „Proxy MQTT w tej aplikacji” nie jest wyłączony: radio przekazuje wiadomości aplikacji, a ona wysyła je do wpisanego przez Ciebie brokera i odwrotnie. Gdy którekolwiek z nich jest wyłączone, aplikacja nie łączy się z żadnym brokerem. To, co jest wysyłane, zależy od ustawień radia, nie aplikacji:
- Wiadomości z kanałów z włączonym uplinkiem trafiają z radia do brokera; wiadomości z brokera na kanałach z włączonym downlinkiem trafiają do radia. Kanały z wyłączonym uplinkiem i downlinkiem nie są wysyłane.
- Przy włączonym „Szyfrowaniu” broker dostaje je zaszyfrowane kluczem kanału; kto zna klucz (w domyślnych publicznych kanałach: każdy), może je odczytać.
- Przy włączonym „JSON” broker dostaje czytelne kopie wiadomości tekstowych, pozycji i telemetrii.
- Przy włączonym „Raportowaniu mapy” okresowo publikowane są nazwa Twojego węzła, jego pozycja (z wybraną dokładnością), sprzęt, region i wersja firmware.
- Do wiadomości dołączane są metadane pakietu (numery nadawcy i odbiorcy, nazwa kanału, czas).
Broker, jego operator i każdy, kto go subskrybuje, widzą to, co tam wyślesz, zgodnie z własną polityką prywatności. Mesh+ 137 niczego o tym nie zapisuje i nic nie wysyła do nas. Używaj zaufanego brokera i prywatnego klucza kanału albo zostaw MQTT wyłączone.

**Dzieci.** Aplikacja nie jest skierowana do dzieci i od nikogo nie zbiera danych.

**Kontakt.** Pytania: zgłoszenie na https://github.com/And137/apk-plus137/issues

Meshtastic® jest zastrzeżonym znakiem towarowym Meshtastic LLC. Mesh+ 137 to niezależny projekt, niezwiązany
z Meshtastic LLC ani przez nią nierekomendowany.
