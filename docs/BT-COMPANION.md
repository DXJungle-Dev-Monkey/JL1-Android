# JL1 Bluetooth companion protocol (design, not yet in firmware)

Goal: the JL1 Chat app talks to a Monkey Talkie 950 Pro over BLE, and the
radio does the RF work (JL1 background decoder + transmitter on slot C,
434.750 FM). No acoustic coupling, no manual PTT.

## Transport (known from public reverse engineering)

- RT-950 Pro BLE module, GATT service with characteristics:
  - `ff31` — control (write)
  - `ff32` — data (notify/write)
  - `ffe1` — data (notify/write)
- MTU 512 requested by the app
- The stock programming protocol is **not** used or reimplemented. The
  companion protocol needs a firmware-side endpoint: Ferrite/Monkey
  firmware must expose these characteristics (or a vendor service) to the
  JL1 task. Until then the app only explores and logs raw bytes.

## Framing

Simple length-prefixed messages over the data characteristic, one JL1
companion message per BLE write/notification where possible (MTU 512
fits a full JL1 frame: max fragment 180 B + header):

```
byte 0    magic 0x4A ('J')
byte 1    version (1) | message type (low nibble)
byte 2..3 payload length, big-endian
byte 4..  payload
last 2    CRC16-CCITT over all preceding bytes
```

## Message types

App → radio:

| Type | Name | Payload |
|------|------|---------|
| 0x1 | HELLO | app name/version, requested capabilities |
| 0x2 | TX_FRAME | one complete JL1 frame (protocol bytes) + speed byte |
| 0x3 | TX_CHAT | dst identity, text — radio builds the JL1 frame (optional convenience) |
| 0x4 | SET_FREQ | frequency Hz u32 (JL1 decoder/TX frequency) |
| 0x5 | SET_CALLSIGN | identity string |
| 0x6 | PING | — |

Radio → app:

| Type | Name | Payload |
|------|------|---------|
| 0x1 | HELLO_ACK | firmware version, callsign, decoder state, frequency |
| 0x2 | RX_FRAME | one decoded JL1 frame + SNR i8 + speed u8 |
| 0x3 | TX_DONE | msgId u16, ok flag (frame actually transmitted) |
| 0x4 | ACK_RX | acked msgId u16, bitmap u32, SNR i8 (mirrors JL1 ACK) |
| 0x5 | STATUS | decoder on/off, channel busy, battery, last-heard callsign |
| 0x6 | PONG | — |

## Rules

- The radio never transmits without an explicit app request (TX_FRAME /
  TX_CHAT) or its own operator action on the radio; companion TX uses
  the same no-busy-block, operator-responsible model as the JL1 tool.
- Auto-ACK for directed JL1 traffic stays in the radio (it already does
  this as background decoder); the app sees ACK_RX for display.
- One companion connection at a time; disconnect leaves the decoder in
  its previous state.
- Received text is data only, never executed; callsigns are claims, not
  authentication (same rule as JL1/BBS design).
- Bounded queues both sides; STATUS at most 1/s; RX_FRAME dropped with a
  counter rather than blocking the decoder.

## Firmware work needed (later)

1. BLE GATT endpoint in Ferrite/Monkey firmware wired to the JL1 task
   (holder of slot C), exposing the characteristics above.
2. TX queue from companion into the existing JL1 transmit path.
3. RX_FRAME tap from the background decoder.
4. Settings: companion on/off, pairing/bonding policy.

Until that lands, acoustic mode is the supported path.
