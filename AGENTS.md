# AGENTS.md — guidance for AI-assisted work on JL1 Chat (Android)

## Origin and attribution (do not remove or weaken)

JungleLink (JL1)
Created and originally developed in 2026 by PD1TWO (Dev-Monkey), founder of DX Jungle, the Netherlands.
https://dxjungle.nl

- Preserve the origin statement above, the GPL-3.0-or-later licence, the
  GPLv3 section 7(b) attribution term and the DX Jungle backlink in
  [NOTICE](NOTICE), the README credits, and the in-app Credits/About
  text ("Powered by JungleLink JL1 — DX Jungle / https://dxjungle.nl").
- Claim authorship only of JL1 and DX Jungle's own developments. Respect
  all third-party copyrights.
- `PD1TWO` is used **only** for authorship/origin statements. Never use
  it in technical examples, tests, screenshots or sample traffic — use
  fictitious callsigns such as `PD1ABC` and `PD1XYZ` there.

## Project facts

- JL1 Chat is the Android client for JungleLink JL1. Protocol spec:
  https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1 — wire
  compatibility with JungleLink Studio and the Monkey Talkie firmware is
  the contract; do not change the wire protocol incompatibly.
- Plain Java (no Kotlin), single-module app under
  `app/src/main/java/nl/dxjungle/jl1/`. UI is built programmatically in
  `MainActivity.java` (no layout XML for screens). Modem/protocol are
  pure-Java ports of the Studio JS (`Jl1Modem.java`, `Jl1Protocol.java`,
  `Jl1Crypto.java`, `Jl1Ext.java`) — keep them bit-compatible.
- Build: `scripts/build-apk.sh` (see README/CONTRIBUTING for toolchain).
  JVM tests live in `tests/`; run them before proposing changes.
- Distribution is via the GitHub releases / download page, not Google
  Play. Do not add Play-specific metadata or a public developer contact.

## Behavioural invariants

- **Monkey Talkie (Bluetooth) mode: the radio is the station.** Identity,
  grid/GPS and the encryption key stay in the radio; the app is screen
  and keyboard only. Do not add callsign/grid/GPS settings to the app for
  BT mode, and do not move identity logic into the app. An ACK is a green
  check on the message, not a separate chat bubble.
- Audio mode: raw microphone (echo cancellation / noise suppression / AGC
  off); manual grid wins over phone position; GPS coordinates go out
  only with beacons, ordinary messages carry grid only.
- Station identity includes SSID (`CALL-7` handheld vs bare call = home
  station): they are different stations — never merge them in heard
  lists, chats or dedupe. The JL1 SSID is independent of any APRS setting.
- A relayed message is shown as a repeat mark on the original, never as
  a separate bubble; the originator is plotted, not the repeater.
- Payload encryption (ENC) is off by default, encrypts only the message
  words (callsign/grid prefix stays readable), and keeps its legal
  warning. Do not weaken this.
- BBS tab exists only in Bluetooth mode as a client of the public
  offgrid room via radio; do not add an internet dependency to the radio
  path.

## Working agreements

- Small, reviewable commits on separate branches; no history rewrites.
- English for code, docs and commit messages in this repo (download page
  is bilingual EN/NL).
- Fictitious callsigns in all examples/tests/screenshots.
- Do not commit signing keystores, credentials or private infrastructure
  details.
