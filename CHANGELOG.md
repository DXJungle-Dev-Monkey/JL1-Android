# Changelog — JL1 Chat (Android)

All notable changes to JL1 Chat, the Android client for JungleLink JL1
by [DX Jungle](https://dxjungle.nl) (Dev-Monkey).

## v0.2.11 — 2026-12-24

Field reports the same morning: messages from a station that had
not been added by hand did not show in All messages and did not
land under that station's chat; plus a request for a sound when a
message is received.

- **Directed messages always group under the sender** — routing
  used to require DST to equal the app callsign exactly; a message
  addressed to the radio's callsign (or with an identity@grid
  suffix, or while the app still said NOCALL) landed only in
  Channel and the sender's chat never appeared. Now every received
  message goes to All messages, a directed message groups under
  the peer (chat + station auto-created, picker chip included),
  and traffic not addressed to the app callsign also stays visible
  in Channel with a "to DST" label. The Ferrite HELLO does not
  carry the radio's identity, so this generous rule is deliberate:
  no received message can silently disappear.
- **Log parsing hardened** — "SRC > DST: text" no longer requires
  SRC to match the record name byte-for-byte (case, @suffix,
  truncation, empty name), plain broadcast text containing " > "
  stays broadcast, and ACK log entries keep their SRC/DST and now
  also appear in All messages and the peer chat.
- **Sound on received message** — short notification sound for
  live received messages in Audio and Monkey Talkie mode, also
  with the screen off (foreground service). Settings toggle
  "Sound on received message", default on; silent/vibrate ringer
  mode and Do Not Disturb (total silence / alarms only) are
  respected, own messages and ACKs stay quiet, and a catch-up
  batch after reconnect beeps at most once.
- 231 JVM tests green (12 new: chat routing incl. directed-to-radio
  and NOCALL, robust JL1 log parsing).

## v0.2.10 — 2026-12-24

Regression fix + auto-connect, from a field report the same morning:
in v0.2.9, JL1 messages arrived on the radio (visible in Ferrite)
but no longer showed in the app.

- **SUBSCRIBE renew carried no RENEW flag** — the 8 s keepalive
  renew went out as a fresh subscription, so the radio reset its
  event-log cursor to the newest entry every 8 s and skipped
  messages not yet pushed. The renew now sets the firmware's
  RENEW flag (LINK-46) and the cursor stays put.
- **Reconnect seed skipped the gap** — on (re)connect the app
  seeded its log position to the radio's current top and threw
  away everything logged while disconnected. It now remembers the
  newest log entry it showed (persisted across app restarts) and
  catches up on the missed entries on reconnect, oldest first.
- **Stale Bluetooth callbacks could kill a healthy session** —
  Android can deliver a disconnect/services callback from a
  previous connection attempt after a reconnect already succeeded;
  acting on it cancelled the session timers and let the
  subscription lapse. Callbacks from a previous GATT object are
  now ignored. (A refused radio PIN is also no longer re-armed by
  reconnecting.)
- **Auto-connect on app start** — the last connected Monkey Talkie
  is remembered (name + address); starting the app in Monkey
  Talkie mode reconnects it automatically, foreground service
  included, with the status in Settings and on the notification.
  Disconnect is respected for that app session (next app start
  connects again); **Forget this Monkey Talkie** in Settings
  clears the remembered radio, and scanning/connecting another
  radio replaces it.
- A directed chat that did not exist yet now gets its picker chip
  immediately when its first message arrives.
- 219 JVM tests green (6 new: renew flag, live event after renew,
  gap catch-up on reconnect, dedupe after catch-up).

## v0.2.9 — 2026-12-24

- **Monkey Talkie link stays open with the screen off** — connecting
  in Monkey Talkie mode now starts a foreground service (type
  `connectedDevice`, started from your tap) with a quiet persistent
  notification (ape icon, "JL1 Chat — Monkey Talkie connected",
  status, unread count, tap opens the app, Disconnect action). The
  BLE connection and Ferrite session — including the 8 s SUBSCRIBE
  renew the radio needs before its 10 s push expiry — keep running
  while the phone screen is asleep; a partial wake lock is held
  only while connected (Doze would otherwise defer the renew and
  silently miss messages) and released on disconnect. Audio mode
  never starts the service.
