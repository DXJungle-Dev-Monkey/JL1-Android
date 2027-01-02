# Changelog — JL1 Chat (Android)

All notable changes to JL1 Chat, the Android client for JungleLink JL1
by [DX Jungle](https://dxjungle.nl) (Dev-Monkey).

## v0.2.57 (2027-01-02)

Stable release of the tested v0.2.56 feature set: no functional
changes. The full app source is now on the main branch, and
citation/archive metadata (CITATION.cff, .zenodo.json, version
0.2.57) is included so this release can be cited with a DOI.
Installs as an update over v0.2.56 (versionCode 65).
Recommended paired setup: Monkey Talkie firmware v1.0.24.

## v0.2.56 (2027-01-01)

Connectionless public BBS is now the default: HELP, LIST,
READ, POST, USERS, INFO, NEXT and PREV as plain directed
JL1 text messages to the gateway — no CONNECT/WELCOME
handshake, no session, LIST answers in seconds. The
connected public1 session mode stays available as an
option. The BBS tab is a fixed DX Jungle terminal screen
that redraws per answer, with real TX/RX/WAIT/ONLINE/
TIMEOUT LEDs. BBS answers and own BBS commands are
recognised and kept out of All messages/chat (fully
visible in the BBS debug log). Implicit ACK only on a
genuinely new gateway response; a wedged command can be
cancelled with BYE/CANCEL. Recommended paired setup:
Monkey Talkie firmware v1.0.24. A BBS gateway on air
(JL1 Repeater or home station) is required.

## v0.2.53-test (2027-01-01, testbuild, not published)

BBS implicit ACK only on a genuinely new gateway
response: a replayed/duplicate fragment of an older
answer (field 2027-01-01: firmware replayed a WELCOME
fragment while LIST fragment 2 awaited its ACK) no
longer stops retransmission -- it logs as replay and the
command keeps retrying. A wedged pending command can now
be cancelled (BYE or CANCEL), session stays connected.

## v0.2.52-test (2027-01-01, testbuild, not published)

BBS drop logging: frames that may have carried BBS data
and die on the Bluetooth link now always log why, in the
BBS terminal during a session. Link-parser drops carry
their reason (COBS failure, bad length, CRC16 mismatch,
runaway resync, with byte counts), a garbled EVENT kind 9
payload logs length/CRC/type instead of being ignored
quietly, and every raw BBS frame logs type/bytes plus the
reason when no transport/session takes it. Field
2027-01-01: gateway WELCOME fragments ACKed by the radio
never reached the app (have=2/6) with no log line why.

## v0.2.51-test (2027-01-01, testbuild, not published)

BBS field fix round (repeater BBS hardware test): a gateway
0xC reply arriving while the last CONNECT/CMD fragment is
still un-ACKed now counts as an implicit ACK -- retransmission
stops instead of colliding with the WELCOME stream. Gateway
activity resets the ACK timer, reassembly logs have/missing
fragments (only held fragments are ACKed, so the gateway
retries exactly the missing ones), and the next fragment is
paced 1.2 s after a gateway ACK so the gateway radio can drop
VOX hang before the next preamble.

## v0.2.41 (2026-12-30)

Chat scroll fix, radio band-scope waterfall over Bluetooth,
and a Bananas tab. Pairs with Monkey Talkie JL1 Chat Edition
firmware v1.0.21 — flashing that firmware too is recommended
(web flash tool:
https://dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro/).
The waterfall also works on firmware v1.0.20; on firmware
without the band scope its entry simply stays hidden.
Hardware-verified by the maintainer before release (app +
firmware together).

- Reading back in a chat no longer jumps to the last
  message when something arrives, an ACK/status tick
  re-renders the list, or a reconnect catch-up burst lands.
  The chat only follows new messages when you are already
  (nearly) at the bottom, just sent a message yourself, or
  (re)opened/switched the chat. Scrolled back, your
  position stays put and a "↓ N new messages" pill counts
  what landed below; tapping it jumps to the bottom.
- Monkey Talkie mode gains a "📻 Waterfall — radio band
  scope" entry (shown only after the radio answers the
  scope probe): the radio's swept-RSSI band scope streamed
  over Bluetooth as a waterfall, with 5 / 6.25 / 12.5 /
  25 kHz step choices. Honest warning, also shown in the
  app: starting it opens the scope screen on the radio,
  and while it runs, JL1 receive and automatic transmit
  (ACK/repeat) pause on the radio. Sending a chat stops
  the waterfall first; leaving the view, backgrounding the
  app and disconnecting stop it too. JL1 stays selected on
  the radio — it is paused, never retuned away.
- New bottom-bar tab: 🍌 Bananas. It shows a banana. That
  is all it does — no radio, no settings, no hidden
  function. Keep things Monkey Proof.
- In-app Credits now carry the JungleLink (JL1) origin
  statement. (versionCode 48; installs as an update over
  v0.2.40 and the v0.2.41 test build.)

## v0.2.40 (2026-12-29)

Read-state sync between app and radio. This release pairs
with Monkey Talkie JL1 Chat Edition firmware v1.0.20
(HELLO caps bit 64, plus listen-before-talk / Air Busy
repeat on the radio side) — update both together. On older
firmware nothing is sent and read state stays local, exactly
as v0.2.39; an older app on v1.0.20 firmware likewise just
does not use read-sync. Hardware-verified by the maintainer
before release.

- Seen means really seen: BLE delivery alone never makes a
  message read. A message counts as seen when it is on
  screen in the app (foreground, Chats tab, its chat / All
  messages / Channel open — including arriving while that
  chat is already open); only then does the app tell the
  radio (JL1 sub-op 7 READ_SYNC, batches of up to 16 log
  seqs at the lowest queue priority, link-fragmented like
  every JL1 request, 7 per batch without fragmentation) so
  the radio's red unread lamp goes out. The console logs
  `read-sync ok · marked N · M unseen on radio · log top T`.
- The other way round: a message read in the radio's event
  log comes back with its LOG_UNREAD flag cleared (seed,
  catch-up, poll, duplicate push) and the app badge clears.
  A locally seen message is never resurrected by a flag
  that still says unread; own messages, ACKs and relay/RP
  duplicates never become unread.
- Persistent across both restarts: per-message unread flags
  + log seqs in the history, pending-seen seqs in prefs
  (bounded 256, flushed on reconnect, bounded retry, no UI
  error), and the log cursor. A radio log reset (top seq
  backwards) drops stale pending seqs and reconciles the
  newest window through seq+sender+text dedupe, so a reused
  seq carrying a new message shows as new and unread while
  old read messages stay read.
- Catch-up after disconnect pages older LOG_READ windows
  when more than one window was missed, delivering oldest
  first, bounded at 128 records (older than that, or than
  the radio log's retention, is gone — the radio log is the
  source). Connecting/subscribing/renewing unchanged.
- Honest limit: history lines now carry a 26th field (log
  seqs); v0.2.39 and older do not load those lines, so
  downgrading shows an empty history there and can
  overwrite the history file. Settings are unaffected.
  (versionCode 46.)

## v0.2.39 (2026-12-28)

Released to the test group; ships the v0.2.36–v0.2.38
test rounds below (new DX Jungle look, monkey avatars,
Stations colours, station Ping, analogue VU bars +
waterfall overlay, Resend + auto-reconnect, dedupe
fixes) plus:

- Split parts in Monkey Talkie mode now keep flowing
  automatically while the radio is merely busy (field
  report after v0.2.38: order was right, part 2 was
  ready, but still landed on a manual Resend). Busy
  parking budget grows from ~42 s to ~5.5 minutes with a
  10 s backoff cap; busy-flavoured refusals other than
  the literal STATUS_BUSY (queue full / transmitting /
  try again) park and retry the same way instead of
  failing definitively; bad-frame retries for chat sends
  grow from 4 (~8 s) to 24 with escalating delays, since
  frames garble while the radio transmits and pushes
  relay/ACK events over the same Bluetooth module; a
  full app send queue parks further sends in order
  instead of refusing them; the chat-send answer timeout
  grows 8 s → 30 s so a busy radio can answer honestly;
  and the next split part is paced on the previous
  part's estimated airtime ("waiting for radio — sends
  automatically", no Resend while it waits). Resend now
  only appears on a genuinely dropped connection, a
  definitive refusal (too long / ASCII gate / ENC-key /
  PIN / decoder off), or after the full automatic
  budget. Nothing that the radio may already have queued
  is ever re-offered, so no duplicates.

## v0.2.38 — testbuild, shipped in v0.2.39 (2026-12-28)

- Split long messages in Monkey Talkie mode now send strictly
  sequentially and automatically: part N+1 is only offered
  after the radio accepted part N, and a BUSY answer (radio
  still transmitting / in its ACK cycle) parks the part in
  the send queue with automatic retries for ~42 s instead of
  exhausting a 1.5 s + 3 s budget and landing on a manual
  Resend (field bug: "it wants to send the last part first,
  that one gets a Resend, then part 1 goes"). Parked parts
  keep their order and never starve the subscribe renew.
  Resend only appears on a definitive failure; parts behind
  it wait and continue automatically after that Resend.
- Own (and other) relay copies that arrive as a long log
  message (head + continuation part, "[via CALL h1]" in the
  part) now merge into the original row with ↻ via detail
  instead of becoming a duplicate row with raw grid/via text
  (field screenshot 2026-12-28). The via annotation is also
  stripped from display text generally.
- Status strip is one line with ellipsis; it no longer wraps
  to two lines and clips.

## v0.2.37 — testbuild, shipped in v0.2.39 (2026-12-28)

- Stations (and Quick Send) in the same cream colour setting
  as the chat: light surface, dark text, yellow accents,
  monkey avatar per station.
- Station popup gains **Ping**: a directed PING to the full
  station identity with PONG feedback (round-trip time) and
  a timeout message, one ping at a time per station. Audio
  mode only — the Monkey Talkie Bluetooth link has no ping
  operation, so in BT mode the popup says so and disables it
  instead of inventing protocol.
- Analogue audio: RX and TX VU bars in the status strip
  (real levels, green normal, yellow towards too loud, red
  + TOO LOUD at clipping, peak hold). Tapping the strip
  opens the full scope+waterfall overlay; tapping beside it
  (or Back) closes it, chat untouched underneath. The old
  permanent scope panel is gone, so the chat gets the space.
- Not-sent messages (Monkey Talkie not connected, link
  dropped, refusal) are marked on the row with a **Resend**
  action on the message itself; resend reuses the same row
  (split parts resend individually, no duplicates, text kept
  across restarts). Auto-reconnect now also keeps retrying
  the remembered radio when it was ready before but this
  session never got ready (radio off at app start), with
  backoff+jitter and a tappable status strip; reconnecting
  never retransmits by itself.
- Dedupe audit fixes: repeat matching is exact-id first with
  destination discrimination and one 30-minute window for
  legacy RP/via/trailer; a direct copy arriving after its
  repeat copy merges instead of duplicating; repeated repeat
  frames no longer inflate ↻; dedupe caches prune oldest
  instead of clearing; overheard-directed unread counts and
  clears via Channel; a chat starting with "ACK " is no
  longer swallowed as an ACK (real ACKs via a repeater still
  parse); own station is not plotted as heard and own
  repeats do not beep.
- App-only: no protocol or radio changes, works with Monkey
  Talkie firmware v1.0.18 as-is. (versionCode 41.)

## v0.2.36 — testbuild, shipped in v0.2.39 (2026-12-28)

- New look after the operator's mockup: jungle banner header
  (DX Jungle logo + ape), dark status strip with real state
  only (link/RX dot, status line, radio-reported frequency
  or modem speed — no invented signal bars), light cream
  chat surface, yellow accents, dark bottom bar
  (Chat/Stations/BBS/Settings). Quick Send moved to the
  composer's **+**; its template page (edit/favourite/reset)
  opens from the chooser's Edit button.
- Group-chat message rows: monkey avatar, sender identity in
  colour + time, text underneath — in Channel every message
  now shows who sent it. Own messages keep the ACK check /
  retry state / RP-↻ on the row; tap for details as before.
- Monkey avatars: 40 bundled DX Jungle monkey heads, fully
  offline. A new sender gets a random monkey (unused ones
  first, then least-used), fixed for that full identity
  including SSID and kept across restarts (local mapping
  only — nothing about avatars goes over the radio, and
  another phone may show a different monkey).
- Composer over the byte limit turns clearly red and Send
  splits the text into sequential messages that each fit
  (own prefix counted per part, character-boundary safe,
  in order through the existing send queues, own ACK state
  per part). Text that cannot be split safely is refused
  with the typed text kept.
- App-only: no protocol or radio changes, works with Monkey
  Talkie firmware v1.0.18 as-is. (versionCode 40.)

## v0.2.35 — testbuild only (2026-12-26)

- JL1 link fragmentation (HELLO caps bit 32): the Bluetooth
  module path probabilistically corrupts multi-chunk frames
  over 40 B on the wire (2-chunk ≤40 B essentially always
  succeeds; a 49 B 3-chunk frame failed 5/5 at pace
  70/120 ms), so with caps bit 32 the app splits any JL1
  request over 40 B wire — directed/CQ/quick/ENC-set/BBS
  frame, through the common send path — into ack-gated
  sub-op 6 link fragments (28 B slices, 38 B wire frames).
  Each fragment retries alone on bad-frame/ack timeout
  (bounded, slow profile, 20 B chunks and pace unchanged);
  the final fragment returns the real JL1 answer, and a
  duplicate final returns the radio's cached answer.
  Fragment-ack error aborts with a clear message; a busy
  answer restarts under a fresh frag_id. Old firmware
  without the bit gets whole frames, unchanged. Console:
  `debug: JL1 fragmented into N link frames (<=40 B each)`.
  Needs matching Monkey Talkie firmware with caps bit 32.
  (versionCode 39.)

## v0.2.33 — testbuild only (2026-12-26)

- Bluetooth chunk pace tightened (field log 2026-12-26
  16:22, v0.2.32 + firmware v1.0.17): every 2-chunk frame
  (22–40 B) queued, every 3-chunk frame (44/45/47 B)
  bad-framed on all 5 attempts, and the 350 ms slow retry
  was worse. The firmware parser has no partial-frame
  timeout, so the expiry sits in the BT module / phone
  stack path after ~250–500 ms of frame time. Multi-chunk
  pace 250 → 70 ms, slow retry 350 → 120 ms, callback gap
  150 → 30 ms (slow 50 ms): a 3-chunk frame now spans
  ~140 ms instead of 500 ms. 20-byte chunks, frame-atomic
  retry + resync, one write outstanding, ack-gated — all
  unchanged. (versionCode 37.)

## v0.2.32 — testbuild only (2026-12-26)

- Bluetooth retry interleaving fix (field log 2026-12-26): a
  bad-frame answer arriving mid-frame (radio answered after
  chunk 40/76) started the retry while the original frame was
  still sending; duplicate retry frames piled into the write
  queue and every attempt garbled in cascade, SUBSCRIBE renew
  included. The retry delay now always covers the frame-write
  window plus grace, extra bad-frames during one frame count
  once, and a lone resync delimiter goes out between attempts
  (after the previous frame is fully out, never before HELLO).
- All frames now use module-native 20-byte chunks
  (min(20, MTU-3)), including frames over 64 B and slow
  retries — shrinking to 10/8-byte chunks lengthened the
  half-in window. Slow retry only stretches pace (350 ms).
  (versionCode 36.)

## v0.2.31 — 2026-12-26

Bluetooth long-message reliability release, field-tested with
Monkey Talkie JL1 Chat Edition firmware v1.0.17 (update both).
Everything from the v0.2.29–v0.2.30 testbuilds below ships in
this release (they were never published as releases): typed
bad-frame answers retry like 0x80 ones (HELLO no longer gives
up after attempt 2), escalating bad-frame retries, and a relay
repeat of an own CQ folds into the original bubble with ↻
(including CQ marker and grid/GPS suffix). (versionCode 35.)

- Bluetooth garbling deep-dive: chat-sized multi-chunk frames
  (21–64 B) now go as module-native 20-byte chunks at the XL
  pace (250 ms, slow retry 350 ms) instead of 10-byte chunks —
  a 37-byte frame is 2 chunks, not 4, halving the window in
  which a radio EVENT push can interleave at the module.
  Frames over 64 B keep the 10/8-byte XL profile. Matching
  firmware v1.0.17 holds EVENT pushes while a request frame
  is half in. Per-chunk debug lines in the console (frame size,
  chunk count, ack timing) for field diagnosis. (versionCode 35.)

## v0.2.30 — testbuild only, shipped in v0.2.31 (2026-12-26)

- Connect-path regression fix: v0.2.29 had trouble making the
  Bluetooth connection in the field, while v0.2.28 connected
  fine. The two connect-time changes are reverted: no lone
  resync delimiter before HELLO (HELLO goes first again, bounded
  bad-frame retry as before), and connection-priority HIGH is
  only re-requested before truly large frames (>64 B, BBS
  fragments) instead of every frame over 20 B — no parameter
  update right at connect time.
- Typed bad-frame answers now retry like 0x80 ones: when the
  radio can read type+seq of a garbled frame it answers that
  type/seq with status BadFrame (e.g. HELLO 0x81), which the
  client treated as a refusal and gave up after attempt 2
  instead of trying attempt 3 (field log 2026-12-26).
- The v0.2.29 garbling fix (XL
  write profile for every multi-chunk chat frame, escalating
  bad-frame retries) and the RP ↻ dedupe fix stay.

## v0.2.29 — testbuild only, shipped in v0.2.31 (2026-12-26)

- Bluetooth bad-frame fix: every multi-chunk frame to the Monkey
  Talkie now uses the slow XL write profile (10-byte chunks,
  250 ms apart; retry 8-byte/350 ms) instead of only frames over
  64 bytes — field log showed short single-chunk chat always
  queued while longer chat garbled through all retries at MTU 23.
- (A lone resync delimiter before HELLO shipped in this
  testbuild and was reverted again in v0.2.30.)
- Bad-frame retries: 4 bounded retries (was 2) at escalating
  delays; a bad-frame answer proves nothing was queued.
- Relay repeat of an own CQ ("CQ words GRID [via CALL-1 h1]")
  now folds into the original bubble with ↻ instead of landing
  as a separate own bubble (CQ marker stripped in dedupe
  normalisation, grid/GPS already were).

## v0.2.28 — 2026-12-26

Public offgrid BBS room client, BBS tab in Monkey Talkie
(Bluetooth) mode only, ↻ relay/RP repeats on the original
bubble and own JL1-SSID (`CALL-7`, independent of APRS).
Everything from the v0.2.25–v0.2.27 testbuilds below ships
in this release (they were never published as releases).
Honest status: the app side is ready and field-tested up
to gateway acknowledgement of the CONNECT fragments, but
gateway support for the public room is still rolling out —
a gateway may not answer yet.

Field fix: BBS CONNECT never keyed the radio. Log showed
MTU 23 negotiated and repeated bad-frame (0x80) answers —
the ~86-byte link frame carrying a 64-byte BBS fragment
arrived garbled over Bluetooth on every attempt (including
the slow retry), so the radio queued nothing and never
transmitted, while smaller chat frames worked. The app
meanwhile said only "Connecting · Public room" / "Radio
delivery unconfirmed". (versionCode 32.)

- **Smaller BBS fragments on small-MTU links** — below
  MTU 100 the fragment cap is 32 bytes (was 64), so the
  73-byte CONNECT JSON goes as 32+32+9 in ~54-byte link
  frames instead of one ~86-byte frame. The gateway
  accepts any fragment size; ARQ unchanged
  (stop-and-wait, 4 attempts × 20 s ACK timeout).
- **XL GATT profile for frames over 64 bytes** — 10-byte
  chunks / 250 ms interval (slow bad-frame retry
  8 B / 350 ms), plus a minimum gap after each write
  callback (150 ms XL, 60 ms otherwise) so a late/batched
  callback cannot let the next chunk chase the previous
  one into the module UART. Connection priority HIGH is
  re-requested before large frames. Frames stay atomic,
  one write outstanding, stale callbacks eaten — audited,
  unchanged.
- **Honest per-fragment TX status + terminal** — handing
  frame to radio / radio accepted into TX queue (RF not
  confirmed yet) / radio tx-status from the new STATUS
  append byte (0 idle, 1 sending, 2 sent ok,
  3 failed/dropped, 4 acked; polled after acceptance,
  older firmware says so once) / radio refused with
  reason / Bluetooth garbled (bad-frame: not queued, not
  transmitted — move closer/reconnect) / fragment ACKed
  by gateway (0xD). Retries exhausted now names the
  fragment, attempts, gateway and likely cause (e.g.
  gateway may not support public1 yet, or does not hear
  the radio) instead of "delivery unconfirmed". A CONNECT
  that provably cannot be answered (garbled/refused, or a
  non-final fragment never ACKed) ends at once instead of
  sitting in "Connecting…" until the session timeout.
- **Route controls locked while pending** — the legacy
  grant checkbox and Active gateways button are disabled
  during a pending/active radio session (toggling the
  checkbox mid-connect left a confusing state; the lookup
  result overwrote the Connecting status).
- Host tests: MTU-23 simulation with slow write acks,
  exact 73-byte CONNECT, no interleaving, bounded
  bad-frame retries with no duplicate frames, status
  texts, tx-status byte parsing. 781 passed.

## v0.2.27 — testbuild only, shipped in v0.2.28 (2026-12-26)

- **↻ Relay repeat lands on the original bubble** — field
  bug: an own `CALL-7` message repeated by the home station
  arrived over Bluetooth as `text GRID [via CALL-1 h1]`
  (the firmware event log strips the ext trailer into that
  suffix) and showed as a separate left bubble. The app now
  parses the `[via … hN]` annotation, trailer relay copies
  and own-station echo, and merges them into the original
  bubble — own sent included — as ↻ + count + via/hop, with
  no new bubble, unread or sound. Matching strips callsign
  prefix, grid/GPS suffix and the annotation; exact msg_id
  wins, otherwise newest origin+text match inside
  30 minutes, so a genuinely re-sent identical text keeps
  its own new bubble. (versionCode 31.)

## v0.2.26 — testbuild only, shipped in v0.2.28 (2026-12-26)

Public offgrid BBS room: Connect via Monkey Talkie now goes
straight over the air — **no internet login, no grant, no
pairing**. (versionCode 30.)

- **📻 Public room (`public1`) is the default radio BBS** —
  CONNECT `{"v":2,"op":"connect","id":"CALL-7","gw":"…",
  "caps":["public1"]}` over JL1 BBS frames (0xB/0xC/0xD,
  Bluetooth sub-op 5) to a gateway such as
  `login@19XX01-1`; WELCOME (station + banner), then
  LIST / READ <id> / `POST <text>` (leave a message in the
  room) / MORE / BYE as `cmd` with ctr from 1 rising per
  command, retransmission = same ctr+cmd, wrong sid/ctr
  replies ignored, error codes
  rate_limited/too_long/unknown_session/busy shown plainly,
  timeout ends the session with "tap Connect again".
  Status line: *Public room · gateway … · no login
  needed*. Block reasons are only: Monkey Talkie mode, BT
  connected, BBS-frame firmware (caps bit 16), ENC off, TX
  identity known. Identity is the claimed `CALL-7` only —
  no account, no private mail; anti-spam is gateway-side.
  Authenticated sessions / pairing (`auth1`) are reserved
  for later, not built. Spec:
  JungleLink-JL1 PROTOCOL.md "JL5 public room protocol
  (public1)" + CODEX-HANDOFF-ENC-RELAY.md.
- **Legacy grant route demoted** — the pre-v0.2.26 one-use
  HTTPS grant + receipt verify flow remains only behind
  the explicit "Legacy online grant instead" checkbox
  (off by default); it is the only radio path that needs
  the internet login. Internet logout no longer ends a
  public radio session. "Active gateways" is labelled an
  optional online lookup.
- **Docs made consistent** — docs/BBS-CLIENT.md (EN+NL) and
  README: public offgrid room primary, exact
  CONNECT/LIST/READ/POST/MORE/BYE flow, CALL-7 claim-only,
  auth later, links to the JungleLink-JL1 spec/handoff for
  Codex. No grant/internet/login is described as required
  for radio BBS anywhere (legacy/optional only).
- New pure-Java `BbsPublic.java` state machine with host
  tests (connect/welcome, ctr/retransmit, sid/ctr
  mismatch, error codes, timeout, POST allowed, no-login
  block reason); CI javac list updated. No firmware change
  needed (caps16/sub-op5/EVENT9 already carry the frames).

## v0.2.25 — testbuild only, shipped in v0.2.28 (2026-12-26)

Hardware-test build: BBS via Monkey Talkie Bluetooth, relay/RP
↻ dedupe, multihop ext-trailer headers and APRS-style-SSID station
identity. (Second testbuild of this version:
versionCode 29, installs over the versionCode-28 testbuild.)

- **Own JL1-SSID station identity (`CALL-7`)** — SSID
  numbering borrowed from APRS, but the JL1-SSID is its
  own setting, fully independent of APRS. Identity is
  `CALL[-SSID][@user]`, SSID 0..15, -7 handheld, SSID 0 =
  bare call (canonicalised). Radio identity `CALL-7` shown
  in Monkey Talkie mode; home/handheld are separate
  stations/chats, directed-to-bare still reaches the
  handheld, ACK matching bare↔SSID tolerant, other SSIDs
  overheard only. Audio Settings accepts `CALL-SSID`.
  Text-prefix parsing (`CQ PD1XYZ-7 JO22NC`), RP origin/dst
  and ext-trailer ORIGIN/GATEWAY/LAST_RELAY carry the full
  identity; dedupe/RP matching is same-operator tolerant.
  PSK Reporter is fed the **bare callsign** (operator, not
  pseudo-station) with the originator grid. BBS grants and
  headers carry `CALL-7` unstripped — server must match it
  to the registered call (Codex feedback in
  docs/BBS-CLIENT.md). Convention + back-compat rules:
  docs/BT-COMPANION.md.
- **Originator plotting for repeats** — a relayed/RP
  message plots its originator in stations/heard/chat/
  distance/PSK, never the repeater (↻ via + hop/path +
  repeat SNR in relay details only; no repeater chat,
  heard entry or spot from a repeat; direct SNR/distance
  never overwritten by the repeater path). Directed repeats
  keep their dst (incl. bare-call alias), reply/ACK go to
  the originator. A repeater with its own HELLO beacon/CQ/
  chat is a station in its own right.
- **BBS tab is Monkey Talkie mode only** — hidden in Audio
  mode (switching to Audio while on it returns to Chats).
  The internet login/grants section stays inside the tab.
  BBS via radio now runs over Bluetooth: sub-op 5 TX frames,
  EVENT kind 9 RX, caps bit 16 check with a clear
  "firmware too old" message (nothing sent), ENC-on refusal
  (public room), 64-byte fragments, window-1 ARQ reusing
  `BbsRadio.Transport`; the radio ACKs directed 0xC with 0xD.
- **BBS terminal client UX** — state line
  (○ Disconnected / ◐ Connecting / ● Connected / ◐ Waiting /
  ⚠ Timeout) with gateway + session, quick commands enabled
  by state (MORE only when a next part exists, BYE =
  disconnect), scrollback, understandable refusals.
- **Relay/RP ↻ dedupe** — legacy `RP -- ORIGIN: text` (and
  `RP:`/`[RP]`/`RPT de` variants) matches the original bubble
  on origin + normalised text: no duplicate bubble, no extra
  unread/sound; the existing/own bubble gains ↻ + count +
  via, detail behind the tap. A repeat whose original was
  missed shows once, attributed to the origin, marked ↻.
- **Multihop ext-trailer** (`Jl1Ext`) — flags 0x20 RELAYED /
  0x40 EXT_TRAILER, trailer at payload end
  `[core][ext_body][ext_len][J][X]`, TLVs ORIGIN/LAST_RELAY/
  PATH/ORIGIN_MSG/GATEWAY/SESSION_BINDING/RX_SNR/FREQ_HZ/
  TIMESTAMP/ROLE; unknown TLVs skipped + preserved, invalid
  trailer = ordinary core, ENC trailer stripped before
  decrypt (not in AAD), relay copies dedupe on
  src+dst+kind+msg_id+frag+hash(core) with ↻ hop/path detail.
  BBS transport preserves headers + raw trailer untouched;
  `BbsLink` role/transport abstraction (client today, gateway
  reserved) — see docs/BBS-CLIENT.md + docs/BT-COMPANION.md.

## v0.2.24 — 2026-12-25

BBS (via JL1 radio + internet), encryption, emoji/UTF-8 and the
composer/Bluetooth fixes below. Everything from the v0.2.18–v0.2.23
testbuilds ships in this release (they were never published as
releases). Encryption is hardware-verified; BBS will be expanded
further in later versions.

- **BBS via JL1 radio (gateway)** — visitor client for the
  public JungleBBS room through a gateway station (a
  member's updated JungleLink Studio + radio at the home
  station), against dxjungle PR #1 head `bd1b5d74`
  (`docs/junglelink-bbs-public.md`). The BBS tab is split:
  radio client primary, internet client labelled separate
  below (its login also fetches the radio grants). Gateway
  field accepts `login@CALL`, own TX identity shown,
  Connect via radio, terminal, LIST/HELP/POST/MORE/BYE
  quick buttons, status with attempt/part progress,
  timeouts and bounded retries. ENC on blocks connecting
  (public room only, no private mail).
- **Grants + receipt verification**: per operation a
  one-use HTTPS grant from `/api/junglelink-bbs.php`
  (existing login cookie + CSRF) binds account/session/
  TX identity/gateway/operation/exact command; only the
  random 48-hex token travels over the radio, never a
  password, never logged. Response bytes are verified
  against the server receipt over HTTPS before display.
- **Radio transport**: JL1 types 0xB request / 0xC
  response / 0xD transport ACK, directed only, 180-byte
  fragments (64 over Bluetooth), max 18 fragments/3000
  bytes, window 1 stop-and-wait ARQ with dedupe, separate
  transport ids from chat. Incoming BBS frames route to
  the BBS terminal, never chat bubbles; chat unaffected.
- **Monkey Talkie mode**: app-side protocol ready (binary
  sub-op 5 BBS frame send, EVENT kind 9 raw frame push,
  caps bit 16, SUB_BBS mask). Firmware without it gets a
  clear "needs a firmware update, or use Audio mode"
  message and nothing is sent. See docs/BBS-CLIENT.md
  (EN+NL, home-station steps; JL5 is the
  audio-mode name for this BBS-via-radio link).

## v0.2.23 — testbuild only, shipped in v0.2.24 (2026-12-25)

- **JungleBBS client (new BBS tab)** — internet client for
  the live JungleBBS on dxjungle.nl, app-side only against
  the existing server API as-is (no server changes):
  website login (form POST + session cookie), CSRF token
  from the BBS page, `start`/`command`/`heartbeat` JSON
  API. Configurable server URL (default
  `https://dxjungle.nl`; home server on the LAN works,
  plain `http://` only after an explicit
  plaintext-password warning; a missing scheme means
  https). Terminal view (monospace, bounded scrollback),
  command input + quick buttons B/M/O/L/H/Q, 30 s
  presence heartbeat while the session is active, and
  plain-language errors (server off/unreachable, wrong
  password, recovery code needed, session expired →
  re-login prompt, rate limit).
- **Signal Reporter view** in the BBS tab: latest Jungle
  Signal Reporter (PSK Reporter) spots from
  `/api/psk-reporter.php` with the same login — tx → rx
  callsigns, band/mode, frequency, grids, distance, age
  (the feed has no SNR field); graceful "not available"
  on servers without it.
- **Credentials**: password memory-only unless "remember"
  is ticked, then AES-256-GCM encrypted under an Android
  Keystore key (ciphertext only in prefs, never plaintext
  in history/backup/log); session cookie memory-only;
  Logout clears remembered password + session. Cleartext
  is permitted at platform level only because the server
  host is user-entered (network security config cannot
  scope to dynamic hosts) and is gated by the in-app
  warning — see `docs/BBS-CLIENT.md` (EN+NL).
- Pure-Java `BbsClient` (HttpURLConnection, cookie jar,
  CSRF extraction, minimal JSON parser, no dependencies)
  with 28 new JVM tests (URL validation, CSRF parse, JSON
  escape/parse, login redirect classification, error
  mapping, reporter formatting). Radio BBS gateway over
  JL1 stays a later phase, noted in UI + docs, not built.

## v0.2.22 — testbuild only, shipped in v0.2.24 (2026-12-25)

- **Encryption key-set aligned with the fixed firmware**
  (field bug: entering a passphrase reset the radio during
  its 50000-round key derivation, then 0x50/0x65 timeouts,
  GATT status 8 and a reconnect/HELLO-retry storm followed).
  Firmware fix `4cb66b9d` derives **8192 PBKDF2-HMAC-SHA256
  rounds** (salt `JL1 payload encryption v1`, 32-byte key)
  in chunks and answers sub-op 4 immediately with
  `[enc_on][has_key][deriving][progress %]`; STATUS appends
  the same 4 bytes last (progress 100 when idle). The app
  now polls STATUS once a second showing
  "setting key in radio… %" until deriving clears, capped
  at 60 s, holds SUBSCRIBE-renew/LOG-poll/JL1-send traffic
  meanwhile, and never auto-retries or resends the
  passphrase — not on bad-frame, busy, timeout or
  disconnect — so the app can never re-trigger the reset.
  If the link drops mid-key-set, the app reconnects once via
  backoff and checks the radio ENC state, reporting whether
  the key was stored; retrying is manual. After a key-set
  timeout, traffic stays quiet for 30 s before that ENC
  check. One encryption config at a time (second tap
  refused, button disabled while setting). Older firmware
  that answers a bare `[0]` after deriving still completes.
  Shared test vector updated (passphrase `jungle-test-key`
  → key `5979f6df…50fac5`, ciphertext+tag
  `f40f14fdf2fee69275b3c8` + `18552bfdcf1b03d07d0ab449b1807a20`).
- ⚠ **Re-set old keys on both sides:** keys derived with the
  old 50000 rounds (app key and/or radio key set by an older
  build/firmware) no longer match keys derived now, even
  with the same passphrase. Re-set the same passphrase on
  **both** sides before using encryption.
- **Calmer reconnect/HELLO**: HELLO is 3 attempts × 5 s with
  1 s/2.5 s backoff (was 4 × 8 s), then one clean reconnect via
  the ladder instead of a half-open link; the backoff ladder
  only resets after a 30 s stable session (a ready-then-drop
  reset cycle keeps climbing: 2/5/10/20/30/60 s); duplicate
  disconnect callbacks can no longer schedule extra reconnects
  or tear down a fresh link (stale-GATT guard).
- **KDF iteration count** stays a single clearly-marked
  constant (`Jl1Crypto.PBKDF2_ITERATIONS`, now 8192).
  Audio-mode key derivation stays on a background thread (now
  named, one at a time, button disabled while deriving) and
  never blocks the UI.

## v0.2.21 — testbuild only, shipped in v0.2.24 (2026-12-25)

- **JL1 payload encryption** — Settings → Encryption (default
  OFF, with a prominent EN+NL warning: encrypted traffic may not
  be allowed on amateur/PMR/CB bands in many countries, checking
  local rules is the operator's responsibility, callsign stays
  readable, both sides need the same key, lost key = unreadable).
  Flag `0x10`, CHAT/CQ words only; header + readable
  callsign/grid prefix (`PD1XYZ JO22NC ` / `CQ PD1XYZ JO22NC `)
  stay clear. ChaCha20-Poly1305 (RFC 8439, pure Java for
  Android 7), PBKDF2-HMAC-SHA256 passphrase key (only the
  derived key is stored, never the passphrase), AAD binds
  src/dst/msg_id/kind, fresh nonce per message, retries reuse
  the same payload bytes. Single fragment, payload ≤ 120 bytes
  (firmware parity): too-long text is refused with a friendly
  message, never truncated. No/wrong key shows a
  **🔒 Encrypted message** bubble; ACK/routing unchanged;
  history stores decrypted text or the placeholder, never a key.
- **Audio mode** encrypts chat/CQ/Quick Send in the app with the
  app key (masked passphrase field, set/clear). **Monkey Talkie
  mode** keeps key+logic in the radio: Settings shows the radio
  ENC state from the STATUS extension (`enc_on`/`has_key`
  appended; older firmware = unknown), sets radio ENC/key via
  binary JL1 sub-op 4 (`[on][key_len][passphrase]`, key_len 0
  keeps the radio key) with confirmation, and never encrypts
  app-side. Decrypted text/placeholder arrive via the radio
  event log as before.
- Tests: RFC 8439 A.5 vector, shared app/firmware vector
  (passphrase `jungle-test-key`, nonce `00..0b`, PD1XYZ →
  19XX01, msg `0x1234`, kind 4, `héllo 🐒` →
  ciphertext+tag `61e7349c72f954576eadb2`
  `ea65737ee352bba8a4e47499e58969c0`), wrong-key/tamper/AAD,
  length cap, session ACK/retry-reuse, placeholder, sub-op 4
  bytes, STATUS ENC extension, bubble prefix stripping.

## v0.2.20 — testbuild only, shipped in v0.2.24 (2026-12-25)

- **Emoji / UTF-8 audit + fixes** — emoji and accented text
  now send cleanly over Bluetooth and Audio (the radio side
  accepts UTF-8 with a 64-byte composed on-air budget incl.
  identity/location; an emoji counts as 4 bytes, an accented
  letter as 2, and the radio screen shows '?' for emoji
  glyphs while chat bubbles here show the real emoji). No
  ASCII validation anywhere in the app. Quick Send template
  limit is byte-aware (max 48 UTF-8 bytes, editor explains
  the byte cost) so an emoji template cannot compose over
  the radio budget. Old-firmware refusal ("text must be
  printable ASCII") and too-long refusals now show a clear
  friendly message (update firmware / 64-byte limit) instead
  of the raw radio error. Character caps (CQ 240, history
  field, HELLO info) truncate on codepoint boundaries, so
  an emoji at the cut is dropped whole, never split into a
  lone surrogate. Tests cover exact BT payload bytes for
  emoji directed/CQ/long messages, friendly errors, the
  template byte limit, surrogate-safe caps, protocol
  reassembly with an emoji split across the 180-byte
  fragment boundary, and bubble display keeping emoji.

## v0.2.19 — testbuild only, shipped in v0.2.24 (2026-12-25)

- **Composer buttons swapped** — Send now sits right beside
  the text field with ⚡ Quick on the outside edge, and Quick
  hides while typing (text field focused / keyboard up) so
  the composer gets the full width. Send always stays
  visible; Quick returns when the keyboard closes or focus
  leaves the text field.

## v0.2.18 — testbuild only, shipped in v0.2.24 (2026-12-25)

- **Bluetooth link + long-message fixes** — multi-chunk GATT
  writes are frame-atomic with slower pacing for long frames
  (16 B/110 ms, retry 10 B/170 ms), bad-frame answers retry
  automatically slower (max 2) instead of refusing, sends queue
  (8 waiting, paced, duplicate taps coalesce, queued count in
  header), keepalive cannot interleave or starve, disconnect
  fails queued sends visibly, background/foreground-service
  starts guarded, reconnect watchdogs.

- **Conversation chips bar scrolls sideways** — the All
  messages / Channel / heard-station chips in Chats now sit in
  a horizontally scrollable bar at natural width instead of
  being squeezed and cut off on narrow screens. Unread badges,
  tap-to-open and long-press-to-clear are unchanged; the
  selected chip starts in view and a newly heard station's
  chip scrolls into view on arrival.
- **Quick Send next to Send** — a ⚡ Quick button beside the
  composer's Send button (Audio and Monkey Talkie mode alike)
  opens the 16 templates (favourite starred, edited slots
  marked) and sends the tapped one to the open chat: directed
  in a station chat (with ACK/green check), broadcast in
  Channel/All messages.
- **Editable Quick Send templates** — in the Quick Send tab,
  ✎ edits a slot's text (persisted on the phone, max 48
  characters because callsign/grid is composed around it on
  air, with a warning for long texts), with reset per slot and
  reset-all back to the stock 16. A slot still equal to its
  stock default keeps the template-index send (Bluetooth
  sub-op 3 / composed audio text); an edited slot sends as
  plain text — Bluetooth directed/broadcast sub-op with the
  radio composing its own identity (never an app callsign
  prepended), Audio mode composed "callsign + text" with the
  usual location append. A stock template tapped inside a
  directed chat also goes as plain directed text, because the
  index path cannot carry a destination.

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
