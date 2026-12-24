# JL1 over Bluetooth — Ferrite link companion (experimental)

JL1 Chat by [DX Jungle](https://dxjungle.nl) (Dev-Monkey) can talk to a
Monkey Talkie 950 Pro over Bluetooth instead of acoustically:
Settings → Connection → **Monkey Talkie (Bluetooth)**. Audio mode stays
the default. Bluetooth mode is experimental, but connecting and
receiving were confirmed on real hardware on 2026-12-24: two JL1
messages decoded by the radio landed in the right chats. Sending still
waits for the firmware `jl1` terminal command below.

There is no custom companion framing anymore. The radio's BLE module is
a transparent UART bridge, and the app speaks the **real Ferrite link
protocol v1** — the same protocol Ferrite Console uses over cable and
Bluetooth (`crates/ferrite-core/src/link.rs` in the firmware).

## Transport

- RT-950 Pro BLE module, GATT characteristics `ff31` (control),
  `ff32`/`ffe1` (data), MTU 512 requested.
- The app enables notifications on `ffe1`/`ff32` and writes to the
  writable data characteristic (preferring `ffe1`), in 20-byte chunks
  paced through the GATT write callback — the module forwards in
  20-byte notifications and drops bytes when flooded (firmware
  LINK-36: ~280 B/s at its 9600 baud resting rate).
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
   capability byte (bit 2 = terminal line commands).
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
5. **CMD** (`0x31`) / **MORE** (`0x32`) — terminal command lines, the
   same commands the radio terminal runs. Answer: status, more-flag,
   output text; the app follows MORE until the output is complete.
   The Settings terminal console uses this directly (try `help`,
   `slot`, `ui`).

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
acoustically decoded
traffic (directed-to-you opens the peer chat, everything else lands in
the channel), feeds PSK Reporter, and logs every record raw in the
console. Note the radio itself ACKs directed JL1; the app does not.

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

## Message routing + received sound (v0.2.11)

The Ferrite HELLO does not carry the radio's callsign, so the app
cannot tell "directed to my radio" from "directed to a third
station" when DST differs from the app callsign. Routing is
therefore generous by design: every JL1 log entry lands in All
messages; a directed message groups under the sender's chat
(auto-created with its station and picker chip); traffic not
addressed to the app callsign also appears in Channel labelled
"to DST". ACK entries appear in All messages and the peer chat
too. A short notification sound plays for received messages
(Settings toggle, default on; silent mode / Do Not Disturb
respected; ACKs and own callsign quiet; catch-up batch beeps at
most once), including with the screen off while the foreground
service holds the connection.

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

Catch-up: the app persists the newest event-log seq it showed.
On reconnect, the LOG_READ seed window (newest 8 entries) delivers
entries newer than that, oldest first, instead of seeding past
them — messages logged while disconnected land in Chats. On the
very first connect there is no resume position and history is not
replayed. If the log was cleared on the radio (top seq went
backwards), the position resets and history is not replayed either.

Two protocol details matter here (regression in v0.2.9, fixed in
v0.2.10): the 8 s SUBSCRIBE renew must carry the RENEW flag
(payload `[mask, 0, 1]`), or the radio starts a fresh subscription
and its log cursor jumps to the newest entry, skipping unpushed
messages; and stale Android GATT callbacks from a previous
connection attempt must be ignored, or a late disconnect callback
tears down the healthy session.

## Sending: proposed firmware `jl1` terminal command

The firmware terminal has **no JL1 command yet** (verified in
`crates/ferrite-app/src/term/`). The app side is ready against this
proposed command, to be implemented in the firmware terminal
(`term/cmd.rs`) on top of the existing JL1 send path
(`App::jl1_send`-style queueing, same checks as Quick Send / free
text: callsign set, decoder slot available, TX windows/power rules):

```
jl1 send <dst> <text...>   directed chat to <dst> (ACK expected)
jl1 cq <text...>           broadcast/CQ text
jl1 quick <01-16>          send a Quick Send template (optional)
jl1 status                 decoder on/off, frequency, last heard (optional)
```

Expected behaviour: answer `ok` with a short line once the frame is
queued for transmit (e.g. `jl1: queued`), or `invalid` with the
reason (`jl1: decoder off`, `jl1: no callsign`, …) — the CMD answer
format already carries exactly that. The radio builds the JL1 frame
with its own callsign, fragmentation and ACK handling, like its
on-radio Quick Send.

Until that command exists, sending from JL1 Chat in Monkey Talkie mode
gets the terminal's refusal (unknown command), which the app shows in
the chat status and console. It never fakes a successful send.

## Honest limits

- Connecting and receiving are confirmed on hardware (2026-12-24).
  Known Ferrite pushes and late/duplicate answers (slow Bluetooth
  link) are ignored quietly; only truly unknown frame types appear in
  the console, as a `debug:` line with the type in hex.
- Receiving works with today's firmware (event log is already there);
  sending needs the firmware command above.
- The JL1 decoder must be enabled on the radio (MENU 0 4 7) and the
  radio decides frequency/slot — the app does not retune it.
- Bluetooth throughput is low (~280 B/s resting rate); the console and
  log pushes are sized for that.

Credits: DX Jungle / Dev-Monkey — https://dxjungle.nl
