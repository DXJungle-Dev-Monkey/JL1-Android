# History

## Origin

JungleLink (JL1)
Created and originally developed in 2026 by PD1TWO (Dev-Monkey), founder of DX Jungle, the Netherlands.
https://dxjungle.nl

JungleLink (JL1) is a digital radio messaging protocol that carries
short text messages as audio packets over ordinary FM and SSB radio.
Its home is [DX Jungle](https://dxjungle.nl), where JungleLink Studio
runs. The public protocol specification lives in the
[JungleLink-JL1](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1)
repository, and the standalone C modem library is
[libjl1](https://github.com/DXJungle-Dev-Monkey/libjl1).

## JL1 Chat for Android

JL1 Chat is the Android client for JL1: a chat-style app that couples
acoustically to any handheld radio (phone microphone/speaker) and also
works as a Bluetooth companion to the Monkey Talkie 950 Pro, where the
station identity stays in the radio. Its modem and protocol are a
bit-compatible Java port of the JungleLink Studio web implementation.

Milestones recorded in [CHANGELOG.md](CHANGELOG.md):

- **2026-12-21** — v0.1.0, first build: MeshCore-style UX in DX Jungle
  colours, bit-compatible with JungleLink Studio and the Monkey Talkie
  JL1 decoder (49 JVM tests green).
- **2026-12-23** — v0.2.0/v0.2.1: DX Jungle identity (ape launcher icon,
  startup screen, credits), audio scope, PSK Reporter; the repository
  went public under GPL-3.0-or-later with the attribution/backlink term
  in [NOTICE](NOTICE), with a bilingual download page.
- **2026-12-25** — v0.2.24 public release.
- **2026-12-29** — v0.2.40: read-sync with the Monkey Talkie firmware
  (together with JL1 Chat Edition firmware v1.0.20).

Dates and details above are taken from this repository's own changelog;
see [CHANGELOG.md](CHANGELOG.md) for the full record.
