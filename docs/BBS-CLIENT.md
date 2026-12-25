# JungleBBS client in JL1 Chat

*By [DX Jungle](https://dxjungle.nl) (Dev-Monkey) — credits: DXJungle.nl*

## English

JL1 Chat v0.2.24 splits the **BBS tab**
into two clearly separate clients:

1. **📻 BBS via JL1 radio (gateway, JL5 audio mode)** — visit the public JungleBBS
   room over JL1 radio through a gateway station (below).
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

Audio mode works with any radio next to the phone (manual PTT
prompts per frame, or VOX). Monkey Talkie (Bluetooth) mode needs
firmware with JL1 BBS frames (binary sub-op 5 + EVENT kind 9);
older firmware gets a clear "needs a firmware update, or use Audio
mode" message and nothing is sent.

Built against the gateway spec in dxjungle PR #1
(`docs/junglelink-bbs-public.md`). JL5 is the audio-mode name
for this BBS-via-radio link; BBS will be expanded further in
later versions (see "Feedback for Codex" at the end).


## Nederlands

JL1 Chat v0.2.24 splitst het
**BBS-tabblad** in twee duidelijk gescheiden clients:

1. **📻 BBS via JL1 radio (gateway, JL5 audio-modus)** — bezoek de publieke
   JungleBBS-room via JL1-radio door een gatewaystation (hieronder).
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

Audio-modus werkt met elke radio naast de telefoon (handmatige
PTT-prompts per frame, of VOX). Monkey Talkie-modus (Bluetooth)
heeft firmware met JL1-BBS-frames nodig (binaire sub-op 5 + EVENT
kind 9); oudere firmware krijgt een duidelijke melding "firmware
update nodig, of gebruik Audio-modus" en er wordt niets verzonden.

Gebouwd tegen de gateway-spec in dxjungle PR #1
(`docs/junglelink-bbs-public.md`). JL5 is de naam van de
audio-modus voor deze BBS-via-radio-link; BBS wordt in latere
versies verder uitgebreid (zie "Feedback for Codex" hieronder).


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
