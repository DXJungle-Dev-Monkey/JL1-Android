# Installing JL1 Chat on Android

🌍 **English** · [Nederlands](INSTALL.md)

**JL1 Chat** is the Android app for JungleLink JL1, the radio data protocol
by **[DX Jungle](https://dxjungle.nl)** (Dev-Monkey). Your phone talks to
your handheld radio acoustically — microphone and speaker next to it, no
cables needed — and is compatible with JungleLink Studio on dxjungle.nl and
the Monkey Talkie 950 Pro.

> **You do NOT need developer mode.** No USB debugging, no computer, no
> account. Just download the APK file and open it.

## What you need

- An Android phone with **Android 7.0 or newer**
- About 1 MB of free space (the app is 738 KB)
- For your first test: a second phone with JL1 Chat, JungleLink Studio on
  dxjungle.nl, or a handheld radio on 434.750 FM

## Step 1 — Download

Download the latest version:
**[JL1Chat-v0.2.24.apk](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases/latest/download/JL1Chat-v0.2.24.apk)**

All versions are on the
[releases page](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases).
The download page to share with testers, in English and Dutch:
[dxjungle-dev-monkey.github.io/JL1-Android](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=en)
([Dutch version](https://dxjungle-dev-monkey.github.io/JL1-Android/?lang=nl)).

Check (optional, for peace of mind): the SHA-256 of v0.2.24 is
`618b5825cd500d7cca6b45f864e5dd5080c16c24c7e93c90cd55f44520c85fec`.

## Step 2 — Open the file

- Tap the download notification in your browser, **or**
- open the **Files** app (or "My Files") → **Downloads** and tap
  `JL1Chat-v0.2.24.apk`.

No install prompt? See [Troubleshooting](#troubleshooting).

## Step 3 — Allow "install unknown apps"

JL1 Chat is not in the Play Store (yet), so Android asks for permission
once. That is normal for apps outside the Play Store:

1. A prompt appears saying your browser (or Files) is not allowed to
   install apps. Tap **Settings**.
2. Turn on **"Allow from this source"** / **"Install unknown apps"** for
   that app (your browser or Files).
3. Go back and tap the APK file again.

Where exactly this lives depends on the brand:

- **Samsung:** Settings → Apps → ⋮ (top-right menu) → Special access →
  Install unknown apps → pick your browser/Files → on.
- **Pixel / stock Android:** Settings → Apps → Special app access →
  Install unknown apps → pick your browser/Files → on.
- **Xiaomi / Redmi / POCO:** Settings → Apps → Permissions → Install via
  unknown sources → pick your browser/Files → on.
- **Other brands:** search Settings for "unknown apps".

You grant this permission per app (browser or Files), not for your whole
phone, and you can turn it off again any time.

## Step 4 — Play Protect (if it appears)

Sometimes Google Play Protect says the app has not been checked, or is
"blocked to protect you". JL1 Chat is a small test app from DX Jungle and
is not in the Play Store, so Play Protect does not know it. To install
anyway:

1. Tap **More details** (or "View details").
2. Tap **Install anyway**.

Only an **OK** button and no "Install anyway"? Open the Play Store →
profile icon → Play Protect → gear icon → temporarily turn off "Scan apps
with Play Protect", install JL1 Chat, then turn it back on.

## Step 5 — First launch and setup

1. Open **JL1 Chat** (the ape with sunglasses and a DX JUNGLE cap). 🦍
2. Allow the **microphone** when the app asks — that is your receiver.
   Without the microphone the app cannot receive anything.
3. Go to **Settings** and replace the callsign **`NOCALL`** with your own
   call (e.g. `PD1XYZ` or `19XX01`). Enter your grid locator too
   (e.g. `JO22NC`).
4. Optional permissions, only if you use them:
   - **Location** — only if you set *Send location* to Grid or Grid+GPS
     (off by default). Your grid (and with Grid+GPS your coordinates) then
     goes out with your messages, visible to everyone who hears you.
   - **Bluetooth** — only for the experimental Monkey Talkie mode in Settings.
     Not needed for normal use.
   - **Notifications** — only in Monkey Talkie mode: a quiet notification
     (no sound) keeps the Bluetooth link open while the phone screen is
     asleep and shows the unread count. You can disconnect from it.
   - **Internet** — only if you turn on PSK Reporter (off by default).

## Step 6 — First test

### Phone to phone (easiest start)

1. Install JL1 Chat on two phones and set your own callsign on both.
2. Both on speed **Robust** (Settings), volume well up, phones close
   together.
3. Send **Quick Send → 03 QRV JL1** on one phone and watch it appear on
   the other. You will see the audio scope move.
4. Then exchange a directed message to see the ACK.

No second phone? Open JungleLink Studio at
[dxjungle.nl](https://dxjungle.nl) on a computer and hold the phone near
the speaker/microphone.

### Via your handheld radio (434.750 FM)

1. Radio on **434.750 FM**, squelch open if possible, volume moderate.
2. Phone next to the radio speaker: the app listens continuously and
   decodes what comes in.
3. To transmit: type your message, the app asks you to **hold the PTT**,
   then plays the JL1 audio through the phone speaker into the radio
   microphone. Prefer hands-free? Settings → Modem → **PTT mode: VOX**
   (with VOX switched on at the radio): the app then plays immediately
   with a lead-in tone (VOX delay 0–1000 ms, default 300 ms) and the
   radio keys itself — ⚠ it will transmit automatically for every
   message, ACK reply, CQ, HELLO/beacon and Quick Send. Manual PTT
   stays the default; VOX does not apply in Monkey Talkie mode.
4. Start with **Robust** and a modest TX level (Settings). Audio that is
   too loud gets distorted by the FM limiter and decodes poorly. Watch
   the audio scope: clean peaks, no clipping.
5. A Monkey Talkie with the JL1 decoder on (MENU 0 4 7) will hear your
   CQ, and its Quick Send will appear in the app.

Listen first, and only transmit where your licence and local rules allow
it.

### Monkey Talkie via Bluetooth, screen off

Settings → Connection → **Monkey Talkie (Bluetooth)**, scan and tap your
radio (JL1 decoder on: MENU 0 4 7; Bluetooth on: MENU 0 9 2 1). While
connected, a quiet notification — *"JL1 Chat — Monkey Talkie connected"*
— keeps the link open when the phone screen goes to sleep, so JL1
messages keep arriving in Chats and All messages with the red unread
badge and an unread count on the notification (no sound). If the radio
goes out of range or is switched off, the app reconnects by itself with
growing pauses (2 s up to 60 s); the status shows in Settings and on
the notification. Disconnect in Settings or from the notification
stops everything for this app session.

**New in v0.2.24 — BBS, encryption, emoji, Quick button:**
the **BBS tab** has two separate clients: **📻 BBS via JL1
radio (JL5 audio mode)** visits the public JungleBBS room
through a gateway station (public only, ENC off, no password
on air), and **🌐 BBS via internet** is the full JungleBBS
terminal with your DX Jungle account — BBS will be expanded
further later. **Settings → Encryption** (default off,
hardware-verified) encrypts chat/CQ/Quick Send words with a
shared passphrase; ⚠ encrypted traffic may not be allowed on
amateur/PMR/CB bands in many countries — check your local
rules; in Monkey Talkie mode the key lives in the radio and
is set over Bluetooth. Emoji/UTF-8 send cleanly, a ⚡ Quick
button beside Send opens the editable templates, the
conversation chips scroll sideways, and Bluetooth sends queue
with bad-frame auto-retry. Message history/delete and ACK
retries (max 3 by default) from v0.2.17 are still here.

**New in v0.2.17 — history, ACK retries, watchdog:** sent and
received messages are stored on the phone and come back after
an app restart (per chat and in All messages, with ACK state
and unread flags); long-press a bubble to delete a message
(with Undo), clear a whole chat, or clear everything in
Settings → Message history. A directed message now tries at
most **3 attempts** by default (Settings → ACK retries picks
1–5): the bubble shows the attempt and next try, then a clear
gave-up state — tap it for **Send again**; a late ACK still
turns it into the green ✓. On old phones a watchdog restarts
dead reception by itself with a visible status, the waterfall
paces itself down instead of freezing, and Settings → Audio
debug shows capture health plus plain-language signal
guidance: Robust needs a clean signal, not a louder one
(too soft / good / hot / clipping, target peak -24..-6 dBFS
while a signal is audible).

**Identity in the radio + ACK check (v0.2.15):** in Monkey
Talkie mode the identity lives in the radio — there is no app
callsign, grid or send-location setting in that mode (your
Audio-mode settings are kept). Settings shows the radio
identity read-only (callsign, grid, send-location mode);
change it on the radio: callsign MENU 0 8 6 1, send location
MENU 0 4 7 7, fixed position MENU 0 6 9. Older firmware shows
"identity unknown — update radio firmware". The app sends
plain text only ("CQ", "HELLO", your message, a Quick Send
template) and the radio adds its own identity. An ACK is a
green ✓ on your sent message bubble — never a separate bubble,
unread badge or sound; while waiting it shows "… waiting ACK",
and a refusal shows its reason on the bubble.

**Sending via Bluetooth:** chat, CQ, HELLO, the 5-minute
beacon (Stations tab toggle) and Quick Send in Monkey Talkie
mode all send through the radio with the binary JL1 request
(production firmware has no terminal commands); manual chat
sending/receiving is confirmed on hardware. Every button shows
queued/refusal feedback where you tapped (header status,
toast, chat bubble) — Quick Send bubbles show the template
only, because the radio prepends its own callsign. The scope
panel is hidden in this mode and the microphone stays off.
Retransmitted messages show once with a ×N count. Chat
bubbles show only the message (`CQ PD1XYZ JO22NC` → `CQ`,
Quick Send → the template); tap a bubble for callsign, grid,
GPS, distance, time and ACK status, and tap a station (or
station chip) to chat with it right away, composer focused.
The text field and Send button move up above the keyboard.
Older firmware without binary JL1 support still receives —
update the Monkey Talkie firmware to send via Bluetooth.

**Bluetooth write fix (v0.2.12):** connecting to the Monkey Talkie
could fail because HELLO/CMD frames arrived garbled at the radio
(it answered "bad-frame" and the app timed out), even though
receiving worked. The app now writes serialised and paced (one
chunk at a time, 60 ms gap, write-with-response where available,
bounded retries) and retries HELLO if the radio still answers
bad-frame. The console now also shows the write type, MTU and
chunk size.

**Every message visible + sound (v0.2.11):** a directed message
always lands in All messages and under the sender's chat (created
automatically, station included) — also when it is addressed to the
radio's callsign instead of the callsign in the app; traffic for
other stations also stays visible in Channel. A short notification
sound plays when a message comes in (also with the screen off);
turn it off under Settings → Received messages. Silent mode and
Do Not Disturb are respected.

**Remembered radio + catch-up (v0.2.10):** your Monkey Talkie is
remembered after the first connect, and starting the app in Monkey
Talkie mode reconnects it automatically — no trip to Settings
needed. Disconnect is respected until you connect again or restart
the app; **Forget this Monkey Talkie** in Settings clears the
remembered radio (scan to pick another one). Messages the radio
logged while you were disconnected are caught up into Chats on
reconnect instead of being skipped.

**Battery tip:** for the most reliable screen-off connection, exempt
JL1 Chat from battery optimisation. Settings → Monkey Talkie shows
whether the app is exempt and has a button to the system battery
settings — pick JL1 Chat there and choose *Unrestricted* / *Don't
optimise*. Some phones' battery killers can still stop background apps;
if the link died while the screen was off, just reconnect.

## Updating

Download the new APK from the releases page and open it as above. Because
all official versions are signed with the same key, a new version installs
right over the old one — your settings stay put. Do **not** uninstall the
old version first; there is no need.

> Building from source yourself, or using a CI artifact from GitHub? Those
> are signed with a different (debug) key and will **not** install as an
> update over the official version. Android refuses that, rightly so. For
> updates, always use the APK from the releases page.

## Troubleshooting

**No install prompt appears when I tap the file**
Open the file via **Files → Downloads** instead of via a chat app or
e-mail; some apps do not open APKs properly. Also check that the file is
really called `JL1Chat-v0.2.24.apk` and downloaded completely (738 KB) —
download it again if it is smaller.

**"App not installed"**
Usually one of these: too little free space, a damaged download (download
it again), or a version with a different signature is already on your
phone (e.g. a self-built or CI version). In that last case, uninstall
that version first, then install the official APK. Note: your settings
will be lost.

**Update refused / "conflicting package"**
The new APK has a different signature than the installed version. Use the
official APK from the
[releases page](https://github.com/DXJungle-Dev-Monkey/JL1-Android/releases)
— that always updates over an earlier official version.

**The app hears nothing**
Microphone permission granted? Radio squelch open? Move the phone closer
to the speaker, turn the volume up, and watch the audio scope: do you see
peaks when JL1 audio comes in? The phone's echo/noise suppression is
already switched off in the app; a case over the microphone does not
help. 😉

**Messages arrive distorted, or not at all, when transmitting**
Lower the TX level (Settings), set the speed to Robust, and hold the
phone a bit further from the radio microphone. FM limiters do not like
loud data audio.

**Does the app have to stay open?**
To receive in Audio mode, yes: there is no background receive
service yet. Your messages and settings are saved on the phone,
though — history comes back after a restart.

## More information

- Website and JungleLink Studio: [dxjungle.nl](https://dxjungle.nl)
- Source code and releases: [github.com/DXJungle-Dev-Monkey/JL1-Android](https://github.com/DXJungle-Dev-Monkey/JL1-Android)
- The JL1 protocol: [github.com/DXJungle-Dev-Monkey/JungleLink-JL1](https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1)
- Monkey Talkie 950 Pro firmware: [github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro](https://github.com/DXJungle-Dev-Monkey/Monkey-Talkie-950-Pro)
- Monkey Talkie web flash tool (JL1 Chat Edition v1.0.14): [dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro](https://dxjungle-dev-monkey.github.io/Monkey-Talkie-950-Pro/)

JL1 Chat is developed by **DX Jungle (Dev-Monkey)** —
[dxjungle.nl](https://dxjungle.nl). *Keep things Monkey Proof.* 🍌

## Decoding well — what to watch

JL1 is data hidden in audio, so clean audio is everything. Android voice
processing (automatic volume/AGC, noise suppression, echo cancellation)
destroys data audio; JL1 Chat switches it off and captures raw
microphone audio. You can verify that in **Settings → Audio debug**
(source Unprocessed/Auto, AEC/NS/AGC off, live peak/RMS).

- **Radio volume not too loud:** keep the scope green. Red
  **CLIPPING — TOO LOUD** border = turn the radio down or move the phone
  further from the speaker. Amber HOT = close to the edge.
- **Squelch open** if possible, so packet starts are not cut off.
- **Phone close to the speaker, microphone uncovered** (watch the case),
  reasonably quiet surroundings.
- **Start on Robust**, TX level modest (FM limiters distort loud audio).
- **Keep the app open** while receiving.
- **Still not decoding?** Check Settings → Audio debug (peak/RMS,
  clipping counter in the last 10 s), try RX trim down for a hot signal,
  then tap **Copy debug report** and send it to DX Jungle.
