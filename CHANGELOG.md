# Changelog — JL1 Chat (Android)

All notable changes to JL1 Chat, the Android client for JungleLink JL1
by [DX Jungle](https://dxjungle.nl) (Dev-Monkey).

## v0.2.17 — 2026-12-24

Message history + delete, on top of the v0.2.16 changes below
(v0.2.16 was a testbuild only and was never published as a
release; everything in it ships in v0.2.17).

- **Message history** — sent and received messages are stored
  on the phone (app-private file, no new dependency) and come
  back after an app restart: per chat and in All messages,
  with timestamps, sender/destination, ACK state (green
  check / gave-up / failed), retransmission xN count and
  unread flags, so the red badge is right after a restart
  too. Heard stations return with the history. Bounded at
  1000 messages (300 per chat), oldest pruned first. A
  corrupt record is skipped and counted in Settings, never a
  startup crash. A directed message still waiting for its
  ACK when the app stopped returns as "ACK unknown (app
  restarted)" — never stuck waiting; a late ACK with the
  exact message id still turns it into the green check, and
  Send again stays available. Retransmissions heard right
  after a restart still collapse into the restored bubble.
- **Delete messages** — long-press a bubble (details) ->
  Delete message, with an Undo bar; the message leaves its
  chat, Channel (when shown there) and All messages, and
  unread counts follow. Hearing a deleted message again
  shows it as new. Clear a whole chat via the Clear chat
  chip in Chats or long-pressing a chat chip, and clear
  everything via All messages or Settings -> Message
  history — both ask for confirmation first. Heard stations
  are not deleted with messages.

## v0.2.16 — testbuild only, shipped in v0.2.17 (2026-12-24)

Backlog points 4/5/6 from the field reports of 2026-12-24.
Built as a testbuild first; included in the v0.2.17 release.

- **Old phone: waterfall stops, app stops, also after
  restart (point 4)** — likely causes found in the old
  pipeline: any scope-FFT or decoder exception killed the
  single RX thread silently while the app still thought RX
  was running (no restart, no error), an AudioRecord read
  error did the same, negative read results spun at full
  CPU, a slow decoder scan blocked capture + waterfall
  together, and a bad persisted value (speed/favourite out
  of range, a callsign the session rejects) could crash
  every restart. Now: scope and decoder callbacks are
  isolated from capture and each other (repeated scope
  failures disable only the scope, decoder keeps running),
  read errors end capture with a recorded reason, a capture
  heartbeat + watchdog restarts dead RX with backoff and a
  visible status, the scope FFT/waterfall paces itself down
  adaptively on slow/low-end devices (reused buffers, no
  per-bar gradient allocations), persisted settings are
  sanity-checked and repaired on startup, and the audio
  debug panel shows capture health, watchdog restarts,
  error counts, last error, scope pacing and any repaired
  settings.
- **Does Robust need a better audio signal? (point 5)** —
  No: measured in JVM loopback, Robust (BPSK) decodes
  reliably from ~2 dB in-band SNR, Normal (QPSK) needs
  ~6-8 dB, Fast (16-QAM) ~12 dB. A clean signal 40-60 dB
  down still decodes digitally; acoustically what matters
  is level versus room/microphone noise (too soft) and
  clipping/FM-limiter distortion (too loud, Fast first).
  The audio debug panel now shows a plain-language signal
  quality readout (too soft / good / hot / clipping,
  English + Dutch) with the target peak window
  (-24..-6 dBFS while a signal is audible) and the SNR the
  chosen speed needs; the same guidance sits with the
  speed choice in Settings.
