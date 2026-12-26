# JungleBBS client in JL1 Chat

*By [DX Jungle](https://dxjungle.nl) (Dev-Monkey) — credits: DXJungle.nl*

## English

Since v0.2.25 the **BBS tab exists only in Monkey Talkie
(Bluetooth) mode** — hidden in Audio mode (switching to
Audio while on it returns to Chats) — because BBS via radio
goes through the Monkey Talkie. Inside the tab are two
clearly separate clients:

1. **📻 BBS via Monkey Talkie (gateway)** — visit the public JungleBBS
   room over JL1 radio through a gateway station (below),
   frames over Bluetooth sub-op 5 / EVENT kind 9.
2. **🌐 BBS via internet** — the full JungleBBS internet client
   (v0.2.23): log in with the same DX Jungle account as the website
   and drive the BBS terminal from your phone — bulletins, mail,
   who is on, files, games, sysop page. This login is also what
   the radio client uses for its one-use grants, so log in there
   first.

### How to log in

1. Open the **BBS** tab.
2. Server: `https://dxjungle.nl` (default), or your own home server
   (below).
3. Enter your DX Jungle username and password, tap **Login**.
4. Use the quick buttons **B** (bulletins), **M** (mail), **O** (who
   is on), **L** (last callers), **H** (help), **Q** (bye), or type
   any command: `AREA`, `LIST`, `NEXT`, `PREV`, `READ <id>`, `POST`,
   `REPLY <id>`, `SEND`, `U` users, `F` files, `N` nodes, `G` games,
   `S` sysop. While writing a message, a line with just `.` saves it
   and `/cancel` aborts.
5. **📡 Signal Reporter** shows the latest Jungle Signal Reporter
   (PSK Reporter) spots — who heard whom, band, mode, frequency,
   grids, distance and age — using the same login.

The app sends a heartbeat every 30 seconds while your BBS session is
active, so you stay visible in "who is on". If the login session
expires, the app says so and asks you to log in again. Wrong password,
server off and unreachable server each get their own plain message.

### Home server

Running the DX Jungle site at home? Switch the home server on and
enter its address in the Server field, e.g. `http://192.168.1.10:8080`
or `https://jungle.local`. Plain `http://` sends your password
unencrypted over the network, so the app warns and asks before
logging in that way — only do that on your own LAN, and prefer
`https://` whenever the server offers it. A missing scheme in the
address is treated as `https://`, never silently as plain HTTP.

### Password safety

- "Remember password" is off unless you tick it. Ticked, the password
  is stored encrypted with a key in the Android Keystore
  (AES-256-GCM); only ciphertext is kept, never plaintext, and a
  backup cannot read it. Unticked, the password lives in memory only.
- The login session cookie is memory-only. **Logout** clears the
  remembered password, the password field and the session.
- The password is never written to the message history or any log.

### BBS via JL1 radio (gateway)

The public JungleBBS room, over the radio. A signed-in member's
updated JungleLink Studio plus radio at the **home station** is the
gateway (opt-in there, one visitor at a time); your phone is the
visitor. Both sides need internet (account check + central storage)
and the same radio frequency/mode (usually 434.750 FM). Posts are
stored centrally under your verified DX Jungle account and can be
read through another gateway. Everything is **public** — anyone
listening can read it — and there is no private mail on this link.
**ENC/JL1E must be off**; the app blocks connecting while ENC is on.

Home station (gateway) steps:

1. Sign in, open JungleLink Studio, connect/configure radio audio
   and CAT/PTT, tune to the agreed frequency, JL1E **Off**, start RX.
2. Open **🍌 JungleBBS**, expand **Offer my radio as a BBS gateway**
   and enable it. Keep the tab visible and RX/radio active.
3. Tell your visitor the gateway radio ID, e.g. `login@19XX01`
   (fictional example).

Visitor (this app) steps:

1. Log in in the **🌐 BBS via internet** section (same account).
2. In **📻 BBS via JL1 radio**, check your TX identity (Audio mode:
   app callsign; Monkey Talkie mode: the radio's callsign — it must
   be your registered callsign or DX Jungle ID, and different from
   the gateway's).
3. Enter the gateway ID (`login@19XX01` works), or tap **Active
   gateways**, then **Connect via radio**.
4. `LIST`, `READ <id>`, `POST`, `REPLY <id>`, `AREA GENERAL`,
   `HELP` drive the public room. `POST`: send subject, send text
   lines, send a single `.` to save; `/cancel` abandons the draft.
   **MORE** fetches the next part of a long reply; **BYE** /
   Disconnect ends the visit (your web login stays active).

How it stays honest: each operation fetches a one-use grant over
HTTPS (your login + CSRF) that binds your account, session, TX
identity, gateway, operation and exact command; only a random
one-use token travels over the radio — never your password. The
reply comes back over JL1 (types 0xB/0xC/0xD, directed, window 1)
and the app verifies the exact received bytes against the server
receipt over HTTPS before showing them. A timeout means the result
is uncertain: check the BBS (`LIST`) before posting again.

Monkey Talkie (Bluetooth) mode needs firmware with JL1 BBS
frames (binary sub-op 5 + EVENT kind 9, HELLO caps bit 16,
SUBSCRIBE mask 128); older firmware gets a clear "firmware
too old for BBS via radio" message and nothing is sent. ENC
on in the radio likewise refuses before sending (public
room). The terminal is a real client view: state line
(○ Disconnected / ◐ Connecting / ● Connected / ◐ Waiting /
⚠ Timeout) with gateway + session, command input with
LIST/HELP/POST/MORE/BYE quick buttons enabled by state
(MORE only when a next part exists), output scrollback, and
plain-language refusals.

### Station identity (APRS-style SSID) and BBS login

Station identities carry an APRS-style SSID (v0.2.25, DX Jungle
convention): `CALL[-SSID]`, SSID 0..15, **-7 = handheld**,
SSID 0 = the bare callsign (fictional examples `PD1XYZ-7`,
`19XX01`). In Monkey Talkie mode the app therefore sends
BBS frames as the radio's full station identity, e.g.
`PD1XYZ-7`, and the one-use grant request carries that same
full identity. **The SSID is never stripped client-side** —
not in frame headers, not in the grant, not in
ORIGIN/GATEWAY/LAST_RELAY ext-trailer identities — because
headers must carry the full station identity. The server
must accept and match `PD1XYZ-7` against the registered
callsign `PD1XYZ` (same operator), or explicitly register
it as a separate station identity of that account;
otherwise BBS login via the handheld breaks the moment the
firmware reports `CALL-7`. A gateway may likewise be
addressed as `login@19XX01-10` (proposed SSID 10 =
gateway/BBS); replies addressed to the bare call still
reach the `CALL-7` visitor, replies to another SSID do
not. Visiting your own home gateway from the handheld
(`PD1XYZ-7` → gateway `PD1XYZ`) is a normal two-station
visit, not a self-address error. See "Feedback for Codex"
below.

### Architecture: client today, gateway-ready headers

The app is a BBS **client**; a future Android BBS **gateway**
(home station offering its radio) is designed for, not built
yet. The split (`BbsLink.java` + `BbsRadio.Transport`):

- **Frame transport** moves whole JL1 frames with the full
  header preserved — src, dst, kind, session, msg_id, frag
  index/count, flags and the raw ext-trailer — never
  re-derived from chat text. Bluetooth sub-op 5 / EVENT
  kind 9 is today's endpoint; a gateway endpoint (radio
  frames in, BBS server out and back) plugs in there.
- **Role** (CLIENT vs GATEWAY) rides on the transport, so
  fragmentation/ARQ carries no client-only assumptions about
  who ACKs or who originates 0xB vs 0xC.
- **Ext-trailer TLVs** (Jl1Ext, docs/BT-COMPANION.md) carry
  the future-proofing on air: GATEWAY (5), SESSION_BINDING
  (6, opaque), ROLE (10: repeater/gateway/BBS/internet-
  bridge), plus ORIGIN/LAST_RELAY/PATH for multihop. Unknown
  TLVs are preserved verbatim when forwarding, and the BBS
  transport keeps header + raw trailer untouched (fragment
  payloads are core bytes; the trailer is stripped only for
  reassembly and kept on the header).

Built against the gateway spec in dxjungle PR #1
(`docs/junglelink-bbs-public.md`). JL5 is the audio-mode name
for this BBS-via-radio link; BBS will be expanded further in
later versions (see "Feedback for Codex" at the end).


## Nederlands

Sinds v0.2.25 bestaat het **BBS-tabblad alleen in Monkey
Talkie-modus (Bluetooth)** — verborgen in Audio-modus
(overschakelen naar Audio terwijl je erop zit brengt je
terug naar Chats) — omdat BBS via radio door de Monkey
Talkie gaat. In het tabblad zitten twee duidelijk
gescheiden clients:

1. **📻 BBS via Monkey Talkie (gateway)** — bezoek de publieke
   JungleBBS-room via JL1-radio door een gatewaystation
   (hieronder), frames via Bluetooth sub-op 5 / EVENT kind 9.
2. **🌐 BBS via internet** — de volledige JungleBBS-internetclient
   (v0.2.23): log in met hetzelfde DX Jungle-account als op de
   website en bedien de BBS-terminal vanaf je telefoon — bulletins,
   mail, wie is online, bestanden, games, sysop-pagina. Deze login
   gebruikt de radioclient ook voor zijn eenmalige grants, dus log
   daar eerst in.

### Inloggen

1. Open het tabblad **BBS**.
2. Server: `https://dxjungle.nl` (standaard), of je eigen
   thuisserver (hieronder).
3. Vul je DX Jungle-gebruikersnaam en -wachtwoord in, tik **Login**.
4. Gebruik de snelknoppen **B** (bulletins), **M** (mail), **O** (wie
   is online), **L** (laatste callers), **H** (help), **Q** (bye), of
   typ een commando: `AREA`, `LIST`, `NEXT`, `PREV`, `READ <id>`,
   `POST`, `REPLY <id>`, `SEND`, `U` users, `F` files, `N` nodes,
   `G` games, `S` sysop. Tijdens het schrijven slaat een regel met
   alleen `.` het bericht op en breekt `/cancel` af.
5. **📡 Signal Reporter** toont de laatste Jungle Signal
   Reporter-spots (PSK Reporter) — wie hoorde wie, band, mode,
   frequentie, grids, afstand en leeftijd — met dezelfde login.

De app stuurt elke 30 seconden een heartbeat zolang je BBS-sessie
actief is, zodat je zichtbaar blijft bij "wie is online". Verloopt de
loginsessie, dan meldt de app dat en vraagt opnieuw in te loggen.
Verkeerd wachtwoord, server uit en onbereikbare server krijgen elk
een eigen duidelijke melding.

### Thuisserver

Draai je de DX Jungle-site thuis? Zet de thuisserver aan en vul het
adres in bij Server, bijv. `http://192.168.1.10:8080` of
`https://jungle.local`. Via gewoon `http://` gaat je wachtwoord
onversleuteld over het netwerk; de app waarschuwt daarom en vraagt
eerst bevestiging — doe dat alleen op je eigen LAN en gebruik
`https://` zodra de server dat aanbiedt. Een adres zonder schema
wordt als `https://` gelezen, nooit stilletjes als plain HTTP.

### Wachtwoordveiligheid

- "Remember password" staat uit tenzij je het aanvinkt. Aangevinkt
  wordt het wachtwoord versleuteld bewaard met een sleutel in de
  Android Keystore (AES-256-GCM); er staat alleen ciphertext, nooit
  plaintext, en een back-up kan er niets mee. Niet aangevinkt blijft
  het wachtwoord alleen in het geheugen.
- De loginsessie-cookie blijft alleen in het geheugen. **Logout**
  wist het onthouden wachtwoord, het wachtwoordveld en de sessie.
- Het wachtwoord komt nooit in de berichtgeschiedenis of een log.

### BBS via JL1-radio (gateway)

De publieke JungleBBS-room, via de radio. De bijgewerkte
JungleLink Studio plus radio van een ingelogd lid op het
**thuisstation** is de gateway (daar zelf inschakelen, één bezoeker
tegelijk); je telefoon is de bezoeker. Beide kanten hebben internet
nodig (accountcontrole + centrale opslag) en dezelfde
radiofrequentie/mode (meestal 434.750 FM). Berichten staan centraal
onder je geverifieerde DX Jungle-account en zijn via een andere
gateway terug te lezen. Alles is **publiek** — iedereen die
meeluistert kan het lezen — en privémail bestaat op deze link niet.
**ENC/JL1E moet uit staan**; de app blokkeert verbinden zolang ENC
aan staat.

Thuisstation (gateway):

1. Log in, open JungleLink Studio, sluit radio-audio en CAT/PTT aan,
   stem af op de afgesproken frequentie, JL1E **Uit**, start RX.
2. Open **🍌 JungleBBS**, klap **Offer my radio as a BBS gateway**
   open en schakel het in. Houd het tabblad zichtbaar en RX/radio
   actief.
3. Geef je bezoeker het gateway-radio-ID, bijv. `login@19XX01`
   (fictief voorbeeld).

Bezoeker (deze app):

1. Log in in de sectie **🌐 BBS via internet** (zelfde account).
2. Controleer in **📻 BBS via JL1 radio** je TX-identiteit
   (Audio-modus: app-callsign; Monkey Talkie-modus: de callsign van
   de porto — dat moet je geregistreerde callsign of DX Jungle-ID
   zijn, en anders dan die van de gateway).
3. Vul het gateway-ID in (`login@19XX01` werkt), of tik **Active
   gateways**, en dan **Connect via radio**.
4. `LIST`, `READ <id>`, `POST`, `REPLY <id>`, `AREA GENERAL`,
   `HELP` bedienen de publieke room. `POST`: stuur onderwerp, stuur
   tekstregels, stuur een losse `.` om op te slaan; `/cancel` breekt
   het concept af. **MORE** haalt het volgende deel van een lang
   antwoord; **BYE** / Disconnect beëindigt het bezoek (je
   weblogin blijft actief).

Zo blijft het eerlijk: elke operatie haalt een eenmalige grant op
via HTTPS (je login + CSRF) die je account, sessie, TX-identiteit,
gateway, operatie en exacte opdracht bindt; alleen een willekeurig
eenmalig token reist over de radio — nooit je wachtwoord. Het
antwoord komt terug via JL1 (types 0xB/0xC/0xD, gericht, window 1)
en de app verifieert de exact ontvangen bytes tegen het
serverreceipt via HTTPS vóór ze worden getoond. Een timeout
betekent dat de uitkomst onzeker is: controleer de BBS (`LIST`)
voordat je opnieuw plaatst.

Monkey Talkie-modus (Bluetooth) heeft firmware met
JL1-BBS-frames nodig (binaire sub-op 5 + EVENT kind 9, HELLO
caps bit 16, SUBSCRIBE-mask 128); oudere firmware krijgt een
duidelijke melding "firmware te oud voor BBS via radio" en er
wordt niets verzonden. ENC aan in de porto weigert eveneens
vóór het zenden (publieke room). De terminal is een echte
client: statusregel (○ Disconnected / ◐ Connecting /
● Connected / ◐ Waiting / ⚠ Timeout) met gateway + sessie,
commando-invoer met LIST/HELP/POST/MORE/BYE-snelknoppen die
meebewegen met de sessiestatus (MORE alleen als er een
volgend deel is), output-scrollback en begrijpelijke
weigeringen. Architectuur (client nu, gateway-later met
headers/ext-trailer TLV's GATEWAY/SESSION_BINDING/ROLE):
zie het Engelse deel hierboven en `BbsLink.java`.

Gebouwd tegen de gateway-spec in dxjungle PR #1
(`docs/junglelink-bbs-public.md`). JL5 is de naam van de
audio-modus voor deze BBS-via-radio-link; BBS wordt in latere
versies verder uitgebreid (zie "Feedback for Codex" hieronder).


### Station-identiteit (SSID in APRS-stijl) en BBS-login

Station-identiteiten dragen een SSID in APRS-stijl (v0.2.25):
`CALL[-SSID]`, SSID 0..15, **-7 = porto/handheld**, SSID 0
= kale callsign (fictieve voorbeelden `PD1XYZ-7`,
`19XX01`). In Monkey Talkie-modus stuurt de app BBS-frames
dus als de volledige station-identiteit van de porto,
bijv. `PD1XYZ-7`, en de eenmalige grant draagt diezelfde
identiteit. **De SSID wordt client-side nooit gestript** —
niet in frame-headers, niet in de grant, niet in
ORIGIN/GATEWAY/LAST_RELAY. De server moet `PD1XYZ-7`
accepteren/matchen als de geregistreerde callsign
`PD1XYZ` (zelfde operator), of expliciet als aparte
station-identiteit van dat account registreren; anders
breekt BBS-login via de porto zodra de firmware `CALL-7`
rapporteert. Een gateway mag ook `login@19XX01-10` zijn
(voorgestelde SSID 10 = gateway/BBS); antwoorden aan de
kale call bereiken de `CALL-7`-bezoeker nog steeds,
antwoorden aan een andere SSID niet.

## Feedback for Codex (Android client, v0.2.25 testbuild)

- **BBS via Bluetooth is the route now**: BBS tab only in
  Monkey Talkie mode, sub-op 5 TX / EVENT kind 9 RX, caps
  bit 16, radio ACKs directed 0xC with 0xD, ENC on refuses.
  Firmware implements the same spec in parallel; first
  hardware round is the real proof. The audio-mode BBS
  transport code stays dormant in the app (not exposed).
- **Relay ext-trailer** (flags 0x20/0x40, TLVs incl.
  GATEWAY/SESSION_BINDING/ROLE) is implemented app-side and
  documented in docs/BT-COMPANION.md for the site repeater
  to adopt: repeater preserves src/dst/kind/session/msg_id/
  frag/core, appends/updates trailer only. `ext_len` is the
  total trailer length including length byte + magic.
- **CALL-7 grant identity (action needed)**: the handheld
  now reports/sends as `CALL-7` (APRS-style SSID, JL1's own radio setting, -7 default, fully separate from APRS,
  SSID 0 = bare call). The app sends the full identity in
  the grant POST (`identity: "PD1XYZ-7"`, fictional) and in
  every BBS frame header, unstripped by design. Please make
  the grant API + gateway accept/match `CALL-7` as the
  registered callsign's station (same operator), or
  explicitly as a separate station identity of the account,
  and reply to the full `CALL-7` (bare-call replies also
  reach the visitor; another SSID does not). Without this,
  BBS login via the Monkey Talkie breaks. Gateway identity
  may carry SSID 10 (`login@19XX01-10`); ORIGIN/GATEWAY/
  LAST_RELAY always carry full `CALL-SSID`.
- **Originator plotting**: relayed/RP traffic plots the
  originator in stations/chats/PSK, never the repeater
  (repeater only in ↻ details; own beacon = own station).
  Site repeater: preserve src/dst and set ORIGIN/LAST_RELAY
  to full station identities so clients can do this.
- **ENC spec** is written out in docs/BT-COMPANION.md
  (flag 0x10, ChaCha20-Poly1305, PBKDF2 salt/8192, AAD,
  nonce, test-vector reference) for Studio/Codex parity.

## Feedback for Codex (Android client, v0.2.24)

- **JL5 naming**: JL5 is the audio-mode name for the
  BBS-via-radio link (confirmed for the v0.2.24 release); built
  against dxjungle PR #1 head `bd1b5d74` (2026-12-25 16:39Z),
  `docs/junglelink-bbs-public.md` + `site/api/junglelink-bbs.php`.
  Keep app, Studio and firmware on this one name as BBS expands.
- **Grant API contract stability**: the app depends on
  `GET /api/junglelink-bbs.php` → `{csrf, gateways:[{identity,
  username}], publicOnly}`, `POST {action:"grant",identity,
  gateway,operation,link,command}` → `{request,token,gateway}`,
  `POST {action:"verify",request,wire}` → `{verified}`, visitor
  error text on 409, and command cleaning = trim + strip controls
  (wire command must equal granted command). Please version or
  freeze this contract before Android/handheld clients multiply.
- **Gateway discovery**: the GET status list already serves as a
  discovery/list endpoint (the app's "Active gateways"); a
  frequency/mode field per gateway would help visitors tune
  without asking out-of-band.
- **Receipt verify endpoint**: works as documented; note the
  180 s grant expiry also bounds verify, so slow manual-PTT
  visitors can lose verification of a reply they did receive.
  A verify window tied to the link (120 s after relay) instead of
  grant issue would be kinder.
- **Fragment size**: gateway accepts ≤180-byte fragments; the
  Monkey Talkie TX packet caps payloads at 64 bytes, so the app
  fragments at 64 over Bluetooth — please keep accepting smaller
  fragments (fragCount ≤ 18 still bounds a request to ~1.1 KB
  that way, enough for the 1000-byte command cap + JSON).

---

*JL1 Chat and JungleBBS are developed by
[DX Jungle](https://dxjungle.nl) (Dev-Monkey). Keep things
Monkey Proof. 🍌*
