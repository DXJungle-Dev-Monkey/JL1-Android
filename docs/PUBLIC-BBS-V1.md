# JL1 public JungleBBS room — first staging implementation

This is the public-room step selected by the owner. It is not private radio mail,
an offline BBS, a new internet chat server, or released Android/handheld support.
The existing JungleBBS database and command engine remain the source of truth.
Any enabled DX Jungle member can offer their updated browser Studio plus radio
as a gateway to that same shared room. Posts can be retrieved through another
gateway; they are not stored only on the gateway operator's PC.

## First two-station test / Eerste proef

Gateway:
1. Sign in, open JungleLink Studio and connect/configure radio audio and CAT/PTT.
2. Tune explicitly to the agreed frequency. RX never tunes automatically.
3. Keep JL1E Off for this initial public-only adapter. Start RX.
4. Open **🍌 JungleBBS**, expand **Offer my radio as a BBS gateway** and enable it.
5. Keep the tab visible and RX/radio active. Host mode is opt-in and never restored
   automatically after reload. Stop BBS / Stop TX / Stop RX / hiding the tab revoke
   it. One visitor at a time; the server lease expires if heartbeats stop.

Visitor:
1. Sign in with your own DX Jungle account and open the same updated Studio.
2. Use a distinct registered callsign or your own DX Jungle ID as TX identity.
3. Match radio frequency/mode, audio and coding. Open **🍌 JungleBBS**.
4. Choose the active gateway's radio ID or DX Jungle username/ID (e.g. `19PD12`).
   The input also accepts `login@19PD12`; the UI resolves its active radio identity.
5. Select **Connect via radio**. RX permission is requested if needed; CAT and audio
   must already be configured. Manual/speaker tests use CAT PTT Off explicitly.
6. `LIST`, `READ 123`, `POST`, `REPLY 123`, `AREA GENERAL`, `HELP` operate the public
   bulletin room. `POST`: send subject, send one or more text lines, send a standalone
   `.` to save. `/cancel` abandons the draft. The response confirms actual storage.
7. **More output** / `MORE` retrieves the next bounded part of a long reply.
   **Disconnect** / `BYE` ends the radio BBS visit; the web login stays active.

NL: Het eerste toegangspunt kan jouw station zijn, maar ieder ander ingelogd lid
kan hetzelfde aanbieden. Alle toegangspunten gebruiken dezelfde publieke BBS.
Berichten zijn voor iedereen leesbaar, ook voor meeluisteraars in de ether.
Privémail is hier bewust niet beschikbaar. Beide browsers hebben internet nodig
voor accountcontrole en de centrale opslag; berichten en antwoorden reizen óók
daadwerkelijk over JL1-radio. Geen offline- of porto/app-ondersteuning geclaimd.

## Account binding and receipt verification

A source callsign is not authentication. The visitor obtains a short-lived,
single-operation authorization grant through their existing HTTPS login and CSRF
token. The grant binds their internal `users.id`, browser session, registered radio
identity, chosen gateway, link, operation and exact command text. The radio request
carries that text and a random one-use token. Only a logged-in gateway with the
matching live lease can redeem it. The token is stored hashed, never in URLs/logs
or local chat history. No account password or long-term shared key goes on air.

The command is executed only after that radio request arrives at the gateway and
the server validates its exact grant. The gateway calls `JungleBBS` as the visitor,
with a separate transport binding, never as the gateway owner. Public posts are
attributed to the visitor's DX Jungle username. Retries reuse a cached response in
one database transaction, so receiving the same save request twice creates one post.

The reply text goes back over radio. The visitor then checks its exact received
bytes against the stored receipt through authenticated HTTPS before showing them
as a BBS response. That verification returns a boolean, not replacement BBS content.
No unattended, anonymous or offline account authentication is claimed. A request
timeout means the result is uncertain: check the BBS before starting a new save.

The adapter admits only public board commands. MAIL/SEND/private mailbox, admin
privilege changes, shell commands and arbitrary URLs are not available. Public
radio sessions start without generating or emitting a private SpamMonkey welcome.
The ordinary web BBS retains its existing private-mail and welcome behaviour.

## Wire profile

The existing JL1 modem and frame format are unchanged. The opt-in adapter uses:

| Outer JL1 type | Meaning |
| --- | --- |
| `0xB` | public BBS request, UTF-8 JSON |
| `0xC` | public BBS response, UTF-8 JSON |
| `0xD` | public BBS transport ACK, existing ACK payload |

The historical `*_RESERVED` exported constant names remain for source compatibility;
the ordinary core session still ignores these types. The adapter maps data/ACKs to
a separate instance of the established JL1 fragmentation/ARQ implementation. Normal
CHAT/ACK and BBS transport IDs cannot consume one another's acknowledgements.
Data is directed only, 180-byte fragments, at most 18 fragments and 3000 UTF-8 bytes
per application message, window 1. Four peer instances maximum, eight inbound
assemblies per peer, existing bounded duplicate retention and retry budget.
No free-form received CHAT text is ever interpreted as a BBS command.

