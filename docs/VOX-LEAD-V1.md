# JL1 audio VOX lead-in v1

DX Jungle / Dev-Monkey. This describes the Studio implementation at commit
`bd1b5d743bd2c3bd1684df4c09b55b3c1af85064` on `feature/junglelink-studio`.
It is a TX audio preparation step, **not a change to the JL1 protocol or modem**.
Browser simulation/loopback tests pass; radio VOX thresholds still need field tests.

## Behaviour

- Studio CAT PTT On: keep the original keyed-carrier delay, then original JL1 audio.
- Studio CAT PTT Off: play the key-up sweep immediately, then original JL1 audio.
- The selected TX audio output and TX level apply to **both** parts. No extra PC
  speaker monitor, compressor or second output is introduced.
- Use one buffer/source, so Stop cancels during the lead and cannot start data later.
- Apply on **every physical send**, including retries, ACK, beacon, repeated chat
  and public BBS. The receiver's squelch must have opened before the data preamble.
- Studio choices: 250, 500, 750, 1000, 1500, 2000 ms; default 1000 ms, remembered
  locally. Zero is accepted by the pure helper and returns the original array.

Android mapping: retain its explicit Manual / VOX choice and Manual default.
Use the lead only in **Audio mode + VOX selected**; never force automatic TX in
Manual mode and never add audio to the Monkey Talkie Bluetooth packet path.
Keep explicit saved delay values; extend the available maximum to 2000 ms and use
1000 ms for new/unspecified VOX configurations. Existing 0 ms / 50 ms-step choices
are settings migration decisions, not a wire compatibility requirement.

## Exact sample algorithm

Input: original modulated `float32` mono audio `data`, sample rate `fs=12000`,
lead duration `ms`. Compute using double precision; store output samples as float32.

```
N = round(fs * ms / 1000)
if N == 0: return data
peak = max(abs(data[i]))
R = min(round(fs * 0.010), floor(N / 2))
P = max(1, round(fs * 0.020))
phase = 0
for i = 0 .. N-1:
    edge = R > 0 ? min(1, i / R, (N-1-i) / R) : 1
    envelope = 0.5 - 0.5 * cos(pi * edge)
    frequency = 600 + (2400-600) * (i mod P) / P
    phase += 2*pi*frequency/fs
    out[i] = float32(sin(phase) * peak * 0.5 * envelope)
out[N .. N+len(data)-1] = data, copied exactly
```

This is a repeated **phase-continuous 600–2400 Hz sweep**, 20 ms per cycle,
10 ms soft edges, peak at half the original data's peak. Do not reset phase at
each sweep. Do not insert another silence gap; the original modem's guards remain.
Do not normalize or clip the data differently: the lead cannot increase its peak.
The reference validates finite duration in 0–2000 ms and sample rates at least
6000 Hz; the interoperable modem rate is 12000 Hz.

A steady 1500 Hz tone was rejected in Studio testing: it can falsely acquire the
existing JL1 preamble search. A lower fixed tone is not equivalent to this sweep.
No decoder, FEC, preamble, header or payload changes are needed.

## Android integration points

Current Android baseline `b0069184da93a8f1a866433e55d55e8b4df67b2d`:

- `PttSettings.java`: currently a fixed 1000 Hz tone, 0–1000 ms, default 300 ms.
  Update its VOX helper against this spec. `withLeadIn` must scale the lead from
  the **original data peak**; preserve existing method callers and settings choices.
- `MainActivity.java`: the TX queue already chooses Manual versus VOX and calls
  `PttSettings.withLeadIn`. Keep that routing, prompts and Bluetooth isolation.
- `AudioEngine.playTx`: prepend at 12 kHz **before** its existing 48 kHz interpolation
  and AudioTrack write. Keep its existing level, mute and output behaviour; do not
  add a second AudioTrack solely for the lead.
- Include lead samples in scope, total playback duration and watchdog timing.
  Mark a frame transmitted / begin the ACK timeout only after the combined playback.
- Stop must cancel a queued prompt, an in-progress lead, data and retries. Recheck
  cancellation after asynchronous preparation and before starting AudioTrack.

## Shared checks

`fixtures/studio-handoff-v1.json` contains public sample points for 250/1000/2000 ms,
including the exact unchanged tail. Compare with tolerance `2e-6` before PCM16
conversion. The provided independent Python validator and executable JS reference
need no packages, browser, server account or radio:

```
python3 tools/validate_studio_handoff.py
node tools/validate_studio_handoff.mjs
```

Studio tests additionally pass all three speeds × six durations, direct and
streaming decode, ±25 Hz and 12 long BBS/encryption-envelope cases. Actual browser
buffers verify a 1000 ms lead, original CAT-on audio and Stop during 2000 ms lead.
The Android port must rerun its own JVM/AudioTrack and real radio checks; those
results cannot be inferred from Studio's tests.
