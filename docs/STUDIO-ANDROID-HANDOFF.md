# Android build handoff — public JungleBBS + VOX

DX Jungle / Dev-Monkey. Read this before implementing the next JL1 Chat build.
This PR is documentation, public fixtures and an audio reference only: **no APK,
native BBS implementation, firmware release or production deployment is included**.

## Scope and implementation order

1. Match the Studio VOX lead in Audio mode while preserving Manual PTT and Bluetooth.
2. Add a dedicated **JungleBBS / Public room** screen as an authenticated radio
   visitor: choose a gateway, connect, LIST/READ/POST/REPLY, MORE and Disconnect.
3. Optionally add an explicit **Offer my radio as gateway** switch after visitor
   interoperability works. It must start Off each launch and stop when its approved
   foreground/radio conditions disappear.

The owner's selected first step is **public room only**. All gateways use the
existing central JungleBBS storage. A post left through one station can be read
through another. Private radio mail, offline store/forward, Android background
gateway service and Monkey Talkie firmware BBS support are separate future work.

## Source of truth

- [Public BBS contract, HTTP operations and wire flow](PUBLIC-BBS-V1.md)
- [Exact VOX audio algorithm and Android integration points](VOX-LEAD-V1.md)
- [Public, non-operational fixtures](fixtures/studio-handoff-v1.json)
- [Standalone VOX reference](../examples/vox-lead-reference.mjs)
- Public protocol project: https://github.com/DXJungle-Dev-Monkey/JungleLink-JL1

The website implementation is on its **staging/development branch**, not guaranteed
to be installed on production. If the BBS endpoint returns 404/401 or an unsupported
shape, show a clear unavailable/sign-in state; leave ordinary offline JL1 chat alone.
Do not invent an online gateway, BBS reply or successful post for the UI.

## Preserve the existing app

The current app already has `PttSettings`, `AudioEngine.playTx`, TX queue, Stop,
ACK tracking, PSK Reporter, Bluetooth binary sending and a normal chat decoder.
Reuse them. No modem/FEC or common framing rewrite is requested. Keep the ape,
DX Jungle branding, EN/NL text, familiar message controls and existing saved history.

The existing Android 1000 Hz VOX lead differs from the new Studio sweep. Implement
the new Audio/VOX lead in `PttSettings.withLeadIn`, before AudioTrack upsampling.
Manual PTT stays Manual; Bluetooth packet sends get no phone audio prefix. Preserve
explicit stored choices. Test against the shared float samples before PCM conversion.

For BBS use a **separate opt-in transport/session**, with type B request, C response
and **D ACK**. D was historically reserved for mail; it is not private mail in this
public profile. Map data to the existing fragmentation/ARQ only inside the adapter.
Keep its ACK namespace separate from normal CHAT/ACK. Start with half-duplex window
1 and existing bounded peer/retry rules. Unknown/unselected types stay ignored.
Never execute received free-form CHAT text (`POST`, `login@...`, etc.) as a command.
The `login@19PD12` shorthand is a **locally entered gateway address**, not a password
or remote command. Resolve it through the authenticated grant operation.

## Login is new Android work, not a callsign field

Ordinary JL1 remains usable without an internet account. **BBS does not.** Both
visitor and gateway need an enabled DX Jungle account, internet and an authenticated
HTTPS session. A typed callsign/Jungle ID is only a radio identity and cannot prove
account ownership.

The server currently uses the existing website login and same-origin session cookie,
then returns a CSRF token from the authenticated BBS GET. The native app still needs
a reviewed account/session integration. A same-origin HTTPS WebView/controller or
an authenticated native HTTPS client are implementation options; a Custom Tab login
must not be assumed to share the native HTTP cookie jar automatically. Preserve
Secure/HttpOnly/SameSite rules. Do not disable WebView origin checks, expose a generic
JavaScript bridge to arbitrary pages, ask the gateway for the visitor password or
put account cookies/CSRF tokens on air.

Only the narrowly scoped, short-lived, exact-command grant token belongs in the
radio request. Keep it out of chat history, logs, screenshots and normal message
exports. Do not call the ordinary web BBS API under the gateway owner's account:
that would attribute the visitor's actions to the wrong person. Use the public
adapter endpoints in the contract.

For a first Audio-mode BBS build, require an explicitly configured automatic keying
path (VOX with the radio VOX enabled), because the adapter must promptly ACK replies.
Keep Manual available for ordinary chat; do not silently enable VOX for BBS. Keep BBS
over Monkey Talkie Bluetooth disabled until the raw B/C/D path and ACK ownership
have been checked against matching firmware. Never fall back to sending BBS JSON
as an ordinary plaintext CHAT message.

## UI requirements

- Clearly say **Public room — anyone listening can read this** and **internet/login
  required**. No Mail/Inbox or encryption promise. This initial BBS needs JL1E Off.
- Gateway ID field, real available-gateway suggestions, Connect and Disconnect.
  Use the actual radio destination returned by the grant response, not the typed
  account alias, for the RF header. Use a distinct owned TX identity at each end.
- A compact scrolling terminal, visible prompt/input and quick LIST / POST / HELP /
  More controls. POST asks subject, then text lines; a standalone `.` saves.
- Keep the **raw UTF-8 response string** until HTTPS receipt verification succeeds.
  Parsing and reserializing JSON changes byte order/escapes and can fail verification.
  Do not show an unverified radio string as a server-confirmed "MESSAGE SAVED".
- Single pending operation, disabled double-send, bounded timeout, explicit uncertain
  result on lost response. Retries reuse the same grant/request, never a new POST
  grant blindly. Preserve the existing ARQ duplicate protections.
- Clear Stop BBS/Stop TX, cancellation while fetching/leading/transmitting, and no
  delayed TX after Stop. Visible foreground gateway state, real lease expiry and
  one visitor per gateway. No automatic reconnect or gateway enable on startup.
- BBS frames go to their own terminal, not PSK Reporter or ordinary RP repeating.

## Acceptance before an Android release

1. Run existing JVM tests and APK build using repository build instructions.
2. Run the provided Python/Node fixture checks; port the VOX samples into JVM tests.
3. Decode the B/C/D frame fixtures; test fragmented request/reply, partial/final ACK,
   loss, duplicates, reordering and Stop. Normal CHAT/ACK must remain unaffected.
4. Prove real account login, CSRF, registered ID binding and exact-command grants.
   Verify wrong account, wrong gateway, changed command/receipt and expired grant
   are rejected; private mail remains unavailable.
5. Connect Android ↔ updated Studio over captured audio, POST once, repeat the same
   request and verify one saved post. Read it through a second gateway. Test MORE,
   Unicode, draft cancellation, lease loss and reconnect.
6. Field-test radio VOX threshold/hang time, speaker/USB audio levels, frequency/mode,
   half-duplex turnaround, screen/keyboard, PTT release and interruptions. Fixture
   and Studio results are not Android/on-air test results.

Do not merge/release/flash as part of this handoff. Encryption preparation is a
separate draft, not a prerequisite for this plaintext public BBS phase.

## Related compact repeater convention

Studio now emits `RP:<original message>` rather than `RP -- SOURCE: message`.
Treat both prefixes case-insensitively as already repeated: never repeat them again
or report a locator inside them as the repeater’s own PSK Reporter position. The
original sender is no longer automatically inserted; the RF header is the repeater.
Own RP rows are retained but hidden in ordinary Studio view and can be shown with
Debug. This is display policy, not permission to discard received ordinary chat.
Public BBS control/data frames are not RP CHAT and must never enter that repeater.