- **Auto-reconnect with backoff** — if the link drops (radio off,
  out of range) the app reconnects by itself after 2 s, 5 s, 10 s,
  20 s, 30 s, then every 60 s, with the status in Settings and on
  the notification. Only a link that was once ready reconnects;
  manual disconnect (Settings or notification) stops everything,
  and a refused radio PIN is never retried automatically (only
  saving a PIN in Settings tries once — lockout protection).
- **Unread while asleep** — messages arriving with the screen off
  count as unread (red badge + quiet count on the notification, no
  sound) even if that chat was open when the screen went dark;
  opening the app/chat clears it.
- **Battery-optimisation helper** — Settings → Monkey Talkie
  explains the screen-off link, shows whether JL1 Chat is exempt
  from battery optimisation, and links to the system battery
  settings. Honest limit: aggressive OEM battery killers or
  force-stopping the app can still break the background link.
- 213 JVM tests green (17 new: reconnect backoff ladder/policy,
  PIN never auto-retried after reconnect).

## v0.2.8 — 2026-12-24

Hardware test (2026-12-24): Bluetooth connecting to the Monkey Talkie
works and two JL1 messages decoded by the radio arrived neatly in the
right chats — **Monkey Talkie receiving is confirmed on hardware**.
Sending still waits for the firmware `jl1` terminal command.

- **All messages overview** — next to the per-station chats there is
  now always a chronological **All messages** view with every message
  (broadcast + directed, received + sent, Audio and Bluetooth mode),
  sender > destination and time, so everything arriving is visible in
  one screen. Tapping a message jumps to its chat; composing there
  sends to the channel.
- **Unread badges** — a red dot with count on the Chats tab, on
  All messages and on the chat/channel itself when new messages arrive
  while you are looking elsewhere; it clears when you open that chat
  (opening All messages clears all). Own messages and old event-log
  seed entries never count.
- **Quieter Ferrite console** — known radio pushes (EVENT kinds such as
  STATE, AUDIO_DATA/AUDIO_RAW, STREAM answers) and late/duplicate
  answers to SUBSCRIBE renews / LOG_READ polls on the slow Bluetooth
  link are now handled silently instead of logging "unexpected frame
  type"; only truly unknown frame types appear, as a `debug:` line
  with the type in hex. Periodic renew/poll requests no longer pile up
  in the queue behind a slow link.
- 196 JVM tests green (9 new: unread-badge rules, known-push and
  late-answer handling, unknown-frame debug line).

## v0.2.7 — 2026-12-24

- **Connection choice: Audio / Monkey Talkie (Bluetooth)** — Settings
  now starts with a Connection dropdown. Audio (default) is the
  existing acoustic path. Monkey Talkie mode (experimental) turns the
  microphone/speaker off and speaks the real Ferrite link protocol v1
  to the radio over BLE: HELLO, PIN AUTH when the radio asks,
  SUBSCRIBE to event-log pushes plus LOG_READ seeding/polling, and a
  terminal console (CMD/MORE) with copyable output. JL1 messages the
  radio decoded appear in Chats with sender/text (directed traffic
  keeps its "SRC > DST" routing, long messages reassemble from log
  parts). Sending is wired to the proposed `jl1 send` / `jl1 cq`
  terminal command (docs/BT-COMPANION.md); current firmware does not
  have it yet, so refusals are shown honestly in chat status and
  console. Not yet proven on hardware.
- **Preferred band is a dropdown** — PSK Reporter band (11 m 27.250 /
  10 m 29.600 / 70 cm 434.750) is now a proper dropdown in Settings
  instead of chips; still persistent and applied immediately.
- **Smaller waterfall** — scope panel back from 216 dp to 150 dp:
  spectrum about two thirds, waterfall about one third, same
  CW-decoder colours, clipping alert and level meter unchanged.
