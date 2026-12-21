# DX Jungle JL1 Chat (Android)

A simple, MeshCore-style chat client for **JungleLink JL1**, the DX Jungle
radio data protocol — in DX Jungle colours (jungle green / banana yellow).
Same modem and protocol as the JungleLink Studio on dxjungle.nl and the
JL1 background decoder in the Monkey Talkie 950 Pro firmware, so the app,
the web tool and the radio all speak the same language on 434.750 MHz FM.

## What it does (v0.1)

- **Chats** — broadcast channel (434.750) plus directed chats per callsign,
  chat bubbles with sender, time, SNR and ACK status
  (sent / ACK received / no ACK). Traffic addressed to other stations
  stays visible in the channel.
- **Stations** — heard stations with last-heard time and SNR; send HELLO
  or CQ; tap a station to open a directed chat.
- **Quick Send** — the 16 JL1 templates (01 CQ CQ CQ … 16 BEER TIME),
  sent with your callsign in front (`PD1TWO QRV VOICE`), with a favourite.
- **Settings** — callsign, modem speed (Robust/Normal/Fast), TX audio
  level, acoustic RX on/off, and the experimental Bluetooth explorer.

## Acoustic mode (the working path in v0.1)

The phone microphone and speaker couple to an old handheld radio:

1. Radio on **434.750 FM**, squelch open if possible, volume moderate.
2. Phone near the radio speaker: the app listens continuously and
   decodes JL1 (echo cancellation / noise suppression / AGC off).
3. To send, the app shows a "hold PTT" prompt, then plays the modulated
   audio through the phone speaker into the radio microphone.
4. Start with **Robust** speed and a modest TX level — FM limiters
   distort loud data audio.

Phone-to-phone (speaker to microphone, no radio) also works for testing.

## Bluetooth (experimental)

Settings contains a BLE explorer for the Monkey Talkie / RT-950 Pro BLE
module (GATT `ff31` control, `ff32`/`ffe1` data, MTU 512): scan, connect,
list services, log raw bytes. The Monkey/Ferrite firmware does not expose
a JL1 companion protocol over BLE yet; the planned protocol is designed in
[docs/BT-COMPANION.md](docs/BT-COMPANION.md). The stock programming
protocol is deliberately not implemented.

## Build

No Gradle needed:

```sh
scripts/build-apk.sh   # JDK 17 + Android SDK 34 in $ANDROID_HOME
```

Package `nl.dxjungle.jl1`, label "JL1 Chat", min Android 7 (API 24),
version 0.1.0. JVM tests for modem/protocol:

```sh
javac -d /tmp/jl1test app/src/main/java/nl/dxjungle/jl1/Jl1Modem.java \
  app/src/main/java/nl/dxjungle/jl1/Jl1Protocol.java tests/Jl1Test.java
java -cp /tmp/jl1test Jl1Test
```

## Docs

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — layers, modem, protocol
- [docs/BT-COMPANION.md](docs/BT-COMPANION.md) — planned BLE companion protocol

DX Jungle · JungleLink JL1 · 🦍🍌
