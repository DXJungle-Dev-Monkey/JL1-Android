<p align="center">
  <img src="docs/assets/aap.jpg" alt="DX Jungle ape — JL1 Chat" width="520">
</p>

<h1 align="center">JL1 Chat for Android</h1>

<p align="center">
  <strong>JungleLink JL1 radio chat from your phone</strong><br>
  by <a href="https://dxjungle.nl"><strong>DX Jungle — dxjungle.nl</strong></a> · Dev-Monkey
</p>

<p align="center">
  <a href="https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases/latest/download/JL1Chat-v0.2.11.apk"><strong>⬇ Download JL1 Chat v0.2.11 (Android APK)</strong></a>
  ·
  <a href="https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=en">Download page &amp; install guide (English)</a>
  ·
  <a href="https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=nl">Downloadpagina &amp; installatie-uitleg (Nederlands)</a>
  ·
  <a href="https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases">All releases</a>
</p>

<p align="center">
  Android 7.0+ · 630 KB · no account, no server — your phone talks to the radio
</p>

---

**JL1 Chat** is a simple, MeshCore-style chat client for **JungleLink JL1**,
the DX Jungle radio data protocol — in Monkey Talkie colours (dark jungle
green, bright green, amber accents, and our ape on the startup screen),
the same palette as the Monkey Talkie web flasher and download page. It runs the exact same
modem and protocol as [JungleLink Studio](https://dxjungle.nl) on
dxjungle.nl and the JL1 background decoder in the
[Monkey Talkie 950 Pro](https://github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro)
firmware, so the app, the web tool and the handheld all speak the same
language — most JL1 stations meet on **434.750 MHz FM**.

The phone couples to any handheld radio acoustically: microphone and
speaker next to the radio, no cables, no CAT, no Bluetooth pairing needed.
Phone-to-phone (speaker to microphone) works too, which makes testing easy.

> **Credits:** JL1 Chat and the JungleLink JL1 protocol are developed by
> **[DX Jungle](https://dxjungle.nl)** (Dev-Monkey). dxjungle.nl is the
> home of the project — try JungleLink Studio there, follow development,
> and join the operators testing JL1 on air. *Keep things Monkey Proof.* 🍌

## Download & install

- **Direct APK:** [JL1Chat-v0.2.11.apk](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases/latest/download/JL1Chat-v0.2.11.apk)
- **Step-by-step install page (English / Nederlands, for testers):**
  [dxjungle-dev-monkey.github.io/JL1-Android](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=en)
  ([Dutch version](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=nl))
  — also in this repo as [docs/INSTALL-EN.md](docs/INSTALL-EN.md) and
  [docs/INSTALL.md](docs/INSTALL.md).

No developer mode is needed: download the APK, allow your browser (or the
Files app) to install unknown apps when Android asks, and open it.
SHA-256 of the v0.2.11 release APK:

```
64683d15cec8c037375d39518769cf382c878e5278dcbd435f5c1beee66cb1e8
```

## Screenshots

<p align="center">
  <img src="docs/assets/splash.jpg" alt="JL1 Chat startup screen with the DX Jungle ape" width="240">
  &nbsp;&nbsp;
  <img src="docs/assets/scope.jpg" alt="JL1 Chat audio scope receiving a CQ" width="240">
</p>

Startup screen (ape, DX in bright green, JUNGLE in white) and the live
audio scope receiving a CQ.

## Features (v0.2.11)

- **Chats + All messages** — a chronological **All messages** overview
  (every broadcast and directed message, received and sent, in Audio
  and Monkey Talkie mode) sits next to the broadcast channel and the
  directed chats per callsign. Bubbles show sender > destination, time,
  SNR and ACK status; tapping a message in All messages jumps to its
  chat. A red unread dot with count appears on the Chats tab, the
  overview and the chat itself when new traffic arrives elsewhere.
  Traffic addressed to other stations stays visible in the channel,
  exactly like on the Monkey Talkie. A directed message always groups
  under the sender's chat (auto-created, station included) — also when
  it is addressed to the radio's callsign instead of the app callsign —
  so no received message can silently disappear.
- **Sound on received message** — a short notification sound when a
  JL1 message comes in (Audio or Monkey Talkie mode, also with the
  screen off), on by default, toggle in Settings. Silent mode and
  Do Not Disturb are respected; own messages and ACKs stay quiet.
- **Stations** — heard stations with last-heard time and SNR; send HELLO
  or CQ; tap a station to open a directed chat.
- **Quick Send** — the 16 JL1 templates (01 CQ CQ CQ … 16 BEER TIME),
  sent with your callsign in front, with a persistent favourite. The same
  templates as the Monkey Talkie firmware.
- **Audio scope + waterfall** — a professional FFT spectrum (about two
  thirds) with peak hold and a thin waveform strip, below it a smaller
  scrolling waterfall (about one third) of the same FFT in the Monkey
  Talkie CW-decoder heat
  colours (deep blue → teal → green → amber), plus a level meter.
  Always visible for RX and TX audio, so you can
  *see* the analogue audio arriving at / leaving the phone. Fed from the
  existing capture/playback paths; it never opens the microphone itself.
  A red **CLIPPING — TOO LOUD** border/banner (amber HOT from -6 dBFS)
  warns the moment the microphone or TX level overloads.
- **Raw audio + debug** — capture source Auto/Unprocessed/Voice
  recognition/Microphone (Auto prefers raw UNPROCESSED audio, no AGC /
  noise suppression / echo cancellation), RX input trim -24..+12 dB, and
  an Audio debug panel in Settings with live peak/RMS/headroom,
  clipping counter, effect status and a copyable debug report for
  testers.
- **Distance & bearing** — a received message that carries a grid (or GPS
  coordinates) shows how far that station is from you, with bearing
  (📍 ≈114 km · SE), in the chat and in Stations. Measured from your
  saved manual grid when you set one, else from a fresh phone position;
  grid distances are rounded and honestly marked ≈.
- **Send location** — Off (default) / Grid / Grid+GPS, like the Monkey
  Talkie (MENU 0 4 7 7): your Maidenhead grid is appended to CQ, Quick Send
  and messages (`CQ PD1XYZ JO22NC`), with coordinates after it in Grid+GPS
  mode. Location permission is only asked when you choose Grid or Grid+GPS.
  A saved manual grid always wins (clear it to use the phone position
  again); Settings always shows which source is in use.
- **PSK Reporter** — opt-in (default off) reporting of heard JL1 stations
  to [pskreporter.info](https://pskreporter.info), mode JL1, like
  JungleLink Studio. Pick a preferred band from the dropdown in Settings (11 m 27.250 /
  10 m 29.600 / 70 cm 434.750); amateur and CB callsigns (19XX01) both
  work, with your grid. Batched at most once per five minutes, as PSK
  Reporter asks.
- **Connection choice** — Settings → Connection: **Audio** (default,
  phone microphone/speaker) or **Monkey Talkie (Bluetooth)**
  (experimental; receiving confirmed on hardware). In Monkey Talkie
  mode there is no audio at all: the app speaks the Ferrite link
  protocol to the radio, received JL1 comes from the radio's own
  decoder into Chats and All messages, and a terminal console runs
  Ferrite commands. While connected, a foreground service with a
  quiet notification keeps the link open when the phone screen goes
  to sleep (auto-reconnect with backoff, unread count on the
  notification, Disconnect action). Sending uses the proposed `jl1` terminal command —
  current firmware does not have it yet, so the radio refuses for now
  and the app shows that honestly (see
  [docs/BT-COMPANION.md](docs/BT-COMPANION.md)).
- **No frequency in the main UI** — the radio decides the frequency.
  Settings only hints that 434.750 FM is what most JL1 stations use.
- **Your callsign, not ours** — a fresh install starts as `NOCALL` until
  you set your own call in Settings (PSK Reporter stays blocked while it
  is NOCALL).
- **DX Jungle identity** — the ape is the launcher icon and the startup
  screen (square picture over a blurred full-screen jungle backdrop),
  DX in bright green, JUNGLE in white, credits to
  [DXJungle.nl](https://dxjungle.nl) on the startup screen, in the header
  and in Settings.

## How it works (acoustic mode)

The phone microphone and speaker couple to an old handheld radio:

1. Radio on **434.750 FM**, squelch open if possible, volume moderate.
2. Phone near the radio speaker: the app listens continuously and decodes
   JL1 from raw audio (UNPROCESSED capture where supported; echo
   cancellation / noise suppression / AGC are switched off and kept off —
   they destroy data audio). If the scope flashes CLIPPING, turn the
   radio volume down or move the phone further away.
3. To send, the app shows a "hold PTT" prompt, then plays the modulated
   audio through the phone speaker into the radio microphone.
4. Start with **Robust** speed and a modest TX level — FM limiters
   distort loud data audio. Watch the audio scope: clean peaks in the
   JL1 passband, no clipping.

Phone-to-phone (speaker to microphone, no radio) also works for testing:
install on two phones, or use one phone against JungleLink Studio on
dxjungle.nl.

### First test (2 minutes)

1. Install, open the app, set your callsign in **Settings** (it starts as
   `NOCALL`).
2. Allow the microphone permission — that is the receiver.
3. Second phone (or Studio) nearby, both on **Robust**: send
   **Quick Send 03 QRV JL1** and watch it appear on the other side.
4. Then a directed message back and forth to see the ACK arrive.
5. With a radio: 434.750 FM, squelch open, phone next to the speaker,
   and send a CQ — a Monkey Talkie with the JL1 decoder on (MENU 0 4 7)
   will hear you, and its Quick Send will show up in the app.

## Permissions & privacy

| Permission | Why | When |
|---|---|---|
| Microphone (`RECORD_AUDIO`) | Receiving JL1 audio | Asked on first use; the app cannot receive without it |
| Location (coarse/fine) | Send location Grid / Grid+GPS, distance to heard stations | Only if you switch Send location on; default Off |
| Bluetooth scan/connect | Monkey Talkie mode (Ferrite link over BLE) | Only when you choose Monkey Talkie in Settings → Connection |
| Notifications / foreground service / wake lock | Keep the Monkey Talkie link open with the screen off | Only while connected in Monkey Talkie mode; quiet notification, no sound |
| Internet / network state | PSK Reporter reporting | Only used when you switch PSK Reporter on (default off) |

No account, no analytics, no tracking, no server of ours. Messages live
in memory only; settings are stored on the phone. The only network
traffic the app can generate is the opt-in PSK Reporter report (your
callsign, grid, and the stations you heard — that is what PSK Reporter is
for). Your location is only transmitted over the radio if you explicitly
choose Grid or Grid+GPS, and then it is part of the message text, visible
to everyone who hears it — like on the Monkey Talkie.

## Bluetooth — Monkey Talkie mode (experimental)

Settings → Connection → **Monkey Talkie (Bluetooth)** switches the app
from audio to the radio itself. The RT-950 Pro BLE module (`ff31`
control, `ff32`/`ffe1` data, MTU 512) is a transparent UART bridge, and
the app speaks the real **Ferrite link protocol v1** over it: HELLO,
PIN AUTH when the radio's PIN lock is on, SUBSCRIBE to event-log
pushes, LOG_READ seeding/polling, and CMD terminal commands with a
console in Settings. JL1 messages the radio decoded (event-log source
JL1) appear in Chats and All messages with sender and text; no
microphone or speaker is used. Connecting and receiving were
confirmed on real hardware on 2026-12-24.

Sending is prepared against a proposed terminal command
(`jl1 send <dst> <text>`, `jl1 cq <text>`) that the firmware does not
have yet — until it lands, the radio refuses and the app shows the
refusal in the chat status and console instead of pretending success.
Details and the proposed command:
[docs/BT-COMPANION.md](docs/BT-COMPANION.md). Receiving is proven on
hardware; sending still waits for the firmware command. Audio mode
stays the default.

While connected, a foreground service (type `connectedDevice`) with
a quiet persistent notification — ape icon, status, unread count,
Disconnect action — keeps the BLE link and Ferrite session alive
when the phone screen goes to sleep, including the 8 s SUBSCRIBE
renew the radio needs (a partial wake lock is held only while
connected, because Doze would otherwise defer that renew past the
radio's 10 s push expiry). If the link drops (radio off, out of
range) the app reconnects by itself with backoff (2 s → 60 s);
status shows in Settings and on the notification. A refused radio
PIN is never retried automatically. For the most reliable
screen-off link, exempt JL1 Chat from battery optimisation —
Settings → Monkey Talkie shows whether it is exempt and links to
the system battery settings. Honest limit: aggressive OEM battery
killers and force-stopping the app can still break the background
link; then reconnect from Settings.

The last connected Monkey Talkie is remembered: starting the app in
Monkey Talkie mode reconnects it automatically (foreground service
included). Disconnect stops it for that app session; the next app
start connects again. **Forget this Monkey Talkie** in Settings
clears the remembered radio, and scanning/connecting another radio
replaces it. Messages logged on the radio while disconnected are
caught up on reconnect (the app remembers the newest log entry it
showed), instead of being skipped.

## Build from source

No Gradle, no Android Studio needed — plain `aapt2` / `javac` / `d8` /
`zipalign` / `apksigner`:

```sh
scripts/build-apk.sh   # JDK 17 + Android SDK 34 in $ANDROID_HOME
```

Package `nl.dxjungle.jl1`, label "JL1 Chat", min Android 7 (API 24),
target SDK 34, version 0.2.11 (versionCode 14).

JVM tests for modem/protocol/location (pure Java, no emulator):

```sh
javac -encoding UTF-8 -d /tmp/jl1test \
  app/src/main/java/nl/dxjungle/jl1/Jl1Modem.java \
  app/src/main/java/nl/dxjungle/jl1/Jl1Protocol.java \
  app/src/main/java/nl/dxjungle/jl1/PskReporter.java \
  app/src/main/java/nl/dxjungle/jl1/SendLocation.java \
  app/src/main/java/nl/dxjungle/jl1/Distance.java \
  app/src/main/java/nl/dxjungle/jl1/AudioLevels.java \
  app/src/main/java/nl/dxjungle/jl1/WaterfallPalette.java \
  app/src/main/java/nl/dxjungle/jl1/FerriteLink.java \
  app/src/main/java/nl/dxjungle/jl1/FerriteClient.java \
  app/src/main/java/nl/dxjungle/jl1/UnreadChats.java \
  app/src/main/java/nl/dxjungle/jl1/ReconnectBackoff.java tests/Jl1Test.java
java -cp /tmp/jl1test Jl1Test
```

CI ([.github/workflows/build.yml](.github/workflows/build.yml)) runs these
tests and builds an APK artifact on every push and pull request.

> ⚠️ **Signing warning:** the CI artifact (and any local build) is signed
> with a throwaway debug key. It will **not** install as an update over
> the official release APK — Android refuses updates signed with a
> different key. Release APKs are signed with the maintainer's fixed
> release keystore, which is never committed to this repository. For
> updates, always use the APK from
> [Releases](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases).

## Architecture

Three layers, mirroring JungleLink Studio and the Monkey Talkie firmware
so all three stay bit-compatible — details in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md):

- **`Jl1Modem.java`** — OFDM-like multi-carrier modem in a ~2 kHz audio
  passband (12 kHz sample rate, FFT 256, bins 11–53, Robust BPSK /
  Normal QPSK / Fast 16-QAM, rate-1/2 K=7 FEC with soft Viterbi,
  Schmidl-Cox sync, CFO correction). Line-for-line Java port of the web
  modem; modulator output is sample-identical to the JS original.
- **`Jl1Protocol.java`** — frames (`JL` magic, CRC32), HELLO/CONNECT/
  CHAT/CQ/ACK/PING/PONG, 180-byte fragmentation, selective-repeat ARQ for
  directed chat, auto-ACK only for directed traffic addressed to you,
  broadcast fire-and-forget.
- **`FerriteLink.java` / `FerriteClient.java`** — pure-Java codec and
  session client for the Ferrite link protocol v1 (COBS + CRC-16
  framing, HELLO/AUTH, CMD/MORE terminal, SUBSCRIBE/LOG_READ event log)
  used by Monkey Talkie Bluetooth mode.
- **App** (`MainActivity`, `AudioEngine`, `AudioScopeView`,
  `BtManager`, `PskReporter`, `SendLocation`, `Distance`) — MeshCore-style
  UX in DX Jungle colours, acoustic coupling, scope, PSK Reporter,
  grid/GPS location and distance/bearing.

## Status & honest limits

JL1 Chat is a working test build, not a finished product:

- **Acoustic coupling is the hard part.** Speaker/mic quality, distance,
  FM limiters and squelch decide what works in practice. Robust speed and
  moderate levels give the best results; on-air testing with real radios
  is exactly what this release is for.
- **Messages are in-memory only** and there is no background service: the
  app must stay open to receive. Settings do persist.
- **Monkey Talkie Bluetooth mode is experimental** — connecting and
  receiving JL1 from the radio decoder are confirmed on hardware
  (2026-12-24), but sending still needs the proposed firmware `jl1`
  terminal command
  ([docs/BT-COMPANION.md](docs/BT-COMPANION.md)).
- Directed chat runs without a CONNECT handshake (incoming CONNECT is
  answered for Studio compatibility).
- JL1 is experimental. Frequencies mentioned here are starting points,
  not allocations or permissions: listen first, and transmit only where
  your licence and local rules allow.

## Roadmap

1. On-air feedback from testers: acoustic levels, radio models, what
   breaks.
2. Firmware `jl1` terminal command so Monkey Talkie mode can also send
   (app side is ready — [docs/BT-COMPANION.md](docs/BT-COMPANION.md)),
   then hardware testing of sending over Bluetooth.
3. Persistent message history / background receive, if testers want it.
4. Jungle BBS gateway over radio (concept stage; protocol types are
   already reserved) — after the current version is proven on air.

## The JL1 family

- **[DX Jungle](https://dxjungle.nl)** — home of the project, radio/DX
  tools and JungleLink Studio (web JL1 client).
- **[JungleLink-JL1](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1)**
  — the JL1 protocol, documented for other developers.
- **[Monkey Talkie 950 Pro](https://github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro)**
  — handheld firmware (Ferrite-based) with the JL1 background decoder,
  P2000 FLEX and more; JL1 Edition v1.0.11 is live in its web flash tool.
- **JL1 Chat** (this repo) — the Android client.

## Contributing

Issues and pull requests are welcome — see
[CONTRIBUTING.md](CONTRIBUTING.md). Field reports (radio model, distance,
levels, speed, what decoded and what didn't) are gold.

## Credits & licence

**JL1 Chat is developed by [DX Jungle](https://dxjungle.nl) — Dev-Monkey.**
The JungleLink JL1 protocol, JungleLink Studio, the Monkey Talkie JL1
Edition firmware and this app all come from the DX Jungle project;
[dxjungle.nl](https://dxjungle.nl) is its home.

Code in this repository is licensed under
[GPL-3.0-or-later](LICENSE), with the attribution term in
[NOTICE](NOTICE): you may use, study, share and modify the code under the
GPL, but the DX Jungle credits and a clear backlink to
**https://dxjungle.nl** must stay in place — in the README and
documentation of derived works, and in the app/UI credits of derived
apps. The DX Jungle name, logo and ape artwork are project branding, not
yours to rebrand as your own. Original documentation and graphics are
licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/):
credit **DX Jungle (dxjungle.nl)** and Dev-Monkey, link to the licence,
and indicate changes.

*Keep things Monkey Proof.* 🦍🍌