- **Retransmission without ACK (point 6)** — directed
  messages now send at most 3 attempts by default (first
  send included; Settings → ACK retries picks 1-5,
  persisted), instead of 1 + 8 retries. The bubble shows
  "attempt x/N · waiting ACK · next try in … s", then a
  distinct gave-up state ("no ACK after N attempts — gave
  up, tap for Send again"); tap the bubble for details and
  a manual Send again. A late ACK still turns a gave-up
  bubble into the green check. In Monkey Talkie
  (Bluetooth) mode the radio queues, transmits and waits
  for the ACK itself, so the app never resends on a timer
  there (no double sending against the firmware): the
  bubble shows the radio waiting time and Send again stays
  a manual choice in the bubble details.

## v0.2.15 — 2026-12-24

Identity in the radio: in Monkey Talkie (Bluetooth) mode the
Monkey Talkie owns the identity, and an ACK is a green check on
your sent message instead of a bubble of its own. Audio mode
gains a VOX PTT option and an ACK receive fix (rebuild, same
version). Needs the matching Monkey Talkie firmware for the
radio to compose CQ/HELLO identity/grid and to report its
identity; older firmware keeps working (see below).

- **Connection is called Monkey Talkie** — Settings choice,
  labels, status text and console headings say Monkey Talkie
  everywhere; the underlying link protocol name only remains
  in technical documentation.
- **No app identity in Bluetooth mode** — the app callsign,
  grid and send-location settings are hidden in Monkey Talkie
  mode (stored Audio-mode values are kept untouched for the
  way back). Settings instead shows the radio identity
  read-only — callsign, grid, send-location mode, position —
  read from the extended JL1 STATUS answer, with the radio
  menu paths to change them: callsign MENU 0 8 6 1, send
  location MENU 0 4 7 7, fixed position MENU 0 6 9. Older
  firmware without the extension shows "identity unknown —
  update radio firmware" and everything else keeps working.
- **Plain text to the radio** — Bluetooth sending carries
  plain user text only (directed sub-op 1, CQ/HELLO/beacon
  sub-op 2 as just "CQ"/"HELLO", Quick Send sub-op 3 template
  index). The app appends no callsign, grid or GPS; the radio
  composes the on-air text from its own identity. Bubbles
  show the plain text/template. Routing, is-for-me and
  own-echo decisions use the radio identity when known.
- **ACK = green check on the sent bubble** (`AckTracker`) —
  an ACK never appears as a separate chat bubble anymore, in
  the directed chat or All messages, on Bluetooth or Audio.
  A sent directed bubble shows a subtle "… waiting ACK", then
  a green ✓ when the ACK lands (matched by destination +
  message id, else oldest pending to that station), or the
  refusal/failure reason on the bubble. Duplicate ACKs are
  deduped; an ACK for an unknown/old message or another
  station is a console note only — no stray bubble, no
  unread badge, no sound. Tap the bubble for ACK status/time.
- **Audio ACK receive fix** — a received ACK in Audio mode was
  not decoded/translated while chat arrived fine (field report
  2026-12-24). The frame format and matching were correct
  (pinned by a hand-built firmware-format ACK fixture through
  the PCM stream decoder); the weak point was sync: an
  automatic ACK starts while the operator is still releasing
  PTT, so radio turnaround/squelch clips its first ~50 ms,
  and the Schmidl-Cox sync needs that first preamble symbol
  intact (anything past ~40 ms clipped was lost). The modem
  now falls back to a template scan on the known second
  preamble symbol, recovering ACKs with up to ~60 ms clipped.
  Audio ACKs also match like Bluetooth (station + id, oldest
  pending fallback), a late ACK revives a "no ACK" bubble, the
  ACK timer runs from the real transmission instead of the
  prompt, TX frames queue one at a time instead of stacking
  prompts, and the audio debug panel shows the last decoded
  frame so "not decoded" vs "not matched" is visible.
- **VOX PTT option (Audio mode)** — Settings → Modem → PTT
  mode: Manual PTT (default, unchanged) or VOX (automatic).
  In VOX the app plays TX audio immediately — messages, ACK
  replies, CQ/HELLO/beacon, Quick Send — with a lead-in tone
  (VOX delay 0–1000 ms, default 300 ms) so the radio's VOX
  keys before the data starts. The transmit dialog warns the
  radio will transmit automatically and Stop halts playback
  and drops the queue. Mode + delay persist; VOX never
  applies in Monkey Talkie (Bluetooth) mode.

## v0.2.14 — 2026-12-24

Fixes after the successful Bluetooth hardware test the same day
(firmware testbuild + v0.2.13: manual chat sending/receiving via
the binary JL1 request works on real hardware). Remaining field
issues: Quick Send, CQ and HELLO/beacon looked dead over
Bluetooth, the scope panel was pointless in Bluetooth mode, and
retransmitted messages repeated in Chats.

- **Every send entry point, one route** (`SendRouter`) — composer
  (directed sub-op 1, broadcast sub-op 2), CQ button, HELLO
  button, beacon (sub-op 2) and Quick Send templates incl.
  favourite (sub-op 3, template index) all go through the same
  binary JL1 path in Monkey Talkie mode; Audio mode is unchanged.
  Root cause of "does not work": those buttons already used the
  binary path, but only updated a bubble in Channel — off the
  Chats tab there was no visible queued/refusal feedback at all.
  Now every send shows feedback where you tapped: header status
  always, a toast off the Chats tab, plus the bubble. The Quick
  Send bubble is honest: it shows the template only, because the
  radio prepends its own callsign.
- **Beacon** — Stations tab toggle: HELLO now, then every
  5 minutes (JungleLink Studio's default interval), through the
  same route as the HELLO button. Stops on toggle-off, Bluetooth
  disconnect and connection-mode switch; a refused/impossible
  send stops it; starting twice never double-sends.
- **No scope in Bluetooth mode** — the scope + waterfall panel is
  hidden entirely in Monkey Talkie mode (space goes to chats and
  console) and no microphone capture runs for it; Audio mode
  keeps the panel as before.
- **Retransmission dedupe** (`MessageDedupe`) — the same
  sender + destination + text (or message id on the acoustic
  path) within 10 minutes shows once with a "×N
  (retransmitted)" count and updated time; ACKs dedupe too.
  Applies to the Bluetooth log path and the acoustic path,
  catch-up after reconnect included; unread badge and received
  sound count once. A genuinely repeated identical message
  after the window shows again.
- **Clean chat bubbles** (`MessageDisplay`) — a bubble shows
  only the message: `CQ PD1XYZ JO22NC` shows `CQ`,
  `PD1XYZ QRV VOICE JO22NC` (plus GPS) shows `QRV VOICE`, an
  ACK shows `ACK ✓`. Callsign, grid and GPS stay in the
  protocol text for PSK Reporter and distance (wire format
  unchanged), but move behind a tap/long-press on the bubble:
  sender, destination, time, grid, GPS, distance/bearing,
  SNR, ACK status, retransmissions and the exact on-air text,
  with a Reply button to the directed chat. All messages
  keeps a small sender header per group so the overview stays
  readable. Genuine text is not mangled: a grid-like token
  mid-sentence and a mention of another station stay as typed.
- **Tap a station, chat right away** (`StationTap`) — tapping
  a station in the Stations list or a station chip in the
  chat picker opens its directed chat with the composer
  targeted at that station and focused (keyboard up), ready
  to send. Long-press a station for its details; All
  messages/Channel chips just open as before.
- **Composer above the keyboard** (`KeyboardInsets`) — the
  on-screen keyboard covered the text field and Send button,
  so sending needed the keyboard dismissed first. The
  manifest now declares `adjustResize` and, on API 30+, the
  root view pads for the IME inset: the chat list shrinks,
  scrolls to the last message, and the composer + Send sit
  directly above the keyboard in Channel, All messages and
  directed chats.
- Receiving, All messages, unread badge, sound, auto-connect
  and the foreground service are unchanged.
- 381 JVM tests green (93 new in this round: every entry
  point routes to the binary sub-op in BT mode / audio in
  Audio mode incl. wire frames, beacon
  interval/stop/no-double/refusal, scope hidden + no capture
  in BT mode, dedupe burst/window expiry/ACK/unread+sound
  once/catch-up, display-text cleaning (CQ/Quick
  Send+grid+GPS/ACK/HELLO, directed text and mid-sentence
  grid preserved), station-tap routing, keyboard-inset
  padding + manifest `adjustResize` regression).

## v0.2.13 — 2026-12-24

Binary JL1 sending over Bluetooth, from the hardware test the same
day: v0.2.12 connected (Ferrite v0.9.18, protocol 1, caps `0x0`),
event-log subscribe and receiving worked, but sending was refused —
production firmware has no terminal commands (LINE_CMDS is
bench-only by design), so the proposed `jl1` terminal command was
the wrong path.

- **Binary JL1 request (type `0x65`, answer `0xE5`, HELLO caps
  bit 8)** — chat send, CQ and Quick Send in Monkey Talkie mode now
  use sub-ops 1 (directed), 2 (CQ) and 3 (Quick Send template
  1–16); the radio answers queued + message id, or a refusal with
  its reason, shown in the chat status and console. Sub-op 0
  (status: decoder state, frequency, heard count, last heard)
  shows in the console after connect, via the new **JL1 status**
  button, and by typing `jl1 status` in the terminal console.
- **Old firmware fallback** — without caps bit 8, receiving and
  subscribing are unchanged and sending says plainly "Update
  Monkey Talkie firmware to send via Bluetooth" instead of a
  LINE_CMDS refusal; typing `jl1 …` in the console explains the
  binary path. The terminal console itself still works on bench
  builds with LINE_CMDS.
- **HELLO timeout retry** — a second connect in the same field log
  got no answer to HELLO at all; HELLO now retries on timeout too
  (max 4 attempts total, like the bad-frame retry), with a clear
  console line and no duplicate session/subscription after a
  successful retry.
- 288 JVM tests green (34 new: binary JL1 codec for all sub-ops,
  answers, refusal and status parsing, old-firmware fallback,
  console handling, HELLO timeout retry and its bound).

## v0.2.12 — 2026-12-24

Bluetooth write-corruption fix, from a field screenshot the same
morning: the app connected to the Monkey Talkie, notifications on
`ffe1`, but HELLO and `jl1 cq` CMD frames arrived garbled — the
radio answered each with a bad-frame reply (type 0x80, seq 0) and
the app timed out (`jl1 refused (status -1)`), while receiving had
worked earlier that morning.

- **Root cause in the app write path** — it preferred
  write-without-response (no acknowledgement), paced 20-byte chunks
  only 30 ms apart, let a fresh `write()` bypass that pacing gap,
  ignored the GATT write status (a failed chunk silently garbled
  the frame), and when Android refused to start a write it logged
  "retrying shortly" but never retried, leaving the chunk stuck at
  the head of the queue. MTU negotiation and service discovery were
  also fired back-to-back, and the Ferrite HELLO was queued before
  the notification descriptor writes had completed. The firmware
  already knew the module drops bytes at 30 ms pacing (LINK-36:
  40 ms lost none, it uses 50 ms).
- **Serialised, paced write queue** (`GattWriteQueue`, pure Java,
  unit-tested with a fake transport) — one GATT write outstanding,
  chunks of at most 20 bytes and at most MTU-3, a 60 ms quiet gap
  after every chunk that enqueueing cannot bypass,
  write-with-response preferred whenever the characteristic offers
  it, and bounded retries (4 attempts, then a clear console line)
  for refused starts and failed statuses.
- **Connect sequence serialised** — MTU negotiation completes
  before service discovery (with a fallback if no MTU answer
  comes), and notification descriptor writes complete before the
  transport reports ready, so HELLO never races them. The console
  now shows the write type, negotiated MTU and chunk size.
- **HELLO bad-frame retry** — a bad-frame answer (0x80 seq 0)
  retries HELLO promptly (max 4 attempts, 400 ms apart) with a
  clear console line instead of sitting out the 8 s timeout; other
  requests log the garbled frame and keep waiting, and a timeout
  after bad-frame answers says so plainly.
- 254 JVM tests green (23 new: write-queue serialisation, pacing,
  MTU chunking, refused/failed chunk retries, HELLO bad-frame
  retry and its bound).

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
