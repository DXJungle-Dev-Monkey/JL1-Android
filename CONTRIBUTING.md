# Contributing to JL1 Chat

JL1 Chat is part of the JungleLink JL1 project by
[DX Jungle](https://dxjungle.nl) (Dev-Monkey). Contributions are welcome —
code, documentation and, just as valuable, **field reports** from real
radios.

## Field reports (gold)

Acoustic coupling lives or dies by details. A useful report mentions:
phone model, radio model, frequency/mode, distance phone↔radio, radio
volume, squelch open or closed, app speed (Robust/Normal/Fast), TX level,
and what decoded or failed. Screenshots of the audio scope help a lot.

## Code

- Plain Java, no Gradle: build with `scripts/build-apk.sh`
  (JDK 17 + Android SDK 34), test with the JVM test command in the
  [README](README.md#build-from-source). Both must stay green.
- The modem (`Jl1Modem.java`) and protocol (`Jl1Protocol.java`) are
  bit-compatible with JungleLink Studio and the Monkey Talkie firmware.
  Changes there need matching changes (or a very good reason) in the
  other implementations — open an issue first. The protocol itself is
  documented in
  [JungleLink-JL1](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1).
- Keep the DX Jungle identity: jungle green / banana, the ape, DX in
  bright green and JUNGLE in white, and the DXJungle.nl credits prominent
  (see [NOTICE](NOTICE)).
- Never commit keystores, APKs or build output — `.gitignore` covers
  them; release signing stays with the maintainer.

## Licence

By contributing you agree that your contribution is licensed under
GPL-3.0-or-later with the attribution term in [NOTICE](NOTICE), the same
terms as the rest of the project.

*Keep things Monkey Proof.* 🍌