Request JSON, version 1:
`{v, request, token, operation, command, link}`

- `request`: 32-hex request ID; `token`: random 48-hex one-use grant token.
- `operation`: `connect`, `command`, `more` or `close`.
- `command`: exact authorized text (1000 bytes maximum); `link`: server-issued ID
  after connecting (empty for connect). The sender/destination come from JL1 headers
  and must match the grant and gateway lease.

Response JSON, version 1:
`{v, request, link, text, more, prompt, closed, error?}`

Output is paged in at most 650 UTF-8 bytes of text per radio response, with a bounded
24KB full reply buffer. `more` never automatically triggers another transmission;
the visitor requests it. No session token, grant or CSRF token is printed as chat.
In this first profile JL1E must be Off. These are public messages; private encrypted
mail needs a separate design and implementation. Core JL1E behaviour stays unchanged.

## Gateway lifecycle, storage and limits

`/api/junglelink-bbs.php` reuses existing authentication, enabled-account status,
session binding, CSRF and SQLite. No new port, daemon, nginx rule or external service.
Only additive `bbs_jl1_*` tables are introduced under migration version 1.

- Gateway lease: 65 seconds, renewed by the existing Studio tick at 20-second
  intervals; only one renewal request may be in flight, with a 12-second timeout.
- Public link and the underlying BBS idle session: two minutes. One active visitor
  per gateway. Explicit reconnect can resume the same authenticated visitor.
- Grant: three-minute expiry, 40 grants/minute per account, 2000 retained grants
  globally. Expired transient rows are removed lazily on grant/lease operations.
- The existing BBS 120 commands/minute and six saved posts/minute apply to the
  visitor account across transports. No polling of bulletin content.
- TX uses the existing bounded queue, audio routing, CAT/PTT, radio deadline and
  release logic. BBS frames observe the configured reply/squelch quiet delay.
- Stop clears BBS ARQ, pending API work and leases; late responses cannot key TX.
  Backgrounding disables the gateway. Server expiry covers lost network/closed tabs.

Keep production database backups before deploying this additive migration. Roll
back application files with the existing procedure; leave the added tables to
preserve data. Never copy a test database over production or drop user posts.

## Studio validation and remaining work

The commands in this section refer to the separate Studio workspace. For this
repository use the offline public fixture validators described below.

```
php -l site/includes/bbs-jl1.php
php -l site/api/junglelink-bbs.php
node tools/junglelink-bbs-transport-test.mjs
node --experimental-websocket tools/junglelink-bbs-test.mjs
node --experimental-websocket tools/junglebbs-test.mjs
```

The BBS tests use a schema-only temporary database, three disposable accounts and
isolated browser cookies. They check actual posts, original engine behaviour,
cross-gateway reads, exact-command/grant ownership, CSRF, receipt verification,
duplicate saves, busy gateways, private-command denial and draft disconnect.
Two browser controllers are joined with actual JL1 modulation/demodulation for
request, ACK and response; the mobile visitor completes a saved POST. No production
data, real accounts, radio hardware or on-air authentication tests are used.

Hardware follow-up: two updated Studios, real audio levels, frequency/mode,
half-duplex/squelch delay, PTT key/release and reconnect during RF loss. Android and
Monkey Talkie BBS clients, gateway beacons, offline store/forward and private mail
remain future work. Public gateway support does not change ordinary JL1 chat.


Popup regression: the global site `header` hero has `min-height:100vh` and an
ape background. The BBS dialog now explicitly resets those hero properties on
its own header only. The full Studio browser fixture checks a compact header,
no hero image and a terminal immediately inside the visible dialog at 1440/390px.
The terminal starts with a clearly disconnected instruction text, not simulated
BBS replies. This fixes presentation only; account, RF and storage paths stay intact.


## HTTP contract for an Android port

Base URL: https://dxjungle.nl (HTTPS). Path:  /api/junglelink-bbs.php.
The implementation was validated in Studio staging; do not assume production
already has this endpoint. Current headers: JSON, no-store, same-origin authenticated
session, and X-CSRF-Token on POST. No native-app access token endpoint is
implemented by this feature; Android account/session integration is still work.

### Bootstrap

`GET /api/junglelink-bbs.php` with the user's authenticated session returns:

```json
{"csrf":"<session-csrf>","gateways":[{"identity":"PD1TWO","username":"19PD12"}],"publicOnly":true}
```

401 means sign-in is required. Gateway suggestions are real, unexpired browser
leases, **not proof of RF reachability**. Their identity is the actual radio ID;
the username is a lookup alias. Never show an invented gateway if the list is empty.

### Gateway operator operations

