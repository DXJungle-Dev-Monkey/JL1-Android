# JungleBBS client in JL1 Chat

*By [DX Jungle](https://dxjungle.nl) (Dev-Monkey) — credits: DXJungle.nl*

Normative protocol spec (for Codex / gateway builders):
[JungleLink-JL1 PROTOCOL.md — JL5 public room protocol
(`public1`)](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1/blob/main/PROTOCOL.md#jl5-public-room-protocol-public1)
and the work order
[CODEX-HANDOFF-ENC-RELAY.md — JL5 public offgrid BBS
room](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1/blob/main/CODEX-HANDOFF-ENC-RELAY.md#first-for-codex-jl5-public-offgrid-bbs-room-public1--build-this).
This page describes the Android client side of that spec.

## Connectionless Public BBS (default since v0.2.54-test)

The radio room now defaults to **Connectionless** mode:
normal addressed JL1 text messages, no CONNECT/WELCOME
handshake, no session, no per-fragment BBS ACKs, firmware
and JL1 protocol unchanged. One directed text per command
to the gateway call (`BBS HELP|LIST|READ <id>|POST <text>|
USERS|INFO|NEXT|PREV`, bare `BBS` = HELP); the gateway
answers with directed texts prefixed `BBS ` (LIST lines
`#<id> <call>: <text>`, page hint `BBS page <p>/<t>
NEXT/PREV`). Welcome/menu/cache/paging hints are local to
the app; free text typed in the terminal posts. LEDs are
real: TX/RX activity, WAIT up to 60 s, ONLINE while an
answer is <5 min old, TIMEOUT after silence. Answers render only in the BBS terminal, never as chat
bubbles. Since v0.2.56-test recognition is robust: a
directed message to you (any SSID variant) from the
gateway operator in any SSID/alias form, or matching the
strict answer pattern (post/page/posted/users/error/
empty/help/info lines), plus relay/RP copies and your own
`BBS …` command echoes, are hidden from All messages,
chats and unread badges — including copies restored from
history. They stay fully visible, with sender and
recognition reason, in the BBS debug log. Broadcast chat
or directed chat without the strict pattern stays chat. The **Connected** public1 session
flow below stays available as an option in the + panel
for reliable transfer.

Since v0.2.55-test the connectionless terminal is a
**fixed redraw screen** (DX Jungle BBS look): LED header,
fixed menu bar (LIST/POST/USERS/NEXT/PREV/HELP), one
boxed screen in the middle that is rebuilt whole per
answer (welcome/main menu, waiting, message list with
page indicator, help, users, info, read, posted, error,
timeout — each its own screen), composer fixed below.
Debug/log lines live behind the + panel's Debug log
button, never on the screen. Long READ text scrolls
inside the screen.

## English

Since v0.2.25 the **BBS tab exists only in Monkey Talkie
(Bluetooth) mode** — hidden in Audio mode — because BBS via
radio goes through the Monkey Talkie. Inside the tab are two
clearly separate clients:

1. **📻 BBS via Monkey Talkie (public room)** — the primary
   route since v0.2.26: a **public, offgrid BBS room over
   JL1 radio** through a gateway station. **No internet
   login, no grant and no pairing are needed** — Connect
   goes straight over the air (below).
2. **🌐 BBS via internet** — the full JungleBBS internet
   client (v0.2.23): log in with the same DX Jungle account
   as the website and drive the BBS terminal from your
   phone — bulletins, mail, who is on, files, games, sysop
   page. This login is **only** for the internet BBS (and
   the optional legacy grant route); it never blocks the
   radio room.

### 📻 Public room via radio (offgrid, no login)

A gateway station (a member's JungleLink Studio + radio at
the home station, public room switched on) offers its room
over the air; your Monkey Talkie is the visitor radio. The
room **sees your station** and you can read what others left
and **leave a message yourself** — like a notice board at
that station. Everything is **public**: anyone listening can
read it, there is no private mail, and your identity
(`CALL-7` from the radio) is a **claim, not a login** —
anyone can transmit any callsign, so the gateway protects
the room with anti-spam limits (post length, cooldown,
caps, moderation), not with accounts. **ENC must be off**;
the app refuses to connect while ENC is on. Authenticated
user sessions / a pairing key (`auth1`) are a reserved
future extension only — not built, not required, and
`public1` must keep working without them.

Visitor steps (this app):

1. Monkey Talkie connected (Bluetooth), same JL1 frequency
   as the gateway (usually 434.750 FM), ENC off. **No login
   anywhere.**
2. In **📻 BBS via Monkey Talkie**, check your TX identity
   (the radio's `CALL-7`) and enter the gateway ID, e.g.
   `login@19XX01-1` (fictional). **Active gateways** is an
   optional online lookup (needs the internet login below);
   typing the ID directly works fully offgrid.
3. Tap **Connect via Monkey Talkie**. The app sends CONNECT
   over the radio immediately; the gateway answers with a
   welcome (station name + room banner + house rules). The
   status line shows *Public room · gateway … · no login
   needed*.
4. Drive the room from the terminal:
   - `LIST` — newest left-behind messages (id, claimed
     author, snippet);
   - `READ <id>` — full text of one message;
   - `POST <text>` — leave a public message (one command;
     the POST quick button prefills `POST ` for you).
     Gateways cap the length (default 240 characters,
     announced in the banner) and rate-limit posting;
   - `MORE` — next page when a reply said there is more;
   - `BYE` (or Disconnect) — end the visit.
   LIST/HELP/POST/MORE/BYE are quick buttons; anything else
   can be typed.
5. No reply within the timeout (radio is slow, the app
   waits minutes) ends the session with a clear status —
   check frequency/gateway and tap Connect again.
   Reconnecting is free and needs no credentials; a
   `unknown_session` error means the same: reconnect.

Exact wire flow (JSON in JL1 BBS frames 0xB request / 0xC
response / 0xD transport ACK, directed, fragmented,
window 1, Bluetooth sub-op 5 / EVENT kind 9):

```json
{"v":2,"op":"connect","id":"PD1XYZ-7","gw":"PD1XYZ-1","caps":["public1"]}
{"v":2,"op":"welcome","sid":"89abcdef01234567","gw":"PD1XYZ-1","station":"PD1XYZ home station","text":"Welcome … LIST, READ <id>, POST <text>, MORE, BYE.","more":false}
{"v":2,"op":"cmd","sid":"89abcdef01234567","ctr":1,"cmd":"LIST"}
{"v":2,"op":"resp","sid":"89abcdef01234567","ctr":1,"more":true,"text":"12 PD1ABC-7: Hello …"}
{"v":2,"op":"cmd","sid":"89abcdef01234567","ctr":2,"cmd":"POST Hello from the hill!"}
{"v":2,"op":"resp","sid":"89abcdef01234567","ctr":2,"more":false,"text":"Posted as #13. Thanks!"}
{"v":2,"op":"cmd","sid":"89abcdef01234567","ctr":3,"cmd":"BYE"}
```

`ctr` starts at 1 and rises per command; a retransmission
repeats the same `ctr` + command (the gateway must not
execute a retried `POST` twice). Replies with a wrong
`sid`/`ctr` are ignored, never shown. Errors are
`{"v":2,"op":"error","code":"rate_limited|too_long|unknown_session|busy","text":"…"}`
(unknown codes are shown generically). The `sid` is only a
session handle on a shared channel, **not authentication**.
Full rules: the PROTOCOL.md link at the top.

Monkey Talkie firmware needs JL1 BBS frames (caps bit 16,
sub-op 5 / EVENT kind 9); older firmware gets a clear
"firmware too old" message and nothing is sent. No new
firmware is needed for the public room beyond that.

#### Legacy online grant route (optional, not the default)

Before v0.2.26 each radio operation fetched a one-use HTTPS
grant from the internet login and verified the reply
receipt online. That code remains behind the explicit
**"Legacy online grant instead"** checkbox in the radio
section — off by default, never silently required, and the
only radio path that needs the internet login below. New
gateways should implement the public room above; the grant
contract (`/api/junglelink-bbs.php` grant/verify) is legacy.

### Station identity (APRS-style SSID), claim-only

Station identities carry an APRS-style SSID: `CALL[-SSID]`,
SSID 0..15, **-7 = handheld**, SSID 0 = the bare callsign
(fictional `PD1XYZ-7`). The app sends BBS frames as the
radio's full identity and CONNECT carries that same `id`;
**the SSID is never stripped client-side** — not in frame
headers, not in CONNECT, not in ORIGIN/GATEWAY/LAST_RELAY
ext-trailer identities. The gateway must answer to the
visitor's exact `CALL-7` (bare-call replies also reach the
handheld; another SSID does not). In the public room this
identity is **claim-only**: it is who the room sees and who
a post is attributed to, with no account behind it. Only
the legacy grant route additionally binds it to a DX Jungle
account server-side.

### Architecture: client today, gateway-ready headers

The app is a BBS **client**; a future Android BBS **gateway**
(home station offering its radio) is designed for, not built
yet. `BbsPublic.java` is the pure-Java public-room state
machine (CONNECT/WELCOME/CMD/RESP/ERROR, counters,
timeouts, block reasons — host-tested); `BbsRadio.Transport`
moves whole JL1 frames with the full header preserved
(src, dst, kind, session, msg_id, frag, flags, raw
ext-trailer with GATEWAY/SESSION_BINDING/ROLE TLVs, see
docs/BT-COMPANION.md), and `BbsLink.java` carries the
CLIENT/GATEWAY role split so a gateway endpoint can plug
in without re-deriving anything from chat text.

### 🌐 BBS via internet (separate, login)

1. Open the **BBS** tab, internet section.
2. Server: `https://dxjungle.nl` (default), or your own
   home server (below).
3. Enter your DX Jungle username and password, tap
   **Login**.
4. Quick buttons **B** (bulletins), **M** (mail), **O**
   (who is on), **L** (last callers), **H** (help), **Q**
   (bye), or type any command: `AREA`, `LIST`, `NEXT`,
   `PREV`, `READ <id>`, `POST`, `REPLY <id>`, `SEND`, `U`
   users, `F` files, `N` nodes, `G` games, `S` sysop.
   While writing a message, a line with just `.` saves it
   and `/cancel` aborts.
5. **📡 Signal Reporter** shows the latest Jungle Signal
   Reporter (PSK Reporter) spots using the same login.

Heartbeat every 30 seconds while the session is active;
expired session, wrong password, server off and unreachable
server each get their own plain message. **Logout** clears
the internet session (and any legacy grant visit); a public
radio room session has no login and keeps running.

Home server: switch it on and enter its address, e.g.
`http://192.168.1.10:8080` or `https://jungle.local`.
Plain `http://` sends your password unencrypted, so the app
warns and asks first — own LAN only, prefer `https://`. A
missing scheme is treated as `https://`, never silently
plain HTTP.

Password safety: "remember password" is off unless ticked;
ticked, it is stored AES-256-GCM-encrypted under an Android
Keystore key (ciphertext only, never plaintext, useless in
a backup). Unticked it is memory-only. The session cookie
is always memory-only. The password never reaches the
message history or any log.

## Nederlands

Sinds v0.2.25 bestaat het **BBS-tabblad alleen in Monkey
Talkie-modus (Bluetooth)** — verborgen in Audio-modus —
omdat BBS via radio door de Monkey Talkie gaat. In het
tabblad zitten twee duidelijk gescheiden clients:

1. **📻 BBS via Monkey Talkie (publieke room)** — sinds
   v0.2.26 de hoofdroute: een **publieke, offgrid
   BBS-room via JL1-radio** door een gatewaystation.
   **Geen internet-login, geen grant en geen pairing
   nodig** — Connect gaat direct via de ether (hieronder).
2. **🌐 BBS via internet** — de volledige
   JungleBBS-internetclient (v0.2.23): log in met hetzelfde
   DX Jungle-account als op de website en bedien de
   BBS-terminal vanaf je telefoon. Die login is **alleen**
   voor de internet-BBS (en de optionele legacy
   grant-route); hij blokkeert de radio-room nooit.

### 📻 Publieke room via radio (offgrid, geen login)

Een gatewaystation (JungleLink Studio + radio van een lid
op het thuisstation, publieke room ingeschakeld) biedt zijn
room aan via de ether; je Monkey Talkie is de
bezoekersradio. De room **ziet je station** en je kunt lezen
wat anderen achterlieten en **zelf een bericht
achterlaten** — als een prikbord bij dat station. Alles is
**publiek**: iedereen die meeluistert kan het lezen,
privémail bestaat niet, en je identiteit (`CALL-7` uit de
porto) is een **claim, geen login** — iedereen kan elke
callsign zenden, dus beschermt de gateway de room met
anti-spamlimieten (berichtlengte, cooldown, caps,
moderatie), niet met accounts. **ENC moet uit**; de app
weigert te verbinden zolang ENC aan staat. Een
geauthenticeerde user-sessie / pairing-key (`auth1`) is
alleen gereserveerd voor later — niet gebouwd, niet nodig,
en `public1` moet zonder blijven werken.

Bezoeker (deze app):

1. Monkey Talkie verbonden (Bluetooth), zelfde
   JL1-frequentie als de gateway (meestal 434.750 FM), ENC
   uit. **Nergens inloggen.**
2. Controleer in **📻 BBS via Monkey Talkie** je
   TX-identiteit (de `CALL-7` van de porto) en vul het
   gateway-ID in, bijv. `login@19XX01-1` (fictief).
   **Active gateways** is een optionele online lookup
   (heeft de internet-login hieronder nodig); het ID direct
   typen werkt volledig offgrid.
3. Tik **Connect via Monkey Talkie**. De app zendt CONNECT
   direct via de radio; de gateway antwoordt met een
   welcome (stationnaam + roombanner + huisregels). De
   statusregel toont *Public room · gateway … · no login
   needed*.
4. Bedien de room vanuit de terminal:
   - `LIST` — nieuwste achtergelaten berichten (id,
     geclaimde auteur, snippet);
   - `READ <id>` — volledige tekst van een bericht;
   - `POST <tekst>` — laat een publiek bericht achter
     (één commando; de POST-snelknop vult `POST ` alvast
     in). Gateways begrenzen de lengte (standaard 240
     tekens, in de banner vermeld) en het posttempo;
   - `MORE` — volgende pagina als een antwoord meer had;
   - `BYE` (of Disconnect) — beëindig het bezoek.
   LIST/HELP/POST/MORE/BYE zijn snelknoppen; de rest typ je.
5. Geen antwoord binnen de timeout (radio is traag, de app
   wacht minuten) beëindigt de sessie met een duidelijke
   status — controleer frequentie/gateway en tik opnieuw
   Connect. Opnieuw verbinden is gratis en vraagt geen
   gegevens; een `unknown_session`-fout betekent hetzelfde:
   opnieuw verbinden.

Exacte wire-flow (JSON in JL1-BBS-frames 0xB request / 0xC
response / 0xD transport-ACK, gericht, gefragmenteerd,
window 1, Bluetooth sub-op 5 / EVENT kind 9): zie het
JSON-voorbeeld in het Engelse deel hierboven en de
normatieve spec bovenaan deze pagina. `ctr` begint op 1 en
stijgt per commando; een retransmissie herhaalt dezelfde
`ctr` + commando (een herhaalde `POST` mag nooit dubbel
posten). Antwoorden met verkeerde `sid`/`ctr` worden
genegeerd, nooit getoond. Fouten zijn
`{"v":2,"op":"error","code":"rate_limited|too_long|unknown_session|busy","text":"…"}`
(onbekende codes worden generiek getoond). De `sid` is
alleen een sessiehandle op een gedeeld kanaal, **geen
authenticatie**.

De Monkey Talkie-firmware heeft JL1-BBS-frames nodig (caps
bit 16, sub-op 5 / EVENT kind 9); oudere firmware krijgt
een duidelijke "firmware te oud"-melding en er wordt niets
verzonden. Meer firmware is voor de publieke room niet
nodig.

#### Legacy online grant-route (optioneel, niet standaard)

Vóór v0.2.26 haalde elke radio-operatie een eenmalige
HTTPS-grant op via de internet-login en verifieerde het
antwoord online. Die code blijft bestaan achter het
expliciete vinkje **"Legacy online grant instead"** in de
radiosectie — standaard uit, nooit stilzwijgend verplicht,
en de enige radioroute die de internet-login nodig heeft.
Nieuwe gateways bouwen de publieke room hierboven; het
grant-contract (`/api/junglelink-bbs.php` grant/verify) is
legacy.

### Station-identiteit (SSID in APRS-stijl), alleen claim

Station-identiteiten dragen een SSID in APRS-stijl:
`CALL[-SSID]`, SSID 0..15, **-7 = porto/handheld**, SSID 0
= kale callsign (fictief `PD1XYZ-7`). De app zendt
BBS-frames als de volledige identiteit van de porto en
CONNECT draagt dezelfde `id`; **de SSID wordt client-side
nooit gestript** — niet in frame-headers, niet in CONNECT,
niet in ORIGIN/GATEWAY/LAST_RELAY. De gateway antwoordt aan
de exacte `CALL-7` van de bezoeker (antwoord aan de kale
call bereikt de porto ook; een andere SSID niet). In de
publieke room is die identiteit **alleen een claim**: zo
ziet de room je en zo wordt een bericht toegeschreven,
zonder account erachter. Alleen de legacy grant-route
bindt hem server-side extra aan een DX Jungle-account.

### 🌐 BBS via internet (apart, met login)

1. Open het tabblad **BBS**, internetsectie.
2. Server: `https://dxjungle.nl` (standaard) of je eigen
   thuisserver.
3. Vul gebruikersnaam en wachtwoord in, tik **Login**.
4. Snelknoppen **B/M/O/L/H/Q** of typ een commando
   (`AREA`, `LIST`, `READ <id>`, `POST`, `REPLY <id>`,
   `SEND`, `U`, `F`, `N`, `G`, `S`). Tijdens het schrijven
   slaat een regel met alleen `.` op en breekt `/cancel`
   af.
5. **📡 Signal Reporter** toont de laatste PSK-spots met
   dezelfde login.

Heartbeat elke 30 seconden; verlopen sessie, verkeerd
wachtwoord, server uit en onbereikbare server krijgen elk
een eigen melding. **Logout** wist de internetsessie (en een
eventueel legacy grant-bezoek); een publieke radio-room
heeft geen login en blijft gewoon draaien.

Thuisserver: zet hem aan en vul het adres in, bijv.
`http://192.168.1.10:8080`. Via `http://` gaat je
wachtwoord onversleuteld; de app waarschuwt en vraagt
eerst — alleen eigen LAN, liever `https://`. Zonder schema
wordt het `https://`, nooit stilletjes plain HTTP.

Wachtwoordveiligheid: "remember password" staat uit tenzij
aangevinkt; aangevinkt AES-256-GCM-versleuteld onder een
Android Keystore-sleutel (alleen ciphertext, nooit
plaintext). Niet aangevinkt alleen in het geheugen. De
sessie-cookie blijft altijd alleen in het geheugen. Het
wachtwoord komt nooit in geschiedenis of logs.

## Feedback for Codex (Android client, v0.2.26)

- **Public offgrid room is the route now** (`public1`,
  BbsPublic.java): Connect sends
  `{"v":2,"op":"connect","id":"CALL-7","gw":"…","caps":["public1"]}`
  straight over 0xB via Bluetooth sub-op 5 — **no
  internet login, grant or pairing anywhere in the path**,
  and the app's block reasons no longer mention login
  (only BT connected, caps bit 16, ENC off, TX identity
  known). Please make the gateway accept unauthenticated
  CONNECT, answer WELCOME/RESP/ERROR on 0xC to the
  visitor's exact `CALL-7`, store POSTed messages
  persistently with claimed author + increasing id, keep
  the station visible (own HELLO/beacon, welcome
  `station`/`text`), and enforce the anti-spam defaults
  from PROTOCOL.md (240-char posts, 60 s cooldown, caps,
  moderation, duplicate suppression, retried POST never
  posts twice). Spec:
  [PROTOCOL.md — JL5 public room](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1/blob/main/PROTOCOL.md#jl5-public-room-protocol-public1);
  work order:
  [CODEX-HANDOFF-ENC-RELAY.md](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1/blob/main/CODEX-HANDOFF-ENC-RELAY.md#first-for-codex-jl5-public-offgrid-bbs-room-public1--build-this).
- **Identity is claim-only** in the public room: `CALL-7`
  unstripped in frame src + CONNECT `id`, attributed as
  claimed author, no account lookup. The old "server must
  match CALL-7 to the registered call" blocker only
  applies to the legacy grant route now.
- **Legacy grant flow** stays in the app behind an explicit
  checkbox (default off) for existing gateways; the
  grant/verify API contract is unchanged but legacy —
  please do not build new requirements on it.
- **Auth later, reserved**: `auth1` is the reserved caps
  name for a future authenticated session / pairing key.
  Nothing to build now; unknown caps must be ignored so
  it can land without breaking `public1`.
- **Relay ext-trailer** (flags 0x20/0x40, TLVs incl.
  GATEWAY/SESSION_BINDING/ROLE) and **originator plotting**
  are unchanged from v0.2.25; see docs/BT-COMPANION.md.
  The gateway is plotted as originator of its own
  welcome/resp frames, the visitor from their CONNECT src.
- **ENC spec** is in docs/BT-COMPANION.md for Studio/Codex
  parity; the public room itself is ENC-off public traffic.

---

*JL1 Chat and JungleBBS are developed by
[DX Jungle](https://dxjungle.nl) (Dev-Monkey). Keep things
Monkey Proof. 🍌*