- 187 JVM tests green (19 new for the Ferrite link codec/client,
  including firmware test vectors).

## v0.2.6 — 2026-12-24

- **Scope + waterfall** — the audio scope is now split in two: top half
  the FFT spectrum with peak hold and a thin waveform strip, bottom
  half a scrolling waterfall of the same FFT (newest row on top,
  frequency-aligned with the spectrum). Waterfall colours are the
  Monkey Talkie CW-decoder heat palette (deep blue → blue → teal →
  green → amber), so weak noise stays dark and strong JL1 tones light
  up. Level meter and the CLIPPING/HOT alert are unchanged. The scope
  panel is a bit taller (216 dp) to give both halves room.
- 168 JVM tests green (12 new for the waterfall palette).

## v0.2.5 — 2026-12-23

- **Manual grid fixed** — saving a manual grid appeared to do nothing:
  the phone position (including a stale last-known location) always
  overrode it. Now a saved manual grid always wins for messages, PSK
  Reporter and distance, until you clear it (save an empty grid) to
  fall back to the phone position. Settings always shows the source
  ("Grid: JO22NC (manual)" / "(phone)"), the input and status refresh
  immediately on save, and phone fixes older than 10 minutes no
  longer count as a fix.
- **Fictional example callsigns** — documentation, UI examples and
  tests now use clearly fictional calls (PD1XYZ, 19XX01, 19XX02) and
  an example grid instead of real station identities.
- 156 JVM tests green.

## v0.2.4 — 2026-12-23

Field test (2026-12-23): a tablet station was heard fine by PD1XYZ
(PSK Reporter, 434.750 MHz, -7 dB) but the tablet could not decode the
audio back. Suspects: Android AGC / noise suppression / echo
cancellation, and an overloaded tablet microphone. This build makes
the audio path raw and visible:

- **Raw capture** — capture source setting in Settings: Auto (default,
  UNPROCESSED where the device supports it), Unprocessed, Voice
  recognition or Microphone, with automatic fallback and the fallback
  shown in the debug panel. AEC/NS/AGC effect objects are now kept
  alive and disabled for as long as RX runs (before, they were local
  variables that could be released/GC'd, letting the effect return).
- **Clipping alert** — the scope shows a red border and
  "CLIPPING — TOO LOUD / TE HARD" banner (~2 s hold) when the raw
  microphone peak reaches -1 dBFS or samples hit full scale; amber
  "HOT" warning from -6 dBFS. TX audio is checked the same way.
- **Audio debug panel** in Settings: live peak/RMS/headroom, clipping
  samples in the last 10 s with reset, source in use, UNPROCESSED
  support, AEC/NS/AGC status, sample rate, and a "Copy debug report"
  button (app version, device, Android version, settings, levels) so
  testers can paste it to DX Jungle.
- **RX input trim** -24..+12 dB (default 0, persistent), applied
  digitally before the decoder. Clipping detection stays on the raw
  PCM: analogue overload still needs less radio volume / more distance.
- **Monkey Talkie colours** (from the unpublished v0.2.3 test build) —
  the app palette now uses the exact design tokens of the Monkey Talkie
  web flasher, so app, download page and flasher are one uniform DX
  Jungle family. The ape stays the face of the app.
- No protocol changes. 146 JVM tests green.

## v0.2.3 — test build only (never published; included in v0.2.4)

- **Monkey Talkie colours** — the app palette now uses the exact design
  tokens of the Monkey Talkie web flasher (`#101810` background, `#15251B`
  panels, `#0E1A12` tiles, `#36533D` lines, `#80D94B`/`#9AF36B` greens,
  `#E8BC60` amber accents, `#A5B7A5` muted text), so app, download page
  and flasher are one uniform DX Jungle family. Banana yellow is gone;
  amber is accent-only (TX scope, status). The ape stays the face of the
  app. No behaviour changes.
- 117 JVM tests green.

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
  to CQ, Quick Send and messages (`CQ PD1XYZ JO22NC`), with coordinates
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