All POST bodies below go to the same endpoint, with Content-Type application/json
and the bootstrap CSRF header. Credentials always belong to the local logged-in user.

```json
{"action":"gateway","enabled":true,"identity":"PD1TWO"}
```

Response: `{enabled:true,lease:<32-hex>,identity:"PD1TWO"}`.
The radio identity must belong to that account. Renew using
`{action:"gateway",enabled:true,lease:<own-lease>}` every 20 seconds, one request
in flight; server expiry is 65 seconds. Disable with
`{action:"gateway",enabled:false}`. Keep the lease out of radio data and logs.
The server allows one live identity, and one visitor per gateway. Losing the lease
must stop queued/active BBS TX, not merely hide a status indicator.

### Visitor grant, then radio request

```json
{"action":"grant","identity":"PA0TEST","gateway":"19PD12","operation":"connect","command":"","link":""}
```

Response: `{request:<32-hex>,token:<48-hex>,gateway:"PD1TWO"}`.
Use the **returned gateway** as the JL1 destination. The source must be the owned
radio identity used in the grant. For an existing link, operation is `command`,
`more` or `close`; include the server-issued link ID. Command text is bounded
to 1000 UTF-8 bytes and must exactly match what was authorized. The client must
not execute or fetch BBS results solely because it got this HTTPS grant.

Transmit this application payload as type B, fragmented and ACK-requested:

```json
{"v":1,"request":"<request>","token":"<one-use-token>","operation":"connect","command":"","link":""}
```

The scoped grant token intentionally travels over RF; account password, session
cookie, CSRF token and gateway lease do not. This is public traffic, not encryption.
The token authorizes only this exact action at this exact gateway for three minutes.

### Gateway relays the received request

After reassembly, the authenticated gateway sends:

```json
{"action":"relay","lease":"<own-lease>","request":"<received-request>","token":"<received-token>","from":"PA0TEST","to":"PD1TWO","payload":{"v":1,"request":"<received-request>","token":"<received-token>","operation":"connect","command":"","link":""}}
```

`from` and `to` are the actual RF headers. Do not substitute identities extracted
from free text. The server verifies source/destination, grant, account, gateway,
operation, link and exact command, then executes under the visitor's account.
Response: `{wire:"<exact UTF-8 JSON string>"}`. Retransmit this **string unchanged**
as type C, directed to the visitor, with the dedicated BBS ACK/ARQ.

The wire string parses to:

```json
{"v":1,"request":"<request>","link":"<link>","text":"<public output>","more":false,"prompt":"BULLETINS GENERAL >","closed":false}
```

Authorized command errors can include `error:true`; the HTTP relay call still
returns a verifiable wire response. An invalid grant/ownership failure is rejected
without an authorized BBS response. Duplicate relay of a valid request returns the
cached wire string; it does not execute POST or advance MORE again.

### Visitor verifies the radio reply

Retain the original received string while parsing only enough to correlate it.
Require matching pending request and actual RF gateway source, then POST:

```json
{"action":"verify","request":"<pending-request>","wire":"<original received JSON string>"}
```

Only `{verified:true}` permits rendering it as a server-confirmed BBS result.
The verify response returns a boolean, not replacement BBS content. **Do not parse
and reserialize the wire string before verifying**: whitespace, key order and
escaping are significant. A false result must not produce a success checkmark.

### Public commands and lifecycle

- `POST`: subject, one or more body lines, then a standalone `.` saves.
- `LIST`, `AREA name`, `READ number`, `REPLY number`, `NEXT`, `PREV`, `HELP`.
- `/cancel` abandons a draft; `more` fetches the next 650-byte output part; `close`
  cancels a draft and disconnects. MORE and BYE typed in the UI map to those operations.
- The radio ACK is **type D** with the ordinary eight-byte ACK payload (message ID,
  fragment bitmap, SNR, speed). It is not a POST confirmation; only verified BBS
  output confirms storage. Do not feed BBS ACKs into ordinary chat ACK tracking.
- One pending client operation, 120-second client response timeout, two-minute
  link idle expiry, three-minute grant expiry. Stop clears all late work/retries.
- Transient failures: status 400 invalid input, 401 login, 403 CSRF, 409 ownership /
  state/limits, 413 too large, 503 temporary failure. Do not retry forever. Do not
  blindly issue a new save after an uncertain result; check stored public posts.

## Public fixtures

`fixtures/studio-handoff-v1.json` contains non-operational B/C JSON strings,
properly fragmented frames (180 bytes maximum), and partial/final type-D ACKs.
All IDs/tokens are public dummy data, not usable account grants. The response includes
Unicode so UTF-8 preservation is tested. Run the independent standard-library checks:

```
python3 tools/validate_studio_handoff.py
node tools/validate_studio_handoff.mjs
```

These are transport/audio fixtures. They do not authenticate against production or
replace a native login, Android ↔ Studio or on-air interoperability test.