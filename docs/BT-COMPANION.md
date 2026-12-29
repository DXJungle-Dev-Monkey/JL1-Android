# JL1 over Bluetooth — Monkey Talkie companion (experimental)

Technical note: the wire protocol under the **Monkey Talkie**
connection is the Ferrite link protocol v1; that name only
appears in technical documentation like this page, never as
the connection name in the app.

JL1 Chat by [DX Jungle](https://dxjungle.nl) (Dev-Monkey) can talk to a
Monkey Talkie 950 Pro over Bluetooth instead of acoustically:
Settings → Connection → **Monkey Talkie (Bluetooth)**. Audio mode stays
the default. The Audio-mode PTT setting (Manual PTT / VOX with
lead-in delay, Settings → Modem) never applies here: in
Bluetooth mode the radio keys itself and no audio is played. Bluetooth mode is experimental, but connecting and
receiving were confirmed on real hardware on 2026-12-24: two JL1
messages decoded by the radio landed in the right chats, and
manual chat sending via the binary JL1 request below was
confirmed on hardware the same day (firmware testbuild +
v0.2.13). Production firmware
has no terminal commands (LINE_CMDS is bench-only), so there is no
`jl1` terminal command to wait for.

There is no custom companion framing anymore. The radio's BLE module is
a transparent UART bridge, and the app speaks the **real Ferrite link
protocol v1** — the same protocol Ferrite Console uses over cable and
Bluetooth (`crates/ferrite-core/src/link.rs` in the firmware).

## Transport

- RT-950 Pro BLE module, GATT characteristics `ff31` (control),
  `ff32`/`ffe1` (data), MTU 512 requested.
- The app enables notifications on `ffe1`/`ff32` and writes to the
  writable data characteristic (preferring `ffe1`) through a
  serialised write queue (`GattWriteQueue`): one GATT write
  outstanding, chunks of at most 20 bytes and at most MTU-3, a
  60 ms quiet gap after every chunk, write-with-response preferred,
  bounded retries for refused/failed writes — the module forwards
  in 20-byte pieces and drops bytes when flooded (firmware LINK-36:
  ~280 B/s at its 9600 baud resting rate; 30 ms pacing lost bytes
  on the bench, 40 ms lost none). MTU negotiation, service
  discovery and the notification descriptor writes complete in
  order before the Ferrite HELLO is sent.
- The stock programming protocol is not used.

## Ferrite link protocol v1 (as implemented in the app)

Framing: body = `type, seq, payload..., crc16`
(CRC-16/CCITT-FALSE, poly 0x1021, init 0xFFFF, little-endian),
COBS-encoded, terminated by `0x00`. Requests are types `0x01–0x7F`;
the radio answers each with `type|0x80`, the same seq, and a payload
starting with a status byte (0 ok, 4 refused, 5 not authorised,
7 busy, 9 invalid with reason text, …). Max payload 240 bytes.

Session flow in JL1 Chat (`FerriteLink.java` codec +
`FerriteClient.java` session, one request outstanding at a time):

1. **HELLO** (`0x01`) — payload: protocol version (1), 8 reserved
   bytes, client name (`JL1 Chat`). Answer: protocol, max payload,
   may-go-on flag, firmware version (length-prefixed), build byte,
   capability byte (bit 2 = terminal line commands, bench builds
   only; bit 3, value 8 = binary JL1 request below; value 16 =
   BBS frames, 32 = link fragmentation, 64 = read-state sync). The console
   shows both, and HELLO is retried a bounded number of times
   (max 4 attempts) when the radio answers bad-frame **or does not
   answer at all** (second-connect timeout, field log 2026-12-24) —
   a successful retry starts exactly one session/subscription.
2. **AUTH** (`0x04`) — only when HELLO says the session may not go on:
   the radio's PIN lock is on for Bluetooth. Payload is the PIN as
   ASCII digits (4–6), entered in Settings → Monkey Talkie. Wrong
   PINs count toward the radio's lockout, so the app never retries
   by itself.
3. **LOG_READ** (`0x40`) seed — payload: `before` u32 LE
   (`0xFFFFFFFF` = from newest), `most` u8. Answer: next sequence
   number u32, records held u16, count u8, then records newest-first.
   The app seeds its position from this so old log entries are not
   replayed into Chats, then polls every 15 s as a fallback.
4. **SUBSCRIBE** (`0x50`) with mask `SUB_LOG` (8) — the radio pushes
   **EVENT** frames (`0x51`, kind 5) with each new event-log record.
   Renewed every 8 s (events stop after 10 s of silence).
5. **JL1** (`0x65`, answer `0xE5`) — binary JL1 send/CQ/quick/status,
   only when HELLO caps bit 8 is set; see "Sending" below.
6. **CMD** (`0x31`) / **MORE** (`0x32`) — terminal command lines, the
   same commands the radio terminal runs, **bench firmware builds
   only** (LINE_CMDS cap). Answer: status, more-flag, output text;
   the app follows MORE until the output is complete. The Settings
   terminal console uses this directly (try `help`, `slot`, `ui`);
   on production firmware it explains instead of sending.

### Event-log records and JL1

One record: seq u32, seconds-ago u32, source u8, slot u8, flags u8
(1 unread, 2 has position, 4 long head, 8 continuation part with the
part number in bits 4–5), frequency u32 (10 Hz units), id u32, x u16,
y u16, optional latitude/longitude i32 each (degrees × 1e7), then
name and text, each length-prefixed. All little-endian.

JL1 is source **9**. For JL1 records, name is the sender identity and
text is the display text the firmware built:

- directed chat: `SRC > DST: text` (example: `PD1XYZ > 19XX01: QRV JL1`)
- broadcast chat: the plain text
- CQ: `CQ text`, HELLO: `HELLO text`
- ACK: `ACK SRC > DST msg N`
- multi-fragment messages carry a `[Part i/n] ` prefix; texts longer
  than one record continue in part records, which the app appends to
  the head message.

The app puts these in Chats, All messages and Stations exactly like
acoustically decoded traffic (directed-to-you opens the peer chat,
everything else lands in the channel), feeds PSK Reporter, and logs
every record raw in the console. Note the radio itself ACKs directed
JL1; the app does not. An ACK record never becomes a chat bubble:
since v0.2.15 it puts the green check on the matching sent directed
bubble (see "Identity in the radio + ACK check" below).

## Screen off: foreground service + auto-reconnect (v0.2.9)

Connecting starts a foreground service (type `connectedDevice`,
started from the user's tap in the foreground) with a quiet
persistent notification: ape icon, *"JL1 Chat — Monkey Talkie
connected"*, status, unread count, tap opens the app, **Disconnect**
action. It keeps the process — and with it the BLE connection and
Ferrite session — alive while the phone screen is asleep. A partial
wake lock is held only while connected: the SUBSCRIBE renew must run
every 8 s (pushes stop after 10 s of silence) and Doze would defer
that timer past expiry, silently missing messages. The lock is
released on disconnect, mode switch, or closing the app. Audio mode
never starts the service.

If the link drops unexpectedly (radio off, out of range) the app
reconnects by itself with backoff (2 s, 5 s, 10 s, 20 s, 30 s, then
60 s), status visible in Settings and on the notification. It only
reconnects a link that was once ready, never after a manual
disconnect, and a refused radio PIN is never retried automatically
(only the user saving a PIN tries once — lockout protection). New
messages while the screen is off update the unread badge and the
notification count, without sound.

Battery optimisation: Settings → Monkey Talkie shows whether JL1
Chat is exempt and links to the system battery settings (the list,
no special permission). Honest limits: Doze is handled by the wake
lock, but aggressive OEM battery killers, force-stop, or swiping
the app away can still kill the background link — reconnect from
Settings then. Keeping the link open costs some battery (CPU mostly
idle, BLE low-rate); Disconnect stops it completely.

## Bluetooth write corruption fix (v0.2.12)

Field report 2026-12-24: HELLO and CMD frames arrived garbled at
the radio, which answered each with a bad-frame reply (type 0x80,
seq 0 — `FrameError{ty:0,seq:0}` in the firmware) and the app
timed out, while receiving had worked. Causes in the app: preferred
write-without-response, 30 ms chunk pacing that a fresh write could
bypass, ignored write status, a refused write that was logged as
"retrying" but never retried, MTU request and service discovery
fired back-to-back, and HELLO queued before the CCCD writes
finished. Fixed by the serialised paced write queue above, a
serialised connect sequence, and a bounded HELLO retry (max 4) on
a bad-frame answer with a clear console line. This fix is about
frames arriving intact at all; v0.2.13 also retries HELLO on a
plain timeout and sends JL1 binary (below).

## Message routing + received sound (v0.2.11, identity v0.2.15)

Since v0.2.15 the extended STATUS answer carries the radio's
identity, so "directed to my radio" is recognised exactly when
the firmware reports it; while the identity is unknown (older
firmware) routing stays generous by design: every JL1 log entry
lands in All messages; a directed message groups under the
sender's chat (auto-created with its station and picker chip);
traffic not addressed to our identity also appears in Channel
labelled "to DST". ACK entries are not bubbles at all (green
check on the sent message, below). A short notification sound
plays for received messages (Settings toggle, default on;
silent mode / Do Not Disturb respected; ACKs and own identity
quiet; catch-up batch beeps at most once), including with the
screen off while the foreground service holds the connection.

## Auto-connect + catch-up (v0.2.10)

The last connected Monkey Talkie is remembered (name + address in
prefs). Starting the app in Monkey Talkie mode reconnects it
automatically, foreground service included; the status shows in
Settings and on the notification. A manual Disconnect is respected
for that app session — the next app start connects again — and
**Forget this Monkey Talkie** in Settings clears the remembered
radio. Scanning and connecting another radio replaces it (and
resets the catch-up position below, since another radio's log
sequence means nothing here).

Catch-up: the app persists the newest event-log seq it processed
(the log cursor). On reconnect, the LOG_READ seed window delivers
entries newer than that, oldest first, instead of seeding past
them — messages logged while disconnected land in Chats. Since
v0.2.40, when more was missed than one window holds, the app
pages older LOG_READ windows (`before` = oldest seq collected)
and delivers the batch oldest first, bounded at 128 records;
records older than that bound or than the radio log's own
retention are gone (the radio log is the source). LOG_READ
answers are payload-bounded (240 B), so a page of long records
holds fewer than 8 — paging therefore stops on the cursor, the
bound, or the oldest record the log still holds (`topSeq - kept`),
never on a short page alone. On the very first connect there is
no resume position and history is not replayed. If the log was
cleared on the radio (top seq went backwards), the cursor resets
to the new top and the newest window is reconciled through the
normal dedupe (see read-state sync below) instead of being
seeded past.

Two protocol details matter here (regression in v0.2.9, fixed in
v0.2.10): the 8 s SUBSCRIBE renew must carry the RENEW flag
(payload `[mask, 0, 1]`), or the radio starts a fresh subscription
and its log cursor jumps to the newest entry, skipping unpushed
messages; and stale Android GATT callbacks from a previous
connection attempt must be ignored, or a late disconnect callback
tears down the healthy session.

## Sending: binary JL1 request (v0.2.13)

Hardware test 2026-12-24 (v0.2.12): HELLO ok (Ferrite v0.9.18,
protocol 1, caps `0x0`), event-log subscribe and receiving worked,
sending was refused because LINE_CMDS was missing — terminal
commands are bench-only by design. So sending is a binary Ferrite
link request, not a terminal command. Fixed wire spec, shared with
the Monkey Talkie firmware:

- Request type **JL1 = `0x65`**, answer **`0xE5`**, answer payload
  starts with a status byte (0 ok, 4 refused, …).
- **HELLO caps bit 8** (`CAP_JL1`) means the radio supports it.
- Request payload: sub-op u8, then per sub-op:
  - `0` status — no more bytes
  - `1` send directed — `[dst_len u8][dst][text_len u8][text]`
  - `2` CQ broadcast — `[text_len u8][text]`
  - `3` Quick Send — `[index u8, 1–16]`
- Answers: send/CQ/quick success `[0][msg_id u16 LE]`; refusal
  `[4][reason UTF-8]`; status success
  `[0][state u8: 0 off, 1 decoder on, 2 tool open]
  [freq, 10 Hz units, u32 LE][heard u16 LE][last_len u8][last]`,
  then optionally appended (identity in the radio, v0.2.15):
  `[identity_len u8][identity][grid_len u8][grid]
  [loc_mode u8: 0 Off, 1 Grid, 2 Grid+GPS][has_pos u8]
  [lat i32 LE, degrees × 1e7][lon i32 LE, only when has_pos]`.
  Older firmware ends after `[last]`; the app parses the
  extension optionally and shows "identity unknown — update
  radio firmware" instead of guessing.

In the app every send entry point goes through one route
(`SendRouter`, v0.2.14): Chats directed = sub-op 1,
channel/CQ/HELLO/beacon = sub-op 2 (there is no HELLO sub-op; a
HELLO/beacon goes as CQ broadcast text), Quick Send (favourite
and templates) = sub-op 3 with the template index (the radio
builds the message with its own callsign, like on-radio Quick
Send; the bubble shows the template only, honestly). Since
v0.2.15 the text in sub-ops 1/2 is plain user text only — just
"CQ" / "HELLO" for those buttons, the typed text for chat; the
app appends no callsign, grid or GPS and the radio composes
the on-air text from its own identity (below). The beacon
is a Stations-tab toggle: HELLO immediately, then every
5 minutes (JungleLink Studio's default), stopping on toggle-off,
disconnect, mode switch or a refused/impossible send, never
double-sending. Success shows "queued · msg id N" and a refusal
shows the radio's reason — since v0.2.14 in the header status
and a toast wherever you tapped, not only in a Channel bubble
(the field bug that made Quick/CQ/HELLO look dead off the Chats
tab), plus the bubble and console. In Monkey Talkie mode the
scope + waterfall panel is hidden and no microphone capture
runs; received retransmissions dedupe to one bubble with a ×N
count (see CHANGELOG v0.2.14). Bubbles show only the clean
message (`MessageDisplay` strips the callsign/grid/GPS system
info for display; the wire text and PSK reporting keep it),
with sender/grid/GPS/distance/time/ACK status behind a tap;
tapping a station or station chip opens its directed chat
with the composer focused (`StationTap`), and the composer
stays above the on-screen keyboard (`adjustResize` + IME
insets, `KeyboardInsets`). The
status sub-op runs once after connect (console line: decoder
state, frequency, heard count, last heard), from the **JL1
status** button, and by typing `jl1 status` in the terminal
console. Typing other `jl1 …` lines explains the binary path
instead of sending a terminal command.

Old firmware (no caps bit 8): receiving and subscribing are
unchanged; sending says "Update Monkey Talkie firmware to send
via Bluetooth" in the chat status and console, and nothing is
sent. The terminal console still works fully on bench builds with
LINE_CMDS (including a bench `jl1` command when the binary cap is
absent).

## Identity in the radio + ACK check (v0.2.15)

In Monkey Talkie mode the identity lives in the radio. There is
no configurable app callsign, grid or send-location setting in
that mode — those fields are hidden, the stored Audio-mode
values stay untouched, and Settings shows the radio identity
read-only (callsign, grid, send-location mode, position) from
the extended STATUS answer above, also in the header/console
status line after connect. Change identity on the radio:
callsign MENU 0 8 6 1, send location MENU 0 4 7 7, fixed
position MENU 0 6 9. Older firmware without the extension:
"identity unknown — update radio firmware", sending/receiving
unchanged, routing falls back to the app callsign. Routing,
is-for-me, own-echo, PSK Reporter monitor identity/grid and
distance origin use the radio identity when known.

An ACK is never a separate chat bubble (`AckTracker`, Bluetooth
and Audio, directed chat and All messages alike). The sent
directed bubble shows "… waiting ACK", then a green ✓ when the
ACK lands — matched by destination station + message id (the
queue answer's id and the log's `ACK SRC > DST msg N`), else
the oldest still-pending message to that station — or the
refusal/failure reason on the bubble. Duplicate ACKs dedupe;
an ACK for an unknown/old message or addressed to another
station is a console note only, with no unread badge and no
sound. Bubble tap-details show ACK status and time.

## Station identity: APRS-style SSID (v0.2.25)

DX Jungle adopts the APRS SSID numbering convention so one operator
never has duplicate calls: a station identity is
`CALL[-SSID][@username]`, SSID **0..15**, fictional examples
`PD1XYZ-7` / `19XX01-7`. The Monkey Talkie handheld is
**-7** by default (firmware setting; SSID 0 = the bare
callsign, canonicalised away: `PD1XYZ-0` → `PD1XYZ`,
`PD1XYZ-07` → `PD1XYZ-7`; SSID above 15 is invalid).
Proposed DX Jungle SSID use (convention, not a hard rule):
**0** home station / bare call, **7** handheld, **9**
mobile, **10** gateway / BBS / internet bridge, **11**
repeater, 1–6/8/12–15 free for other stations of the same
operator. In Monkey Talkie mode the radio identity from the
extended STATUS answer is shown exactly as the station
identity (`Radio identity: PD1XYZ-7 …`); in Audio mode the
Settings callsign accepts a bare call or `CALL-SSID`
(validated, never forced).

Back-compatibility rules (app, firmware and site repeater
share these):

- `PD1XYZ` and `PD1XYZ-7` are **separate stations** with
  separate station-list entries and chats. That is the
  point: no duplicate calls.
- A directed message to the **bare call** still reaches the
  SSID station (`PD1XYZ` → the `PD1XYZ-7` handheld counts as
  addressed-to-me, legacy senders), and an ACK from
  `PD1XYZ-7` confirms a message sent to `PD1XYZ` (and a
  legacy bare ACK confirms a send to `PD1XYZ-7`).
- A message to a **different SSID** (`PD1XYZ-9` heard by
  `PD1XYZ-7`, or `PD1XYZ-7` heard by the bare home station)
  is another station of the same operator: visible as
  overheard traffic, never claimed or ACKed by me. Own echo
  is exact-station only; the home station heard by the
  handheld is not echo.
- Same-operator tolerance applies only where it cannot
  merge stations: echo/RP/text-dedupe matching (a repeat
  naming `PD1XYZ` matches the bubble sent as `PD1XYZ-7`).
- Text prefixes carry the full station identity:
  `CQ PD1XYZ-7 JO22NC`, `PD1XYZ-7 QRV VOICE JO22NC` parse
  for heard stations, distance and the clean bubble.
- Ext-trailer identities are always full `CALL-SSID`:
  ORIGIN, LAST_RELAY, PATH and GATEWAY never strip the SSID.
- **PSK Reporter gets the bare callsign**, receiver and
  heard sender alike: the PSK callsign fields identify the
  licensed operator, and reporting `PD1XYZ-7` would create a
  separate pseudo-station next to `PD1XYZ`, splitting the
  operator's spots. Heard `PD1XYZ-7` is accepted and
  reported as `PD1XYZ` with the originator's grid; the app
  itself keeps the stations separate.

## ACK retries + message history (v0.2.17)

Directed messages send at most **3 attempts** by default
(Settings → ACK retries picks 1–5, persisted; `AckRetry`).
In Audio mode the bubble shows "attempt x/N · waiting ACK ·
next try in … s", then a distinct gave-up state with a manual
**Send again** in the bubble details; a late ACK still turns
a gave-up bubble into the green ✓. In Monkey Talkie
(Bluetooth) mode the radio queues, transmits and waits for
the ACK itself, so the app never resends on a timer there
(no double sending against the firmware): the bubble shows
the radio waiting time and Send again stays a manual choice.

Sent and received messages persist on the phone
(`MessageHistory`, app-private file, bounded at 1000
messages / 300 per chat) and return after an app restart
with ACK state, ×N count and unread flags. Long-press a
bubble to delete a message (Undo bar), clear a whole chat,
or clear everything in Settings → Message history. A message
still waiting for its ACK when the app stopped returns as
"ACK unknown (app restarted)"; a late ACK with the exact
message id still turns it into the green check.

The matching Monkey Talkie firmware is JL1 Chat Edition
v1.0.20, in the web flash tool:
https://dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro/

## Encryption: key in the radio (v0.2.24, hardware-verified)

Payload encryption (flag `0x10`, ChaCha20-Poly1305, readable
callsign/grid prefix — see README) follows the identity rule:
in Monkey Talkie mode the **key and logic live in the radio**
and the app never encrypts app-side. The key is
PBKDF2-HMAC-SHA256(passphrase UTF-8, salt
`JL1 payload encryption v1`, **8192 rounds**, 32 bytes) —
aligned with firmware fix `4cb66b9d`, which derives in chunks
so the MCU watchdog stays fed. ⚠ A key set with an older
build/firmware (50000 rounds) no longer matches: re-set the
same passphrase on **both** sides.

Wire format (shared spec, also for Codex/Studio): flag
`0x10`, payload `[prefix_len u8][readable callsign/grid
prefix][nonce 12][ciphertext][tag 16]`, ChaCha20-Poly1305
IETF (RFC 8439), fresh random 12-byte nonce per message
(ARQ retries reuse the identical payload bytes), AAD =
`"JL1ENC1" || src || 0x00 || dst || 0x00 || msg_id u16 BE ||
kind u8` (kind = frame type, CHAT 4 / CQ 5; src/dst are the
exact header identities, `*` for broadcast). A relay
ext-trailer (below) sits after ciphertext+tag, is stripped
before decryption and is not part of the AAD. Shared test
vector: `tests/Jl1Test.java` `encryptionTests()` (passphrase
`jungle-test-key`, 8192 rounds) — change app and firmware
together or not at all.

Settings → Encryption shows the radio ENC state from the
STATUS answer extension (`[enc_on u8][has_key u8]
[deriving u8][progress u8 %]` appended after the
identity extension; progress 100 when idle; older firmware
sends only the first 2 bytes or nothing, and the app shows
"unknown" rather than guessing). Newer firmware appends
one more byte after ENC progress: `[jl1 tx-status u8]` —
0 idle, 1 sending, 2 sent ok, 3 failed/dropped, 4 acked —
the radio's last JL1 TX outcome. The app polls it after a
BBS fragment is accepted into the TX queue, so "queue
accepted" (link STATUS_OK), "really transmitted" (2),
"failed in the radio" (3) and "gateway ACK seen" (4) are
reported as separate stages; older firmware without the
byte is reported as such, never guessed. On small-MTU
links (MTU < 100, e.g. 23) BBS fragments shrink to
32 bytes and multi-chunk link frames use an XL GATT
profile (20 B chunks at 70 ms pace, slow retry 120 ms,
callback gap 30/50 ms — tightened 2026-12-26 evening:
250/350 ms pacing pushed 3-chunk frames past the BT
module/stack partial-frame window and every one
bad-framed) — field 2026-12-26: an ~86-byte BBS link
frame at MTU 23 garbled over Bluetooth on every attempt
(bad-frame 0x80, nothing queued, no TX). and can change it with binary
JL1 sub-op 4: `[4][on u8][key_len u8][passphrase UTF-8]`,
where `key_len 0` keeps the key already in the radio (toggle
only). Sub-op 4 answers immediately with
`[status][enc_on][has_key][deriving][progress %]`; while
`deriving=1` the app polls STATUS once a second showing
"setting key… %" until deriving clears (60 s cap), holding
renew/log-poll/JL1-send traffic meanwhile. The passphrase is
never auto-retried or resent — not on bad-frame, busy,
timeout or disconnect; after an interruption the app checks
the ENC state and reports the verdict instead. Setting a key
asks for confirmation first; the passphrase travels over the
paired Bluetooth link only, the radio stores only the derived
key, and the app does not store the passphrase. After every
change the app re-reads STATUS and shows the radio's own
state. Received decrypted text — or the 🔒 Encrypted message
placeholder when the radio has no matching key — arrives
through the event log as before and shows as a locked bubble.
The app key (Audio mode) is not used in this mode. ⚠ Encrypted
traffic may not be allowed on amateur/PMR/CB bands in many
countries; checking local rules is the operator's
responsibility (full EN+NL warning in the app and README).

## BBS via radio frames (v0.2.25, Monkey Talkie mode)

JL1 BBS-via-radio (public JungleBBS room through a gateway
station, docs/BBS-CLIENT.md) needs arbitrary JL1 frame types
(0xB request / 0xC response / 0xD transport ACK) through the
radio, which sub-ops 0–4 cannot express. Since v0.2.25 the
**BBS tab exists only in Monkey Talkie (Bluetooth) mode** —
hidden in Audio mode, switching to Audio while on it returns
to Chats — and BBS via radio runs over this Bluetooth route
(the internet login/grants section lives in the same tab).
Firmware without the extension is never sent these bytes:

- HELLO caps bit **16** (`CAP_JL1_BBS`) advertises support.
- Binary JL1 **sub-op 5**: `[5][kind u8 0xB/0xD][dst_len][dst]
  [msg_id u16 LE][frag_idx][frag_count][flags][payload_len]
  [payload ≤ 64]`. The radio builds the frame with its own
  callsign as source (identity stays in the radio), queues it
  on the bounded TX path like directed chat, and answers
  `[0][msg_id u16 LE]` or a refusal reason. ENC on must refuse
  (public room). Fragmentation/ARQ (64-byte fragments, window 1)
  lives in the app (`BbsRadio.Transport`); the gateway accepts
  any fragment size up to 180.
- SUBSCRIBE mask bit **128** (`SUB_BBS`) asks for **EVENT kind
  9** pushes: `[9][raw JL1 frame bytes]` for every decoded
  0xC/0xD frame addressed to the radio. The radio itself ACKs
  directed 0xC fragments with 0xD (bitmap, as chat), so the app
  never ACKs over Bluetooth. BBS frames must not become chat
  bubbles or event-log chat; a short log line is fine.
- Without caps bit 16 the app shows "This Monkey Talkie
  firmware is too old for BBS via radio: update it to a JL1
  Chat Edition with JL1 BBS frames (caps bit 16)" and sends
  nothing. ENC on in the radio likewise refuses with a clear
  message before anything is sent (public room).
- The terminal shows one shared state vocabulary
  (○ Disconnected / ◐ Connecting / ● Connected / ◐ Waiting /
  ⚠ Timeout) with gateway + session; MORE is only enabled
  when the gateway said a next part exists, BYE disconnects.

## JL1 link fragmentation (v0.2.35)

The Bluetooth module path probabilistically corrupts
multi-chunk frames over 40 B on the wire: 2-chunk frames
(≤40 B) essentially always succeed, a 49 B 3-chunk frame
failed 5/5 attempts at every pace (field 2026-12-26). The
structural fix is app-side fragmentation so no wire frame
exceeds 40 B:

- HELLO caps bit **32** (`CAP_JL1_FRAGMENT`, caps `0x38`
  with JL1+BBS) advertises support. Without the bit the app
  sends whole frames exactly as before.
- With the bit, any JL1 request (type `0x65`, every sub-op:
  directed/CQ/quick/ENC-set/BBS frame) whose wire frame
  would exceed 40 B is split in the common send path into
  **sub-op 6** fragments: `[6][frag_id u8][index u8]
  [count u8][slice...]`, 28 B slices (38 B wire frames
  including type/seq/CRC/COBS/delimiter). Slices
  concatenate to the original JL1 request payload
  (`[sub_op][body...]`); `frag_id` increments per
  fragmented request (u8 wrap). Firmware bounds: count
  2..16, slice ≤64 B, total ≤240 B.
- Fragments go sequentially, ack-gated: each non-final
  fragment is answered in the normal JL1 answer format
  `[link status 0][6][frag_id][index][frag status]`
  (frag status 0 = stored, 2 = error — error aborts the
  send with a clear message) and the next fragment waits
  for that ack.
  Bad-frame or ack timeout (3 s) retries only that
  fragment, frame-atomic on the slow profile (20 B chunks,
  pace 70 ms normal / 120 ms slow, unchanged), bounded
  like the existing bad-frame retries; duplicate/stale
  acks are tolerated. The final fragment returns the real
  JL1 answer in the normal format (queued msg id, refusal,
  ENC state), handled exactly as an unfragmented answer; a
  duplicate final fragment returns the radio's cached
  answer, so retrying it cannot re-execute. A `STATUS_BUSY`
  answer restarts the whole request under a fresh
  `frag_id` (the cached busy answer would repeat
  otherwise).
- Console: `debug: JL1 fragmented into N link frames
  (<=40 B each)` per fragmented send.

- Split composer messages (v0.2.38, hardened v0.2.39):
  parts are offered strictly one at a time — part N+1
  only after the radio accepted part N, paced on part
  N's estimated airtime. A busy/transient refusal (radio
  still transmitting / in its ACK cycle; not queued, so
  retrying cannot duplicate) parks the request in the
  send queue ahead of later sends but behind the subscribe
  renew, retrying automatically for ~5.5 minutes with a
  10 s backoff cap; bad-frame retries for chat sends and
  a full app send queue wait the same way. Only a dropped
  connection, a definitive refusal, or the full budget
  surfaces a Resend, on that part alone; waiting parts
  then continue automatically after it.
- Long log messages (head + continuation parts) re-run the
  relay/echo merge when the completed text arrives, so a
  `[via CALL h1]` annotation carried in a continuation part
  merges into the original row (↻ via detail) instead of
  leaving a duplicate row with raw grid/via text.

## Relay ext-trailer + RP repeats (v0.2.25)

Multihop repeating lives in headers now, not only in text.
Flags: `0x20` RELAYED, `0x40` EXT_TRAILER, `0x80` reserved.
The trailer sits at the END of the payload:
`[core][ext_body][ext_len u8][0x4A 'J'][0x58 'X']`, where
`ext_len` is the total trailer length including the length
byte and magic. `ext_body = [version=1][hop_count]
[hop_limit][TLVs]`, TLV = `[type][len][value]`: 1 ORIGIN,
2 LAST_RELAY, 3 PATH (length-prefixed identities, max 4),
4 ORIGIN_MSG u16 BE, 5 GATEWAY, 6 SESSION_BINDING (opaque),
7 RX_SNR i8, 8 FREQ_HZ u32 BE, 9 TIMESTAMP u32 BE, 10 ROLE
bits (0 repeater, 1 gateway, 2 BBS, 3 internet-bridge).
Unknown TLVs are skipped on parse and preserved verbatim on
forward. The parser validates flag + magic + length +
version; an invalid trailer means the whole payload is
ordinary core — never a crash, never a silent strip. With
ENC the trailer sits after ciphertext+tag, is stripped
before decryption and is not in the AAD. A repeater keeps
src/dst/kind/session/msg_id/frag and the core byte-identical
and only appends/updates the trailer, so relay copies dedupe
on src+dst+kind+msg_id+frag+hash(core): no second bubble, no
extra unread/sound, the existing (or own sent) bubble gains
↻ + count + via, with hop/path behind the tap. BBS frames
keep their header + raw trailer untouched through the app
transport. Implementation: `Jl1Ext.java`, unit-tested
(roundtrip/invalid/ENC-strip/dedup).

Legacy text repeats still work: `RP -- PD1XYZ-7: text`
(also `RP:`, `[RP]`, `RPT de` variants, fictional calls)
from a repeater matches the original bubble on origin +
normalised text and marks it ↻ instead of duplicating it; a
repeat whose original was never heard shows once,
attributed to the origin, marked ↻ (`RpRepeat.java`).

**Originator rule (hard client rule):** a repeated/relayed
message is plotted on its **originator** — ORIGIN header
identity, or the origin inside legacy RP text — in the
station list, heard list, chat peer, distance and PSK
Reporter spot (originator grid), never on the repeater
(frame sender for legacy RP, LAST_RELAY/PATH for headers).
The repeater appears only in the bubble's ↻ relay details
(`↻ via 19XX01`, hop/path, repeat SNR): no own chat/chip,
no heard entry, no PSK spot from a repeat. A directed
repeat keeps its destination: `RP -- PD1XYZ-7 > 19XX02-7:
…` via repeater `19XX01` lands in the directed chat with
`PD1XYZ-7`, counts as addressed-to-me (bare-call alias
included), and reply/ACK go to the originator. A relayed
copy may refresh the originator's last-heard with a
`↻ via` marking, but never overwrites the originator's
direct SNR/distance with the repeater's RF path. The one
exception: a repeater with its **own** HELLO beacon, CQ or
chat is a station in its own right, plotted on its own
beacon/messages with its own grid, independent of repeats.

Honest limit: over Bluetooth the event log carries rendered
text, so ext-trailer hop detail for chat is only as rich as
what the firmware renders (RP text included); the raw-frame
path (audio decoder, BBS EVENT kind 9) carries full headers.

## Read-state sync (v0.2.40, caps bit 64, firmware v1.0.20)

Seen means really seen: BLE delivery alone never makes a message
read. A message is seen when the operator sees it in the app —
app in the foreground, Chats tab, and the chat it belongs to
(All messages, its directed chat, or Channel for overheard
directed traffic) open; a message arriving while that chat is
already open is seen at once. Only then does the app tell the
radio, so the radio's red unread lamp goes out. The other way
round, a record read in the radio's event log comes back with
the LOG_UNREAD flag (record flags bit 1) cleared — in EVENT
pushes, the seed/catch-up windows and the 15 s LOG_READ poll —
and the app badge clears. Own sent messages, ACK records and
relay/RP duplicates never become unread.

Wire spec (shared with the Monkey Talkie firmware):

- HELLO caps bit **64** (`CAP_JL1_READ_SYNC`) advertises support.
  Without it the app never sends sub-op 7, shows no error, and
  read state stays local exactly as before.
- Binary JL1 **sub-op 7**: `[7][count u8 0..16][seq u32 LE x
  count]`, seq = event-log seq (`LogRecord.seq`; a long message
  queues its head + continuation part seqs). Count 0 is a query.
- Answer after the status byte: `[marked u8][jl1_unseen u16 LE]
  [log_top_seq u32 LE]`, logged in the console as
  `read-sync ok · marked N · M unseen on radio · log top T`.
- Batches ride the normal JL1 queue at the lowest priority
  (behind session, subscribe renew, sends, CMD/status and the
  log poll — bookkeeping never displaces a message or lapses
  the subscription). A full 16-seq batch is 66 payload bytes
  and link-fragments (caps bit 32) like every JL1 request;
  without fragmentation batches cap at 7 seqs so the wire
  frame stays inside the reliable 40 B size. Marking is
  idempotent, so a lost answer is resent later: bounded
  retries (30 s spacing, at most 5, then the next
  seen/reconnect trigger), never a storm, never a UI error.

Persistence and reconciliation (both restarts):

- Per-message unread flags live in the persistent history
  (with the message's log seqs), pending-seen seqs persist in
  prefs (bounded at 256, oldest dropped), and the log cursor
  persists as before — an app restart keeps badge, pending
  sync and cursor, and the next ready session flushes pending
  and catches up without duplicates.
- Locally seen (pending or confirmed) always wins over a radio
  flag that still says unread: a seen message is never
  resurrected. Radio flag cleared wins over a local unread.
  Radio flag set + locally unknown/unseen = unread.
- Radio log reset (top seq went backwards, or another radio):
  seqs may be reused for other messages, so dedupe keys on
  seq + sender + normalised text, never seq alone — a reused
  seq carrying a different message shows as new and unread,
  the stale seq leaves the old bubble and the pending set, and
  all pending seqs are dropped at the reset signal so they can
  never mark the wrong record read. Local read state itself is
  kept. An exact-wrap reset (top seq lands exactly where the
  cursor expects) is undetectable from seqs alone.
- Connecting, subscribing and renewing are unchanged (HELLO,
  seed, subscribe, RENEW flag): read-sync never retunes the
  radio or moves its decoder slot.

Honest limits: reverse sync sees flag changes only for records
that come back through a window (seed/catch-up/poll newest
entries, duplicate pushes) — reading a much older message on
the radio clears the app badge only once that record is in a
window again. Whether the firmware counts unseen per record
(head + parts) or per message shows in the console's
marked/unseen numbers during the hardware round.

## Honest limits

- Connecting, receiving and manual chat sending are confirmed
  on hardware (2026-12-24); the v0.2.14 feedback/beacon/scope/
  dedupe/clean-bubble/station-tap/keyboard fixes and the
  v0.2.15 identity-in-the-radio + ACK check (needs the matching
  firmware that composes identity/grid and answers the extended
  STATUS) await their hardware round.
  Known Ferrite pushes and late/duplicate answers (slow Bluetooth
  link) are ignored quietly; only truly unknown frame types appear in
  the console, as a `debug:` line with the type in hex.
- Receiving works with today's firmware (event log is already
  there); sending needs firmware with HELLO caps bit 8 (binary
  JL1).
- The JL1 decoder must be enabled on the radio (MENU 0 4 7) and the
  radio decides frequency/slot — the app does not retune it.
- Bluetooth throughput is low (~280 B/s resting rate); the console and
  log pushes are sized for that.

Credits: DX Jungle / Dev-Monkey — https://dxjungle.nl
