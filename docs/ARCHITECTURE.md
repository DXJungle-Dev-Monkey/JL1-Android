# Architecture

Three layers, mirroring the web JungleLink Studio and the Monkey Talkie
firmware so all three stay bit-compatible:

## 1. Modem — `Jl1Modem.java` (pure Java, no Android imports)

OFDM-like multi-carrier modem in a ~2 kHz audio passband:

- Sample rate 12 kHz, FFT 256 (46.875 Hz spacing), cyclic prefix 64
- 43 carriers, bins 11–53 (~516–2484 Hz), 8 pilots (every 6th carrier),
  35 data carriers per 26.7 ms symbol
- Speeds: Robust BPSK, Normal QPSK, Fast 16-QAM
- Rate-1/2 K=7 convolutional FEC (0o133/0o171), soft-decision Viterbi,
  block interleaving (35 columns), deterministic scrambling
- Schmidl-Cox preamble sync, CFO estimation/correction (Hilbert
  derotation), known second preamble symbol + per-symbol pilot channel
  estimation, robust BPSK header with CRC16
- `modulate(bytes, speed) -> float[]`, `demodulate(float[]) -> Result`,
  `StreamDecoder` for continuous RX

This is a line-for-line port of `junglelink-modem.mjs`; the firmware Rust
modem decodes the same waveform.

## 2. Protocol — `Jl1Protocol.java` (pure Java)

- Frame: magic `JL`, version/type, flags, session id, message id,
  fragment index/count, source/destination identity (`CALL` or
  `CALL@username`, `*` broadcast, `@GROUP`), payload, CRC32
- Types: HELLO, CONNECT, CONNECT_ACK, CHAT, CQ, ACK, BYE, PING, PONG
  (BBS types reserved, ignored)
- Chat fragmentation at 180 bytes, reassembly, dedupe
- ACK payload: acked msgId, received-fragment bitmap, receiver SNR,
  suggested speed
- `Session`: directed chat with selective-repeat ARQ (window, retries
  via `tick()`), broadcast fire-and-forget, auto-ACK only for directed
  traffic addressed to this station, all received chat reported to the
  UI including traffic for other stations (never ACKed)

## 3. App — `MainActivity.java`, `AudioEngine.java`, `BtManager.java`

- MeshCore-style UX (bottom bar Chats/Stations/Quick Send/Settings,
  conversation list, chat bubbles) in Monkey Talkie colours — the exact
  web-flasher design tokens (`#101810` background, `#15251B` panel,
  `#0E1A12` tile, `#36533D` line, `#80D94B`/`#9AF36B` green, `#E8BC60`
  amber accent, `#A5B7A5` muted)
- Acoustic coupling: `AudioRecord` 48 kHz → decimate to 12 kHz with
  echo/noise/AGC processing disabled; `AudioTrack` plays modulated TX
  after a hold-PTT prompt; RX muted during own TX
- BLE explorer (experimental): scan/connect/GATT service list/raw byte
  log for the RT-950 Pro module; see BT-COMPANION.md

## Next Studio-alignment build

The current app already supports Manual/VOX audio and Bluetooth binary sending. It still ignores BBS types. The [public BBS + VOX handoff](STUDIO-ANDROID-HANDOFF.md) defines the next implementation: a separate authenticated public BBS adapter (B/C/D), existing account-session integration, a phase-continuous VOX sweep and shared offline fixtures. These documents do not change the current APK/runtime. Keep normal chat and Bluetooth paths unchanged; complete the handoff acceptance checks before enabling BBS.

## Testing

`tests/Jl1Test.java` runs on the JVM: modem loopback at all speeds,
noise, CFO, noise-only rejection, frame roundtrip/CRC, fragmentation +
ACK between two in-memory sessions, broadcast vs directed semantics.
Acoustic and on-air behaviour still needs hardware testing.

## 4. BBS + encryption (v0.2.24, BBS-via-BT v0.2.25)

- `BbsClient.java` (pure Java) — JungleBBS internet client:
  website login, CSRF, terminal API, Signal Reporter, and the
  one-use grants + receipt verification for the radio client.
  `BbsSecretStore.java` keeps a remembered password encrypted
  under an Android Keystore key.
- `BbsRadio.java` (pure Java) — BBS via JL1 radio: visitor
  transport over JL1 types 0xB/0xC/0xD, directed, fragmented,
  window-1 stop-and-wait ARQ with dedupe; public room only,
  ENC blocks connecting. Since v0.2.25 the BBS tab is Monkey
  Talkie (Bluetooth) mode only and frames travel via sub-op 5
  / EVENT kind 9. `BbsLink.java` holds the role/transport
  abstraction (client today, gateway reserved) and the shared
  terminal state vocabulary. See docs/BBS-CLIENT.md.
- `Jl1Ext.java` / `RpRepeat.java` (pure Java, v0.2.25) —
  relay ext-trailer headers (flags 0x20/0x40, TLVs) with
  relay-copy dedup, and legacy `RP -- ORIGIN: text` parsing;
  both mark the existing bubble ↻ instead of duplicating it.
- `Jl1Crypto.java` (pure Java) — JL1 payload encryption:
  ChaCha20-Poly1305, PBKDF2-HMAC-SHA256 (8192 rounds) passphrase
  key, readable callsign/grid prefix. In Monkey Talkie mode the
  key lives in the radio (set over Bluetooth); Audio mode uses
  the app key.
- `QuickTemplates.java` — the 16 Quick Send templates, editable
  slots persisted on the phone, byte-aware (UTF-8) limits.

Credits: DX Jungle / Dev-Monkey — https://dxjungle.nl
