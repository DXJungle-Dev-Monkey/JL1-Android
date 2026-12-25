# JL1 Chat installeren op Android

🌍 [English](INSTALL-EN.md) · **Nederlands**

**JL1 Chat** is de Android-app voor JungleLink JL1, het radio-dataprotocol
van **[DX Jungle](https://dxjungle.nl)** (Dev-Monkey). Je telefoon praat
akoestisch met je portofoon — microfoon en luidspreker ernaast, geen kabels
nodig — en is compatibel met JungleLink Studio op dxjungle.nl en de Monkey
Talkie 950 Pro.

> **Je hebt géén ontwikkelaarsmodus nodig.** Geen USB-debugging, geen
> computer, geen account. Alleen het APK-bestand downloaden en openen.

## Wat je nodig hebt

- Een Android-telefoon met **Android 7.0 of nieuwer**
- ± 1 MB vrije ruimte (de app is 738 KB)
- Voor de eerste test: een tweede telefoon met JL1 Chat, JungleLink Studio
  op dxjungle.nl, of een portofoon op 434.750 FM

## Stap 1 — Downloaden

Download de nieuwste versie:
**[JL1Chat-v0.2.24.apk](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases/latest/download/JL1Chat-v0.2.24.apk)**

Alle versies staan op de
[releases-pagina](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases).
De mooie downloadpagina om te delen met testvrienden, in het Nederlands en
Engels:
[dxjungle-dev-monkey.github.io/JL1-Android](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=nl)
([Engelse versie](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=en))

Controle (optioneel, voor de zekerheid): de SHA-256 van v0.2.24 is
`618b5825cd500d7cca6b45f864e5dd5080c16c24c7e93c90cd55f44520c85fec`.

## Stap 2 — Het bestand openen

- Tik in je browser op de downloadmelding, **of**
- open de app **Bestanden** (of "Mijn bestanden") → **Downloads** en tik op
  `JL1Chat-v0.2.24.apk`.

Zie je geen installatievraag? Kijk dan onder
[Problemen oplossen](#problemen-oplossen).

## Stap 3 — "Onbekende apps installeren" toestaan

JL1 Chat staat (nog) niet in de Play Store, dus Android vraagt één keer om
toestemming. Dat is normaal voor apps buiten de Play Store:

1. Er verschijnt een melding dat je browser (of Bestanden) geen apps mag
   installeren. Tik op **Instellingen**.
2. Zet **"Toestaan van deze bron"** / **"Onbekende apps installeren"** aan
   voor die app (je browser of Bestanden).
3. Ga terug en tik opnieuw op het APK-bestand.

Waar het precies staat verschilt per merk:

- **Samsung:** Instellingen → Apps → ⋮ (menu rechtsboven) → Speciale
  toegang → Onbekende apps installeren → kies je browser/Bestanden → aan.
- **Pixel / stock Android:** Instellingen → Apps → Speciale app-toegang →
  Onbekende apps installeren → kies je browser/Bestanden → aan.
- **Xiaomi / Redmi / POCO:** Instellingen → Apps → Machtigingen →
  Installeren via onbekende bronnen → kies je browser/Bestanden → aan.
- **Andere merken:** zoek in Instellingen op "onbekende apps".

Je geeft deze toestemming per app (browser óf Bestanden), niet voor je hele
telefoon, en je kunt hem later altijd weer uitzetten.

## Stap 4 — Play Protect (als dat verschijnt)

Soms zegt Google Play Protect dat de app "niet gecontroleerd" is of
"geblokkeerd om je te beschermen". JL1 Chat is een kleine testapp van
DX Jungle en staat niet in de Play Store, dus Play Protect kent hem niet.
Wil je toch installeren:

1. Tik op **Meer details** (of "Details bekijken").
2. Tik op **Toch installeren**.

Verschijnt alleen **OK** en geen "Toch installeren"? Open dan de Play Store
→ profielicoon → Play Protect → tandwiel → zet "Apps scannen met Play
Protect" tijdelijk uit, installeer JL1 Chat, en zet het daarna weer aan.

## Stap 5 — Eerste keer openen en instellen

1. Open **JL1 Chat** (de aap met zonnebril en DX JUNGLE-pet). 🦍
2. Sta de **microfoon** toe als de app daarom vraagt — dat is je ontvanger.
   Zonder microfoon kan de app niets ontvangen.
3. Ga naar **Settings** en vervang de callsign **`NOCALL`** door je eigen
   call (bijv. `PD1XYZ` of `19XX01`). Vul ook je grid in (bijv. `JO22NC`).
4. Optionele permissies, alleen als je ze gebruikt:
   - **Locatie** — alleen als je *Send location* op Grid of Grid+GPS zet
     (standaard uit). Dan gaat je grid (en bij Grid+GPS je coördinaten)
     mee in je berichten, zichtbaar voor iedereen die je hoort.
   - **Bluetooth** — alleen voor de experimentele Monkey Talkie-modus in
     Settings. Voor normaal gebruik niet nodig.
   - **Notificaties** — alleen in Monkey Talkie-modus: een stille
     notificatie (geen geluid) houdt de Bluetooth-verbinding open als
     het telefoonscherm in slaapstand gaat en toont het aantal
     ongelezen berichten. Je kunt er ook mee verbreken.
   - **Internet** — alleen als je PSK Reporter aanzet (standaard uit).

## Stap 6 — Eerste test

### Telefoon naar telefoon (makkelijkste start)

1. Installeer JL1 Chat op twee telefoons, zet op beide je eigen callsign.
2. Beide op snelheid **Robust** (Settings), volume flink open, telefoons
   dicht bij elkaar.
3. Stuur op de ene telefoon **Quick Send → 03 QRV JL1** en kijk of het op
   de andere verschijnt. Je ziet de audio-scope meebewegen.
4. Stuur daarna een gericht bericht heen en weer om de ACK te zien.

Geen tweede telefoon? Open JungleLink Studio op
[dxjungle.nl](https://dxjungle.nl) op een computer en houd de telefoon bij
de luidspreker/microfoon.

### Via je portofoon (434.750 FM)

1. Porto op **434.750 FM**, squelch open als dat kan, volume gemiddeld.
2. Telefoon naast de luidspreker van de porto: de app luistert continu mee
   en decodeert wat er binnenkomt.
3. Om te zenden: typ je bericht, de app vraagt je de **PTT ingedrukt te
   houden**, en speelt dan het JL1-audio via de telefoonspeaker de
   porto-microfoon in. Liever handsfree? Settings → Modem → **PTT mode:
   VOX** (met VOX aan op de porto): de app speelt dan meteen, met een
   lead-in-toon (VOX delay 0–1000 ms, standaard 300 ms), en de porto
   sleutelt zelf — ⚠ hij zendt dan automatisch bij elk bericht,
   ACK-antwoord, CQ, HELLO/beacon en Quick Send. Manual PTT blijft de
   standaard; VOX geldt niet in Monkey Talkie-modus.
4. Begin met **Robust** en een bescheiden TX-niveau (Settings). Te hard
   audio wordt door de FM-limiter vervormd en decodeert slecht. Kijk naar
   de audio-scope: schone pieken, geen clipping.
5. Een Monkey Talkie met JL1-decoder aan (MENU 0 4 7) hoort je CQ, en zijn
   Quick Send verschijnt in de app.

Luister eerst, en zend alleen waar je vergunning en de lokale regels dat
toestaan.

### Monkey Talkie via Bluetooth, scherm uit

Settings → Connection → **Monkey Talkie (Bluetooth)**, scan en tik op je
porto (JL1-decoder aan: MENU 0 4 7; Bluetooth aan: MENU 0 9 2 1).
Zolang je verbonden bent houdt een stille notificatie — *"JL1 Chat —
Monkey Talkie connected"* — de verbinding open als het telefoonscherm
in slaapstand gaat, zodat JL1-berichten blijven binnenkomen in Chats en
All messages, met het rode unread-bolletje en een ongelezen-teller op
de notificatie (geen geluid). Gaat de porto buiten bereik of uit, dan
verbindt de app zelf opnieuw met groeiende pauzes (2 s tot 60 s); de
status staat in Settings en op de notificatie. Verbreken in Settings
of via de notificatie stopt alles voor deze app-sessie.

**Nieuw in v0.2.24 — BBS, versleuteling, emoji, Quick-knop:**
het **BBS-tabblad** heeft twee gescheiden clients: **📻 BBS
via JL1-radio (JL5 audio-modus)** bezoekt de publieke
JungleBBS-room via een gatewaystation (alleen publiek, ENC
uit, geen wachtwoord in de ether) en **🌐 BBS via internet**
is de volledige JungleBBS-terminal met je DX Jungle-account —
BBS wordt later verder uitgebreid. **Settings → Encryption**
(standaard uit, op hardware geverifieerd) versleutelt de
woorden van chat/CQ/Quick Send met een gedeelde passphrase;
⚠ versleuteld verkeer is op amateur-/PMR-/CB-banden in veel
landen mogelijk niet toegestaan — controleer je lokale
regels; in Monkey Talkie-modus leeft de sleutel in de porto
en zet je hem via Bluetooth. Emoji/UTF-8 versturen schoon,
een ⚡ Quick-knop naast Send opent de bewerkbare templates,
de gesprekschips scrollen zijwaarts en Bluetooth-verzendingen
gaan in een wachtrij met bad-frame auto-retry.
Berichtenhistorie/verwijderen en ACK-retries (max 3
standaard) uit v0.2.17 zijn er nog steeds.

**Nieuw in v0.2.17 — historie, ACK-retries, watchdog:**
verzonden en ontvangen berichten worden op de telefoon
bewaard en komen na een app-herstart terug (per chat en in
All messages, met ACK-status en ongelezen-vlaggen); lang
indrukken op een bubbel verwijdert een bericht (met Undo),
een hele chat wissen kan ook, of alles wissen via
Settings → Message history. Een gericht bericht probeert het
nu standaard maximaal **3 keer** (Settings → ACK retries
kiest 1–5): de bubbel toont de poging en de volgende poging,
daarna een duidelijke opgegeven-status — tik erop voor
**Send again**; een late ACK maakt er alsnog het groene ✓
van. Op oude telefoons herstart een watchdog dode ontvangst
vanzelf met zichtbare status, vertraagt de waterfall zichzelf
in plaats van vast te lopen, en toont Settings → Audio debug
de ontvangstgezondheid plus signaaladvies in gewone taal:
Robust heeft een schoon signaal nodig, geen harder signaal
(te zacht / goed / heet / clipping, doel-piek -24..-6 dBFS
terwijl een signaal hoorbaar is).

**Identiteit in de porto + ACK-vinkje (v0.2.15):** in Monkey
Talkie-modus leeft de identiteit in de porto — er is in die
modus geen app-callsign, grid of send-location-instelling (je
Audio-instellingen blijven bewaard). Settings toont de
porto-identiteit alleen-lezen (callsign, grid,
send-location-modus); wijzig hem op de porto: callsign
MENU 0 8 6 1, send location MENU 0 4 7 7, vaste positie
MENU 0 6 9. Oudere firmware toont "identity unknown — update
radio firmware". De app stuurt alleen platte tekst ("CQ",
"HELLO", je bericht, een Quick Send-template) en de porto zet
er zijn eigen identiteit bij. Een ACK is een groen ✓ op je
verzonden berichtbubbel — nooit een aparte bubbel,
unread-bolletje of geluid; tijdens het wachten staat er
"… waiting ACK" en een weigering toont de reden op de bubbel.

**Versturen via Bluetooth:** chat, CQ, HELLO, de beacon van
5 minuten (schakelaar op de Stations-tab) en Quick Send in
Monkey Talkie-modus versturen allemaal via de porto met het
binaire JL1-verzoek (productiefirmware heeft geen
terminalcommando's); handmatig chatten en ontvangen is
bevestigd op hardware. Elke knop toont queued/weigering waar
je tikte (headerstatus, toast, chatbubbel) — Quick
Send-bubbels tonen alleen de template, want de porto zet er
zijn eigen callsign voor. Het scopepaneel is in deze modus
verborgen en de microfoon blijft uit. Herhaalde berichten
verschijnen één keer met een ×N-teller. Chatbubbels tonen
alleen het bericht (`CQ PD1XYZ JO22NC` → `CQ`, Quick Send →
de template); tik op een bubbel voor callsign, grid, GPS,
afstand, tijd en ACK-status, en tik op een station (of
station-chip) om meteen te chatten, invoerveld gefocust.
Invoerveld en Send-knop schuiven mee omhoog boven het
toetsenbord. Oudere firmware zonder binaire
JL1-ondersteuning ontvangt nog wel — update de Monkey
Talkie-firmware om via Bluetooth te versturen.

**Bluetooth-schrijffix (v0.2.12):** verbinden met de Monkey Talkie
kon mislukken doordat HELLO/CMD-frames verminkt bij de porto
aankwamen (de porto antwoordde "bad-frame" en de app liep in een
timeout), terwijl ontvangen wel werkte. De app schrijft nu
geserialiseerd en rustig (één chunk tegelijk, 60 ms pauze,
write-with-response waar mogelijk, begrensde retries) en herhaalt
HELLO als de porto toch bad-frame antwoordt. In de console zie je
nu ook schrijftype, MTU en chunkgrootte.

**Elk bericht zichtbaar + geluid (v0.2.11):** een gericht bericht
landt altijd in All messages en onder de chat van de afzender
(automatisch aangemaakt, station erbij) — ook als het aan de
callsign van de porto gericht is in plaats van de callsign in de
app; verkeer voor andere stations blijft ook in Channel zichtbaar.
Er klinkt een kort notificatiegeluid als er een bericht binnenkomt
(ook met het scherm uit); uitzetten kan onder Settings → Received
messages. Stille modus en Niet storen worden gerespecteerd.

**Onthouden porto + inhalen (v0.2.10):** je Monkey Talkie wordt na
de eerste keer verbinden onthouden, en als de app start in Monkey
Talkie-modus verbindt hij vanzelf opnieuw — niet meer eerst naar
Settings. Verbreken blijft gerespecteerd tot je zelf weer verbindt
of de app herstart; met **Forget this Monkey Talkie** in Settings
vergeet de app de porto (scan om een andere te kiezen). Berichten
die de porto logde terwijl je niet verbonden was, worden bij
opnieuw verbinden alsnog in Chats opgehaald in plaats van
overgeslagen.

**Batterij-tip:** zonder JL1 Chat uit van batterij-optimalisatie voor
de betrouwbaarste verbinding met het scherm uit. Settings → Monkey
Talkie toont of de app al is uitgezonderd en heeft een knop naar de
systeem-batterijinstellingen — kies daar JL1 Chat en *Onbeperkt* /
*Niet optimaliseren*. Sommige telefoons stoppen achtergrond-apps
alsnog; is de verbinding met het scherm uit toch weggevallen, verbind
dan gewoon opnieuw.

## Updaten

Download de nieuwe APK van de releases-pagina en open hem zoals hierboven.
Omdat alle officiële versies met dezelfde sleutel zijn ondertekend,
installeert een nieuwe versie gewoon over de oude heen — je instellingen
blijven staan. De-installeer de oude versie **niet** eerst, dat is nergens
voor nodig.

> Bouw je zelf uit de broncode, of gebruik je een CI-artifact van GitHub?
> Die zijn met een andere (debug-)sleutel ondertekend en installeren
> **niet** als update over de officiële versie. Android weigert dat
> terecht. Voor updates: altijd de APK van de releases-pagina.

## Problemen oplossen

**Er komt geen installatievraag als ik op het bestand tik**
Open het bestand via **Bestanden → Downloads** in plaats van via een
chat-app of e-mail; sommige apps openen APK's niet goed. Controleer ook of
het bestand echt `JL1Chat-v0.2.24.apk` heet en volledig is gedownload
(738 KB) — download opnieuw als het kleiner is.

**"App niet geïnstalleerd"**
Meestal één van deze: te weinig vrije ruimte, een beschadigde download
(opnieuw downloaden), of er staat al een versie met een andere handtekening
op je telefoon (bijv. een zelfgebouwde of CI-versie). In dat laatste geval:
verwijder die versie eerst en installeer daarna de officiële APK. Let op:
je instellingen gaan dan verloren.

**Update wordt geweigerd / "conflicterend pakket"**
De nieuwe APK heeft een andere handtekening dan de geïnstalleerde versie.
Gebruik de officiële APK van de
[releases-pagina](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases)
— die updatet altijd over een eerdere officiële versie heen.

**De app hoort niets**
Microfoon-permissie gegeven? Squelch van de porto open? Telefoon dichter
bij de luidspreker, volume omhoog, en kijk naar de audio-scope: zie je
pieken als er JL1-audio binnenkomt? Echo-/ruisonderdrukking van de telefoon
staat in de app al uit; een hoesje over de microfoon helpt niet mee. 😉

**Berichten komen verminkt of niet aan bij zenden**
TX-niveau lager (Settings), snelheid op Robust, telefoon iets verder van
de porto-microfoon. FM-limiters houden niet van hard data-audio.

**Moet de app open blijven staan?**
Om in Audio-modus te ontvangen wel: er is nog geen
achtergrond-ontvangst. Je berichten en instellingen worden wel op de
telefoon bewaard — de historie komt na een herstart terug.

## Meer weten

- Website en JungleLink Studio: [dxjungle.nl](https://dxjungle.nl)
- Broncode en releases: [github.com/DXJungle-Dev-Monkey/JL1-Android](https://github.com/DXJungle-Dev-Monkey/JL1-Android)
- Het JL1-protocol: [github.com/DXJungle-Dev-Monkey/JungleLink-JL1](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1)
- Monkey Talkie 950 Pro firmware: [github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro](https://github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro)
- Monkey Talkie web flash tool (JL1 Chat Edition v1.0.14): [dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro](https://dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro/)

JL1 Chat wordt ontwikkeld door **DX Jungle (Dev-Monkey)** —
[dxjungle.nl](https://dxjungle.nl). *Keep things Monkey Proof.* 🍌

## Goed decoderen — waar je op let

JL1 is data verstopt in audio, dus schone audio is alles. Android-
spraakbewerking (automatische volumeregeling/AGC, ruisonderdrukking,
echo-onderdrukking) sloopt data-audio; JL1 Chat schakelt die uit en pakt
rauwe microfoonaudio op. In **Settings → Audio debug** controleer je dat
(bron Unprocessed/Auto, AEC/NS/AGC uit, live peak/RMS).

- **Porto-volume niet te hard:** houd de scope groen. Rode
  **CLIPPING — TE HARD**-rand = porto zachter of telefoon verder van de
  luidspreker. Amber HOT = dicht tegen de grens.
- **Squelch open** als dat kan, zodat pakketbeginnen niet worden afgekapt.
- **Telefoon dicht bij de luidspreker, microfoon vrij** (let op het
  hoesje), redelijk rustige omgeving.
- **Begin op Robust**, TX-niveau bescheiden (FM-limiters vervormen hard
  audio).
- **App open laten staan** tijdens ontvangst.
- **Decodeert het nog niet?** Kijk in Settings → Audio debug (peak/RMS,
  clipping-teller van de laatste 10 s), probeer RX trim omlaag bij een
  heet signaal, en tik op **Copy debug report** om het rapport door te
  sturen naar DX Jungle.
