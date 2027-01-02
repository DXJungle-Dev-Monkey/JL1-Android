<p align="center">
  <img src="docs/assets/aap.jpg" alt="DX Jungle ape — JL1 Chat" width="520">
</p>

<h1 align="center">JL1 Chat for Android</h1>

<p align="center">
  <strong>JungleLink JL1 radio chat from your phone</strong><br>
  by <a href="https://dxjungle.nl"><strong>DX Jungle — dxjungle.nl</strong></a> · Dev-Monkey
</p>

<p align="center">
  <a href="https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases/latest/download/JL1Chat-v0.2.57.apk"><strong>⬇ Download JL1 Chat v0.2.57 (Android APK)</strong></a>
  ·
  <a href="https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=en">Download page &amp; install guide (English)</a>
  ·
  <a href="https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=nl">Downloadpagina &amp; installatie-uitleg (Nederlands)</a>
  ·
  <a href="https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases">All releases</a>
</p>

<p align="center">
  Android 7.0+ · 1.7 MB · no account, no server — your phone talks to the radio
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

> **Origin**
>
> **JungleLink (JL1)**
> **Created and originally developed in 2026 by PD1TWO (Dev-Monkey), founder of DX Jungle, the Netherlands.**
> **https://dxjungle.nl**
>
> JL1 Chat and the JungleLink JL1 protocol are developed by
> **[DX Jungle](https://dxjungle.nl)** (Dev-Monkey). dxjungle.nl is the
> home of the project — try JungleLink Studio there, follow development,
> and join the operators testing JL1 on air. *Keep things Monkey Proof.* 🍌
> See [AUTHORS.md](AUTHORS.md) and [HISTORY.md](HISTORY.md).

## Download & install

- **Direct APK:** [JL1Chat-v0.2.57.apk](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases/latest/download/JL1Chat-v0.2.57.apk)
- **Step-by-step install page (English / Nederlands, for testers):**
  [dxjungle-dev-monkey.github.io/JL1-Android](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=en)
  ([Dutch version](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=nl))
  — also in this repo as [docs/INSTALL-EN.md](docs/INSTALL-EN.md) and
  [docs/INSTALL.md](docs/INSTALL.md).

No developer mode is needed: download the APK, allow your browser (or the
Files app) to install unknown apps when Android asks, and open it.
SHA-256 of the v0.2.57 release APK:

```
0f2fd907b999d2a385f43e44ef2417b3c9c209c9a8f820ec19722a08a2cb9b29
```

> **Recommended: also flash firmware v1.0.21.** v0.2.41 pairs
> with Monkey Talkie JL1 Chat Edition firmware **v1.0.21**.
> Flash it with the
> [web flash tool](https://dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro/).
> The new band-scope waterfall also works on firmware v1.0.20,
> and on firmware without the scope its entry stays hidden;
> read-state sync needs v1.0.20+. ⚠ While the waterfall runs,
> JL1 receive and automatic transmit (ACK/repeat) pause on the
> radio — sending a chat stops the waterfall first.

## Screenshots

<p align="center">
  <img src="docs/assets/splash.jpg" alt="JL1 Chat startup screen with the DX Jungle ape" width="240">
  &nbsp;&nbsp;
  <img src="docs/assets/scope.jpg" alt="JL1 Chat audio scope receiving a CQ" width="240">
</p>

Startup screen (ape, DX in bright green, JUNGLE in white) and the live
audio scope receiving a CQ.

## Features (v0.2.41)

- **📜 Reading back stays put + 📻 band-scope waterfall +
  🍌 Bananas (new in v0.2.41)** — scrolling back in a chat no
  longer jumps to the last message on incoming traffic or
  reconnect catch-up; the chat follows only when you are at
  the bottom, just sent a message, or (re)opened the chat,
  otherwise a "↓ N new messages" pill counts what landed
  below. Monkey Talkie mode gains a "📻 Waterfall — radio
  band scope" entry (probe-gated, also on firmware v1.0.20;
  ⚠ JL1 receive/auto-TX pause on the radio while it runs,
  sending a chat stops it first). The 🍌 Bananas tab shows a
  banana.
- **👀 Read-state sync with the radio (firmware v1.0.20+)** — seen means really seen: a message only counts
  as read once you actually see it in the open chat in the
  app (Bluetooth delivery alone never marks it read); then
  the app tells the Monkey Talkie and its red unread lamp
  goes out. The other way round, reading in the radio's
  event log clears the app badge. Messages missed while
  disconnected are caught up on reconnect (paged, oldest
  first), and read state survives restarts of both app and
  radio. On older firmware nothing is sent and read state
  stays local, exactly as v0.2.39.
- **🐒 New DX Jungle look + monkey avatars (new)** — jungle
  banner header, dark status strip with real state only,
  light cream chat surface, yellow accents, and group-chat
  message rows: a monkey avatar, the sender identity in
  colour + time, and the text underneath, so in Channel you
  always see who sent what. 40 bundled DX Jungle monkey
  heads, fully offline: a new sender gets a random monkey
  (unused ones first), fixed for that full identity
  including SSID and kept across restarts — nothing about
  avatars goes over the radio. Stations uses the same cream
  colours; Quick Send lives under the composer's **+**.
- **✂️ Long messages split and keep flowing (new)** — the
  composer turns red over the byte limit and Send splits
  the text into sequential parts that each fit, sent
  strictly in order and automatically while the radio is
  merely busy (busy parking, airtime pacing, no manual
  Resend in between). A genuinely not-sent message gets a
  **Resend** action on the message itself, and the app
  auto-reconnects to the remembered Monkey Talkie.
- **📍 Station Ping + analogue VU bars (new)** — long-press
  a station for Ping with PONG round-trip feedback (audio
  mode; the Monkey Talkie Bluetooth link has no ping
  operation, so there the popup says so). In audio mode the
  status strip shows RX and TX VU bars (green / yellow /
  red TOO LOUD at clipping); tap the strip for the full
  scope+waterfall overlay, tap beside it to close.
  Relay/RP dedupe was hardened too: your own message
  repeated by a repeater merges into the original row
  with ↻ instead of duplicating.

- **📻 BBS via Monkey Talkie + 🌐 BBS via internet** — the BBS
  tab exists only in Monkey Talkie (Bluetooth) mode and has
  two clearly separate clients. Via radio you visit the
  public JungleBBS room through a gateway station (a member's
  JungleLink Studio + radio at the home station):
  `login@19XX01` gateway field (fictional example), Connect
  via Monkey Talkie, terminal with state line
  (disconnected/connecting/connected/waiting/timeout),
  LIST/READ/POST/MORE/BYE, public only (ENC must be off, no
  private mail) and **offgrid: no internet login, grant or
  pairing needed** — Connect goes straight over the air, the
  room sees your `CALL-7` station (claim-only identity) and
  you can leave a message with `POST <text>`. The old
  one-use HTTPS grant route remains as an explicit legacy
  checkbox, off by default. Gateway support for the public
  room is still rolling out — a gateway may not answer yet.
  Via internet is the full JungleBBS client: log in with your
  DX Jungle account and use the terminal (bulletins, mail,
  who is on, files, games) plus the Signal Reporter view.
  Details (EN+NL): [docs/BBS-CLIENT.md](docs/BBS-CLIENT.md).
- **↻ Relay/RP repeats (new)** — a message repeated by a
  repeater (multihop ext-trailer headers, or legacy
  `RP -- PD1XYZ-7: text`) no longer duplicates in Chats: the
  existing/own bubble gains ↻ + count + via, hop/path detail
  behind the tap, no extra unread or sound. Repeated traffic
  is plotted on its **originator** (station list, chat,
  distance, PSK spot), never on the repeater; a repeater
  with its own HELLO beacon is a station in its own right.
- **Station identity with own JL1-SSID (new)** — `CALL-7`
  is the handheld, the bare call is SSID 0 (SSID 0–15,
  numbering borrowed from APRS but fully independent of
  the APRS setting):
  home and handheld are separate stations/chats, no
  duplicate calls, while messages to the bare call still
  reach the handheld and ACKs match across the bare/SSID
  pair. Audio-mode Settings accepts `CALL-SSID`; PSK
  Reporter always gets the bare callsign. Details:
  [docs/BT-COMPANION.md](docs/BT-COMPANION.md).
- **🔒 Encryption (new, hardware-verified)** — Settings →
  Encryption encrypts the words of chat/CQ/Quick Send with a
  passphrase both sides share (default OFF, with a prominent
  warning: encrypted traffic may not be allowed on
  amateur/PMR/CB bands in many countries — checking your local
  rules is your responsibility; callsign/grid stay readable).
  Audio mode uses the app key; Monkey Talkie mode keeps the key
  **in the radio**, set over Bluetooth from Settings, and the
  app never encrypts app-side there. See the Encryption
  section below.
- **😀 Emoji / UTF-8 (new)** — emoji and accented text send
  cleanly over Bluetooth and Audio (an emoji counts as 4 bytes
  of the radio's 64-byte composed budget; the radio screen
  shows '?' for emoji glyphs, chat bubbles show the real
  emoji). Quick Send templates are byte-aware (max 48 UTF-8
  bytes).
- **⚡ Quick Send under the composer + editable templates** —
  the composer's **+** button opens
  the 16 templates and sends the tapped one to the open chat
  (directed with ACK in a station chat, broadcast in
  Channel/All messages); it hides while typing so the composer
  keeps full width. Templates are editable in the Quick Send
  tab (✎, persisted, reset per slot or all).
- **Scrollable conversation chips (new)** — the All messages /
  Channel / heard-station chips scroll sideways at natural
  width instead of being squeezed on narrow screens.
- **Bad-frame auto-retry + send queue (new)** — Bluetooth
  multi-chunk writes are frame-atomic with slower pacing,
  bad-frame answers retry automatically slower (max 2), and
  sends queue (8 waiting, paced, duplicate taps coalesce,
  queued count in the header); a disconnect fails queued sends
  visibly instead of losing them.
- **Message history that survives a restart** — sent and
  received messages are stored on the phone and come back
  after an app restart: per chat and in All messages, with
  timestamps, ACK state (green check / gave up / failed),
  retransmission ×N count and unread flags, so the red badge
  is right after a restart too. Bounded at 1000 messages
  (300 per chat), oldest pruned first. Long-press a bubble →
  **Delete message** (with Undo), clear a whole chat, or
  clear everything in Settings → Message history — both ask
  for confirmation first.
- **ACK retries: max 3 attempts by default** — a directed
  message now sends at most 3 attempts (first send included;
  Settings → ACK retries picks 1–5) instead of 1 + 8 retries.
  The bubble shows "attempt x/N · waiting ACK · next try in
  … s", then a distinct gave-up state; tap the bubble for
  details and a manual **Send again**. A late ACK still turns
  a gave-up bubble into the green check. In Monkey Talkie
  (Bluetooth) mode the radio waits for the ACK itself, so the
  app never resends on a timer there — Send again stays a
  manual choice.
- **Waterfall / RX watchdog for old phones** — scope and
  decoder failures can no longer kill reception silently: a
  capture heartbeat + watchdog restarts dead RX with backoff
  and a visible status, repeated scope failures disable only
  the scope, the FFT/waterfall paces itself down on slow
  devices, and persisted settings are sanity-checked and
  repaired on startup. The audio debug panel shows capture
  health, watchdog restarts, error counts and the last error.
- **Robust signal guidance** — Robust (BPSK) does not need a
  louder signal than the other speeds; measured in JVM
  loopback it decodes from ~2 dB in-band SNR (Normal ~6–8 dB,
  Fast ~12 dB). What matters acoustically is level versus
  room/microphone noise (too soft) and clipping/FM-limiter
  distortion (too loud). The audio debug panel shows a
  plain-language readout (too soft / good / hot / clipping,
  English + Dutch) with the target peak window
  (-24..-6 dBFS while a signal is audible); the same guidance
  sits with the speed choice in Settings.

- **Identity in the radio (Monkey Talkie mode)** — the
  connection is called **Monkey Talkie** everywhere in the app.
  In that mode there is no app callsign, grid or send-location
  setting: Settings shows the radio's identity read-only
  (callsign, grid, send-location mode, position, from the
  extended JL1 STATUS answer; older firmware shows "identity
  unknown — update radio firmware"), and you change it on the
  radio — callsign MENU 0 8 6 1, send location MENU 0 4 7 7,
  fixed position MENU 0 6 9. Bluetooth sending carries plain
  user text only ("CQ", "HELLO", your typed message, a Quick
  Send template index); the radio composes the on-air text
  from its own identity. Audio-mode identity settings are
  kept untouched for the way back.
- **ACK is a green check, not a bubble** — a sent directed
  message shows "… waiting ACK", then a green ✓ on that same
  bubble when the ACK lands (Bluetooth and Audio, directed
  chat and All messages), or the refusal/failure reason on
  the bubble. An ACK never gets its own bubble, unread badge
  or sound; unknown/duplicate ACKs are console notes only.
  Tap the bubble for ACK status and time. In Audio mode an
  automatic ACK whose start is clipped by radio turnaround
  still decodes (second-preamble sync fallback), and a late
  ACK revives a "no ACK" bubble.
- **Manual PTT or VOX (Audio mode)** — Settings → Modem → PTT
  mode. Manual PTT (default) prompts per transmission; VOX
  plays the audio immediately with a lead-in tone (VOX delay
  0–1000 ms, default 300 ms) so the radio's VOX keys the
  transmitter — for messages, ACK replies, CQ/HELLO/beacon
  and Quick Send. ⚠ In VOX the radio transmits automatically;
  Stop on the dialog halts it. VOX never applies in Monkey
  Talkie (Bluetooth) mode.
- **Quick Send / CQ / HELLO / beacon over Bluetooth, with
  feedback** — after the hardware test where manual chat worked
  but those buttons looked dead: every send entry point now goes
  through one route (`SendRouter`) — binary JL1 sub-ops 1/2/3 in
  Monkey Talkie mode, acoustic in Audio mode — and every send
  shows queued/refusal feedback where you tapped (header status,
  toast off the Chats tab, chat bubble). Quick Send bubbles show
  the template only: the radio prepends its own callsign. New
  **beacon** toggle on the Stations tab: HELLO now, then every
  5 minutes; stops on toggle-off, disconnect or mode switch,
  never double-sends.
- **No scope panel in Bluetooth mode** — scope + waterfall are
  hidden in Monkey Talkie mode (no microphone capture at all);
  the space goes to chats/console. Audio mode keeps the panel.
- **Retransmission dedupe** — identical received messages
  (same sender/destination/text, or message id) within
  10 minutes show once with a "×N (retransmitted)" count; ACKs
  too, on both receive paths and in reconnect catch-up. Unread
  badge and sound count once.
- **Clean bubbles, details on tap** — bubbles show only the
  message (`CQ PD1XYZ JO22NC` → `CQ`, `PD1XYZ QRV VOICE
  JO22NC` → `QRV VOICE`; an ACK is the green ✓ on your sent
  bubble, never a bubble itself); callsign, grid, GPS,
  distance/bearing, time and ACK status sit behind a
  tap/long-press, with Reply to the directed chat. The
  callsign+grid stay in the protocol text for PSK Reporter
  and distance. All messages keeps a small sender header
  per group.
- **Tap a station = chat** — Stations list and station chips
  open the directed chat with the composer targeted and
  focused, ready to send; long-press a station for details.
- **Composer above the keyboard** — text field + Send move
  up above the on-screen keyboard (`adjustResize` + IME
  insets); no more dismissing the keyboard to press Send.

- **Binary JL1 sending over Bluetooth** — in Monkey Talkie mode,
  chat, CQ and Quick Send now go through the radio with the binary
  JL1 request (Ferrite link type `0x65`, HELLO caps bit 8), because
  production firmware has no terminal commands (LINE_CMDS is
  bench-only). The radio answers queued + message id or a refusal
  with its reason; the JL1 decoder status (state, frequency, heard
  count, last heard) shows in the console after connect and via
  the **JL1 status** button. Older firmware without the JL1 cap
  still receives, and sending asks you to update the Monkey Talkie
  firmware instead of failing obscurely. A HELLO that gets no
  answer at all is now retried too (max 4 attempts).
- **Bluetooth writes no longer garble frames** — connecting to the
  Monkey Talkie could fail with the radio answering every HELLO/CMD
  with a bad-frame reply (0x80) and the app timing out, even though
  receiving worked. The write path now prefers write-with-response,
  sends one chunk at a time (max 20 bytes, at most MTU-3) with a
  60 ms quiet gap that new writes cannot bypass, retries refused or
  failed chunks a bounded number of times, serialises MTU
  negotiation, service discovery and notification setup before the
  HELLO, and retries HELLO itself (max 4) when the radio answers
  bad-frame. The console says plainly what happened.

- **Chats + All messages** — a chronological **All messages** overview
  (every broadcast and directed message, received and sent, in Audio
  and Monkey Talkie mode) sits next to the broadcast channel and the
  directed chats per callsign. Bubbles show only the message;
  sender, time, SNR, grid/GPS, distance and ACK status are one
  tap away (with Reply), and All messages groups under a small
  sender header. A red unread dot with count appears on the Chats tab, the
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
  or CQ, toggle the 5-minute HELLO beacon; tap a station to chat
  with it right away (composer focused), long-press for details.
- **Quick Send** — the 16 JL1 templates (01 CQ CQ CQ … 16 BEER TIME),
  with a persistent favourite. Audio mode sends your callsign in front;
  Monkey Talkie mode sends the template index and the radio prepends
  its own callsign. The same templates as the Monkey Talkie firmware.
- **Audio scope + waterfall** — a professional FFT spectrum (about two
  thirds) with peak hold and a thin waveform strip, below it a smaller
  scrolling waterfall (about one third) of the same FFT in the Monkey
  Talkie CW-decoder heat
  colours (deep blue → teal → green → amber), plus a level meter.
  Visible in Audio mode for RX and TX audio (hidden in Monkey
  Talkie mode), so you can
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
  (📍 ≈114 km · SE), in the message details (tap a bubble) and in Stations. Measured from your
  saved manual grid when you set one, else from a fresh phone position;
  grid distances are rounded and honestly marked ≈.
- **Send location (Audio mode)** — Off (default) / Grid / Grid+GPS, like
  the Monkey Talkie (MENU 0 4 7 7): your Maidenhead grid is appended to
  CQ, Quick Send and messages (`CQ PD1XYZ JO22NC`), with coordinates
  after it in Grid+GPS mode. Location permission is only asked when you
  choose Grid or Grid+GPS. A saved manual grid always wins (clear it to
  use the phone position again); Settings always shows which source is
  in use. In Monkey Talkie mode the radio's own send-location setting
  (MENU 0 4 7 7) applies instead.
- **PSK Reporter** — opt-in (default off) reporting of heard JL1 stations
  to [pskreporter.info](https://pskreporter.info), mode JL1, like
  JungleLink Studio. Pick a preferred band from the dropdown in Settings (11 m 27.250 /
  10 m 29.600 / 70 cm 434.750); amateur and CB callsigns (19XX01) both
  work, with your grid (in Monkey Talkie mode: the radio identity and
  grid). Batched at most once per five minutes, as PSK Reporter asks.
- **Connection choice** — Settings → Connection: **Audio** (default,
  phone microphone/speaker) or **Monkey Talkie (Bluetooth)**
  (experimental). In Monkey Talkie mode there is no audio at all:
  the app talks to the radio over Bluetooth (the Ferrite link
  protocol, see docs), the identity lives in the radio, received
  JL1 comes from the radio's own decoder into Chats and All
  messages, and sending (chat, CQ, Quick Send) uses the binary JL1
  request — the radio queues it and answers with a message id or a
  refusal reason. Firmware without binary JL1 support still
  receives; update it to send (see
  [docs/BT-COMPANION.md](docs/BT-COMPANION.md)). While connected, a
  foreground service with a quiet notification keeps the link open
  when the phone screen goes to sleep (auto-reconnect with
  backoff, unread count on the notification, Disconnect action).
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
   audio through the phone speaker into the radio microphone. Or set
   **PTT mode: VOX** in Settings (radio VOX on): the app then plays
   immediately with a lead-in tone and the radio keys itself.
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
| Internet / network state | PSK Reporter reporting; JungleBBS client (BBS tab) | PSK Reporter only when switched on (default off); internet BBS only when you log in there; the radio public room needs no internet/login |

No analytics, no tracking. Messages and settings are stored on the
phone only (app-private storage). Network traffic only happens when
you switch it on: the opt-in PSK Reporter report (your callsign,
grid, and the stations you heard — that is what PSK Reporter is
for) and the JungleBBS client when you log in there (your DX Jungle
account on dxjungle.nl, or your own home server). The BBS
public room via radio is offgrid and uses no network at all.
Your location is only transmitted over the radio if you explicitly
choose Grid or Grid+GPS, and then it is part of the message text, visible
to everyone who hears it — like on the Monkey Talkie.

## JungleBBS client (BBS tab, Monkey Talkie mode only)

The **BBS tab** shows only in Monkey Talkie (Bluetooth) mode
and has two separate clients. **📻 BBS via Monkey Talkie
(gateway)** visits the public JungleBBS room over JL1 radio
through a gateway station (a member's updated JungleLink
Studio + radio at the home station): `login@19XX01-1`
gateway field (fictional example), Connect via Monkey
Talkie sends CONNECT straight over the radio —
**no internet login, grant or pairing needed** (offgrid
public room, `public1`; identity is the claimed `CALL-7`,
auth/pairing `auth1` reserved for later). LIST/READ/
`POST <text>`/MORE/BYE, public only, ENC must be off. The
pre-v0.2.26 one-use HTTPS grant route is still there as an
explicit legacy checkbox, off by default. Gateway
support is still rolling out, so a gateway may not answer
yet. Normative spec:
[JungleLink-JL1 PROTOCOL.md](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1/blob/main/PROTOCOL.md#jl5-public-room-protocol-public1). **🌐 BBS via internet** is the full
**JungleBBS** internet client on [dxjungle.nl](https://dxjungle.nl):
log in with your DX Jungle website account and use the BBS terminal
(bulletins, mail, who is on, files, games) from the phone, plus a
**Signal Reporter** view with the latest PSK Reporter spots. The
server address is configurable, so a home server you switch on
works too (plain `http://` on your LAN only after an explicit
warning). The password is memory-only unless you tick "remember",
in which case it is stored encrypted under an Android Keystore
key; logout clears it. Details (EN+NL):
[docs/BBS-CLIENT.md](docs/BBS-CLIENT.md).

## Encryption 🔒 (hardware-verified)

Settings → **Encryption** can encrypt the *words* of chat, CQ and
Quick Send messages (ChaCha20-Poly1305, key from a passphrase both
sides share). Default is **OFF**. The JL1 header and a readable
prefix (`PD1XYZ JO22NC `, `CQ PD1XYZ JO22NC `) stay in the clear, so
your callsign/identification — and grid, when Send location is on —
remain readable; HELLO/beacon stay plain. Without the matching key
a received message shows as **🔒 Encrypted message** (routing and
ACKs work as usual). Encrypted messages fit in one fragment
(payload ≤ 120 bytes), so the text is shorter than plain chat
(about 77 bytes with a callsign+grid prefix; emoji count as 4
bytes) — too-long messages are refused with an explanation, never
cut off.

Which key is used depends on the mode, and the app says so in
Settings: **Audio mode** encrypts in the app with the *app key*
(only the derived key is stored on the phone, never the
passphrase); **Monkey Talkie mode** keeps encryption and the key
*in the radio* — the app shows the radio ENC state, can set the
key in the radio over Bluetooth (with confirmation), and never
encrypts app-side there. The app key is not used in Monkey Talkie
mode.

> ⚠ **WARNING:** Encrypted traffic may not be allowed on amateur,
> PMR or CB bands in many countries. It is your responsibility to
> check your local rules before switching this on. Your
> callsign/identification stays readable (header + prefix), both
> sides need the same key, and a lost key means the messages stay
> unreadable.

> ⚠ **Re-set old keys on both sides:** the key derivation is now
> PBKDF2-HMAC-SHA256 with **8192 rounds** (salt
> `JL1 payload encryption v1`), aligned with the fixed Monkey
> Talkie firmware, which derives in chunks and reports progress
> ("setting key… %") while the app polls the radio status. A key
> set with an older build/firmware (50000 rounds) no longer
> matches, even with the same passphrase — re-set the same
> passphrase on **both** sides (app key and/or radio key) before
> using encryption.

### Versleuteling 🔒 (op hardware geverifieerd)

Settings → **Encryption** kan de *woorden* van chat-, CQ- en
Quick Send-berichten versleutelen (ChaCha20-Poly1305, sleutel uit
een passphrase die beide kanten delen). Standaard **UIT**. De
JL1-header en een leesbare prefix (`PD1XYZ JO22NC `,
`CQ PD1XYZ JO22NC `) blijven leesbaar, dus je
callsign/identificatie — en grid, als Send location aan staat —
blijven zichtbaar; HELLO/beacon blijven onversleuteld. Zonder de
juiste sleutel zie je **🔒 Encrypted message** (routering en ACKs
werken zoals altijd). Versleutelde berichten passen in één
fragment (payload ≤ 120 bytes), dus de tekst is korter dan gewone
chat (ongeveer 77 bytes met callsign+grid-prefix; emoji tellen
als 4 bytes) — te lange berichten worden geweigerd met uitleg,
nooit afgekapt.

Welke sleutel wordt gebruikt hangt af van de modus, en de app zegt
dat in Settings: **Audio-modus** versleutelt in de app met de
*app-sleutel* (alleen de afgeleide sleutel wordt op de telefoon
bewaard, nooit de passphrase); **Monkey Talkie-modus** houdt
versleuteling en sleutel *in de porto* — de app toont de
ENC-status van de porto, kan de sleutel via Bluetooth in de porto
zetten (met bevestiging), en versleutelt daar nooit zelf. De
app-sleutel wordt in Monkey Talkie-modus niet gebruikt.

> ⚠ **WAARSCHUWING:** Versleuteld verkeer is op amateur-, PMR- of
> CB-banden in veel landen mogelijk niet toegestaan. Het is jouw
> verantwoordelijkheid om de lokale regels te controleren voordat
> je dit aanzet. Je callsign/identificatie blijft leesbaar
> (header + prefix), beide kanten hebben dezelfde sleutel nodig,
> en een verloren sleutel betekent dat de berichten onleesbaar
> blijven.

> ⚠ **Zet oude sleutels opnieuw aan beide kanten:** de
> sleutelafleiding is nu PBKDF2-HMAC-SHA256 met **8192 rondes**
> (salt `JL1 payload encryption v1`), gelijk aan de herstelde
> Monkey Talkie-firmware, die in stukjes afleidt en voortgang
> meldt ("setting key… %") terwijl de app de portostatus
> opvraagt. Een sleutel die met een oudere build/firmware is
> gezet (50000 rondes) past niet meer, ook niet met dezelfde
> passphrase — zet dezelfde passphrase opnieuw aan **beide**
> kanten (app-sleutel en/of porto-sleutel) voordat je
> versleuteling gebruikt.

## Bluetooth — Monkey Talkie mode (experimental)

Settings → Connection → **Monkey Talkie (Bluetooth)** switches the app
from audio to the radio itself. The RT-950 Pro BLE module (`ff31`
control, `ff32`/`ffe1` data, MTU 512) is a transparent UART bridge, and
the app speaks the real **Ferrite link protocol v1** over it: HELLO,
PIN AUTH when the radio's PIN lock is on, SUBSCRIBE to event-log
pushes, LOG_READ seeding/polling, the binary JL1 request for
sending, and CMD terminal commands (bench firmware builds) with a
console in Settings. JL1 messages the radio decoded (event-log source
JL1) appear in Chats and All messages with sender and text; no
microphone or speaker is used. Connecting and receiving were
confirmed on real hardware on 2026-12-24.

Sending uses the binary JL1 request (type `0x65`, HELLO caps
bit 8): directed chat, CQ and Quick Send templates are queued by
the radio, which answers with a message id or a refusal reason
shown in the chat status and console — never a faked success.
Production firmware has no terminal commands (LINE_CMDS is
bench-only), which is exactly why sending is binary. Older
firmware without caps bit 8 still receives; the app then says
"Update Monkey Talkie firmware to send via Bluetooth". Details:
[docs/BT-COMPANION.md](docs/BT-COMPANION.md). Audio mode stays the
default.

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
target SDK 34, version 0.2.41 (versionCode 48).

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
  app/src/main/java/nl/dxjungle/jl1/ReconnectBackoff.java \
  app/src/main/java/nl/dxjungle/jl1/ChatRouting.java \
  app/src/main/java/nl/dxjungle/jl1/GattWriteQueue.java \
  app/src/main/java/nl/dxjungle/jl1/SendRouter.java \
  app/src/main/java/nl/dxjungle/jl1/BeaconController.java \
  app/src/main/java/nl/dxjungle/jl1/MessageDedupe.java \
  app/src/main/java/nl/dxjungle/jl1/MessageDisplay.java \
  app/src/main/java/nl/dxjungle/jl1/StationTap.java \
  app/src/main/java/nl/dxjungle/jl1/KeyboardInsets.java \
  app/src/main/java/nl/dxjungle/jl1/AckTracker.java \
  app/src/main/java/nl/dxjungle/jl1/AckRetry.java \
  app/src/main/java/nl/dxjungle/jl1/AudioWatchdog.java \
  app/src/main/java/nl/dxjungle/jl1/PrefsSanity.java \
  app/src/main/java/nl/dxjungle/jl1/PttSettings.java \
  app/src/main/java/nl/dxjungle/jl1/MessageHistory.java \
  app/src/main/java/nl/dxjungle/jl1/QuickTemplates.java \
  app/src/main/java/nl/dxjungle/jl1/Jl1Crypto.java \
  app/src/main/java/nl/dxjungle/jl1/BbsClient.java \
  app/src/main/java/nl/dxjungle/jl1/BbsRadio.java \
  app/src/main/java/nl/dxjungle/jl1/RpRepeat.java \
  app/src/main/java/nl/dxjungle/jl1/ReadSync.java tests/Jl1Test.java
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
  framing, HELLO/AUTH, binary JL1 send/CQ/quick/status, CMD/MORE
  terminal for bench builds, SUBSCRIBE/LOG_READ event log)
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
- **Message history persists** on the phone (see Features), but there
  is no background receive service in Audio mode: the app must stay
  open to receive acoustically. Settings persist too.
- **Monkey Talkie Bluetooth mode is experimental** — connecting and
  receiving JL1 from the radio decoder and manual binary JL1
  chat sending are confirmed on hardware (2026-12-24, firmware
  with HELLO caps bit 8); Quick Send/CQ/beacon feedback, scope
  hiding, dedupe, clean bubbles, station tap, the
  composer-above-keyboard fix (v0.2.14) and identity-in-the-radio
  with the ACK check (v0.2.15, needs the matching firmware)
  await their hardware round
  ([docs/BT-COMPANION.md](docs/BT-COMPANION.md)).
- Directed chat runs without a CONNECT handshake (incoming CONNECT is
  answered for Studio compatibility).
- JL1 is experimental. Frequencies mentioned here are starting points,
  not allocations or permissions: listen first, and transmit only where
  your licence and local rules allow.

## Roadmap

1. On-air feedback from testers: acoustic levels, radio models, what
   breaks.
2. Hardware testing of binary JL1 sending over Bluetooth against
   firmware with HELLO caps bit 8
   ([docs/BT-COMPANION.md](docs/BT-COMPANION.md)).
3. Background receive in Audio mode, if testers want it.
4. Native public JungleBBS client/gateway — Studio staging now has the first
   public-room adapter; this Android release still needs account/session and
   B/C/D transport integration. See the [implementation handoff](docs/STUDIO-ANDROID-HANDOFF.md).

## Next build: Studio BBS and VOX alignment

Use [the Android build handoff](docs/STUDIO-ANDROID-HANDOFF.md), [public BBS contract](docs/PUBLIC-BBS-V1.md), [VOX sample algorithm](docs/VOX-LEAD-V1.md) and [public fixtures](docs/fixtures/studio-handoff-v1.json). This branch adds documentation/reference data only: it does not add native BBS, replace the current APK or change Manual/VOX/Bluetooth behaviour. The current Android lead is a fixed 1000 Hz tone; the Studio-compatible sweep and expanded delay range are implementation work.

Run `python3 tools/validate_studio_handoff.py` and `node tools/validate_studio_handoff.mjs` offline before the existing JVM/APK tests. Radio/account interoperability still needs its own tests.

## The JL1 family

- **[DX Jungle](https://dxjungle.nl)** — home of the project, radio/DX
  tools and JungleLink Studio (web JL1 client).
- **[JungleLink-JL1](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1)**
  — the JL1 protocol, documented for other developers.
- **[Monkey Talkie 950 Pro](https://github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro)**
  — handheld firmware (Ferrite-based) with the JL1 background decoder,
  P2000 FLEX and more; JL1 Chat Edition v1.0.21 is the matching firmware for this app release, in its web flash tool: https://dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro/
- **JL1 Chat** (this repo) — the Android client.

## Contributing

Issues and pull requests are welcome — see
[CONTRIBUTING.md](CONTRIBUTING.md). Field reports (radio model, distance,
levels, speed, what decoded and what didn't) are gold.

## Credits & licence

**JungleLink (JL1)**
**Created and originally developed in 2026 by PD1TWO (Dev-Monkey), founder of DX Jungle, the Netherlands.**
**https://dxjungle.nl**

**JL1 Chat is developed by [DX Jungle](https://dxjungle.nl) — Dev-Monkey.**
See [AUTHORS.md](AUTHORS.md) for authorship and [HISTORY.md](HISTORY.md)
for the project history.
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
