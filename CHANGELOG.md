# Changelog — JL1 Chat (Android)

All notable changes to JL1 Chat, the Android client for JungleLink JL1
by [DX Jungle](https://dxjungle.nl) (Dev-Monkey).

## v0.2.2 — 2026-12-23

- **Distance & bearing on received messages** — a message carrying a grid
  or GPS coordinates now shows how far that station is from you, with
  bearing (📍 ≈114 km · SE), in the chat and in Stations. Measured from
  the phone position when Send location has a fix, else from the manual
  grid; grid distances are rounded and marked ≈.
- **Startup screen** — the ape sits in its square picture over a
  full-screen blurred, jungle-green-tinted backdrop of the same ape,
  with the DX Jungle wordmark (DX bright green, JUNGLE white) and
  DXJungle.nl credits.
- 117 JVM tests green.

## v0.2.1 — 2026-12-23

- **NOCALL default** — a fresh install starts as `NOCALL` instead of a
  preset callsign; set your own in Settings. PSK Reporter stays blocked
  while the callsign is NOCALL.
- **Send location** — Off (default) / Grid / Grid+GPS, like the Monkey
  Talkie (MENU 0 4 7 7): the phone position's Maidenhead grid is appended
  to CQ, Quick Send and messages (`CQ PD1TWO JO22NC`), with coordinates
  after it in Grid+GPS mode. Location permission is only asked when Grid
  or Grid+GPS is chosen; the manual grid is the fallback.
- 92 JVM tests green.

## v0.2.0 — 2026-12-23

- **DX Jungle identity** — the ape (DX JUNGLE cap, sunglasses, thumbs up)
  is the launcher icon, startup screen and header logo; DX in bright
  green, JUNGLE in white; credits to DXJungle.nl prominent on the
  startup screen, in the header and in Settings.
- **Audio scope** — professional FFT spectrum with peak hold, waveform
  strip and level meter, always visible for RX (green) and TX (amber)
  audio. Fed from the existing capture/playback paths; never opens the
  microphone itself.
- **Pure audio tool** — frequency removed from the main UI; Settings only
  hints that 434.750 FM is what most JL1 stations use.
- **PSK Reporter** — opt-in (default off) reporting of heard JL1 stations
  to pskreporter.info, mode JL1, with preferred band in Settings
  (11 m 27.250 / 10 m 29.600 / 70 cm 434.750). Amateur and CB callsigns
  both work. Batched at most once per five minutes.
- 73 JVM tests green.

## v0.1.0 — 2026-12-21

First build. MeshCore-style UX in DX Jungle colours (jungle green /
banana yellow), bit-compatible with JungleLink Studio and the Monkey
Talkie JL1 decoder:

- **Chats** — broadcast channel (434.750) plus directed chats per
  callsign, bubbles with sender, time, SNR and ACK status; traffic for
  other stations stays visible in the channel.
- **Stations** — heard stations with time/SNR, HELLO and CQ buttons, tap
  to open a directed chat.
- **Quick Send** — the 16 JL1 templates (01 CQ CQ CQ … 16 BEER TIME)
  with your callsign in front and a persistent favourite.
- **Settings** — callsign, modem speed (Robust/Normal/Fast), TX audio
  level, acoustic RX on/off.
- **Acoustic mode** — phone microphone/speaker next to any handheld
  radio; echo cancellation / noise suppression / AGC off, hold-PTT
  prompt for TX, RX muted during own TX.
- **Bluetooth explorer (experimental)** — BLE scan/connect/GATT listing
  and raw byte log for the Monkey Talkie module; the firmware has no JL1
  companion protocol over BLE yet (design in docs/BT-COMPANION.md).
- Modem/protocol are a line-for-line Java port of the web implementation;
  modulator output is sample-identical to the JS original at all three
  speeds. 49 JVM tests green.
