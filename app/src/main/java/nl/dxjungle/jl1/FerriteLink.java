package nl.dxjungle.jl1;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java codec for the Ferrite link protocol v1 (Monkey Talkie /
 * Ferrite firmware, crates/ferrite-core/src/link.rs), as carried by the
 * radio's Bluetooth module UART. By DX Jungle — dxjungle.nl.
 *
 * Wire format: a frame body is {@code type, seq, payload..., crc16}
 * (CRC-16/CCITT-FALSE, poly 0x1021, init 0xFFFF, little-endian),
 * COBS-encoded and terminated by a 0x00 delimiter. Requests are types
 * 0x01-0x7F; the radio answers each with type|0x80, the same seq, and a
 * payload starting with a status byte. EVENT frames (0x51) are pushed
 * unasked after SUBSCRIBE.
 */
public final class FerriteLink {
    private FerriteLink() { }

    public static final int PROTOCOL = 1;
    public static final int MAX_PAYLOAD = 240;
    public static final int ANSWER = 0x80;

    // Request types (ferrite_core::link::msg). The app only sends a
    // few of these, but it recognises the whole published set so a
    // late/duplicate answer or an unsolicited push from the radio is
    // handled quietly instead of looking like an error in the console.
    public static final int HELLO = 0x01;
    public static final int INFO = 0x02;
    public static final int AUTH = 0x04;
    public static final int READ = 0x10;
    public static final int WRITE = 0x11;
    public static final int DELETE = 0x12;
    public static final int BEGIN = 0x13;
    public static final int END = 0x14;
    public static final int USED = 0x15;
    public static final int SLOT = 0x16;
    public static final int READ_MANY = 0x17;
    public static final int WRITE_MANY = 0x18;
    public static final int STREAM = 0x19;
    public static final int STREAM_MORE = 0x1A;
    public static final int BAUD = 0x20;
    public static final int REBOOT = 0x21;
    public static final int KEY = 0x30;
    public static final int CMD = 0x31;
    public static final int MORE = 0x32;
    public static final int UI = 0x33;
    public static final int STATE = 0x34;
    public static final int TUNE = 0x35;
    public static final int BEACON = 0x36;
    public static final int PHONE_POS = 0x37;
    public static final int FIXED_POS = 0x38;
    public static final int ACARS = 0x39;
    /**
     * Band scope / waterfall (upstream Ferrite LINK-84,
     * in the user build since before Ferrite 0.9.20):
     * swept-RSSI bars streamed to this session. No HELLO
     * caps bit exists for it — probe with an empty read;
     * UnknownType means this firmware has no scope.
     * Starting it opens the scope screen on the radio and
     * pauses the JL1 background decoder + auto TX while it
     * runs; it does not change slot C's mode selection.
     */
    public static final int SCOPE = 0x3C;
    public static final int LOG_READ = 0x40;
    public static final int SUBSCRIBE = 0x50;
    public static final int EVENT = 0x51;
    public static final int HEARD = 0x52;
    public static final int MSGS = 0x53;
    public static final int MSG_SEND = 0x54;
    public static final int MSG_STOP = 0x55;
    public static final int AUDIO = 0x56;
    public static final int AUDIO_DATA = 0x57;
    public static final int AUDIO_RAW = 0x58;
    public static final int MSG_DELETE = 0x59;
    public static final int MSG_READ = 0x5A;
    public static final int STOCK_RESTORE = 0x60;
    public static final int DATA_READ = 0x61;
    public static final int DATA_WRITE = 0x62;
    public static final int CLOCK = 0x63;
    public static final int SSB_WRITE = 0x64;
    /**
     * Binary JL1 request (Monkey Talkie JL1 Edition): send/CQ/quick/
     * status without terminal commands — production firmware has no
     * LINE_CMDS (bench-only), so this is the sending path. Answer is
     * 0xE5 with a status byte first, like every answer.
     */
    public static final int JL1 = 0x65;

    // Status bytes (first payload byte of every answer).
    public static final int STATUS_OK = 0;
    public static final int STATUS_BAD_FRAME = 1;
    public static final int STATUS_UNKNOWN_TYPE = 2;
    public static final int STATUS_BAD_ARG = 3;
    public static final int STATUS_REFUSED = 4;
    public static final int STATUS_NOT_AUTHORISED = 5;
    public static final int STATUS_BUSY = 7;
    public static final int STATUS_NOT_FOUND = 8;
    public static final int STATUS_INVALID = 9;
    public static final int STATUS_CANCELLED = 10;

    // HELLO capability bits.
    public static final int CAP_LZ = 1;
    public static final int CAP_AUDIO = 2;
    public static final int CAP_LINE_CMDS = 4;
    /** HELLO caps bit: binary JL1 request (type 0x65) supported. */
    public static final int CAP_JL1 = 8;
    /**
     * HELLO caps bit: JL1 BBS-via-radio frames (sub-op 5 +
     * EVENT kind 9, v0.2.24). Absent on older firmware: the
     * app then says the firmware is too old for BBS via
     * radio, and never sends sub-op 5.
     */
    public static final int CAP_JL1_BBS = 16;
    /**
     * HELLO caps bit: JL1 link fragmentation (sub-op 6,
     * v0.2.35). The Bluetooth module path probabilistically
     * corrupts multi-chunk frames over 40 B on the wire
     * (field 2026-12-26: 2-chunk frames up to 40 B succeed,
     * a 49 B 3-chunk frame failed 5/5), so with this bit the
     * app splits any JL1 request whose wire frame would
     * exceed 40 B into ack-gated link fragments of at most
     * 40 B each. Absent on older firmware: requests go out
     * whole, exactly as before.
     */
    public static final int CAP_JL1_FRAGMENT = 32;
    /**
     * HELLO caps bit: JL1 read-state sync (sub-op 7,
     * v0.2.40). The app tells the radio which event-log
     * records the operator has really seen in the app, so the
     * radio's unread lamp clears; records read on the radio
     * itself come back with the LOG_UNREAD flag cleared in
     * LOG_READ/EVENT records. Absent on older firmware: the
     * app never sends sub-op 7 and read state stays local,
     * exactly as before.
     */
    public static final int CAP_JL1_READ_SYNC = 64;
    /**
     * HELLO caps bit: JL1 SNR reporting (v0.2.50-test).
     * Event-log records carry the RX SNR the radio heard
     * the frame at in x (and, on ACK records, the SNR the
     * peer reported for our signal in y); EVENT kind 9 BBS
     * frames get one trailing i8 dB SNR byte when the
     * SUBSCRIBE flags carry SUB_FLAG_JL1_SNR. Absent on
     * older firmware: x/y stay 0 (unknown) and no trailing
     * byte is appended — the meter honestly falls back to
     * the proven-decode bound.
     */
    public static final int CAP_JL1_SNR = 128;

    // SUBSCRIBE mask bits.
    public static final int SUB_HEARD = 1;
    public static final int SUB_MSGS = 2;
    public static final int SUB_UI = 4;
    public static final int SUB_LOG = 8;
    public static final int SUB_STATE = 16;
    public static final int SUB_LISTS = 32;
    public static final int SUB_ACARS = 64;
    /** Raw JL1 BBS frames (EVENT kind 9), with CAP_JL1_BBS. */
    public static final int SUB_BBS = 128;
    /**
     * SUBSCRIBE flags byte (payload[2]) bit 0: this is a renew of the
     * same subscription, keep the radio's event-log cursor. Without
     * it every SUBSCRIBE is a fresh subscription and the radio skips
     * log entries not yet pushed (firmware link/sub.rs, LINK-46).
     */
    public static final int SUB_RENEW = 1;
    /**
     * SUBSCRIBE flags byte bit 4: JL1 SNR opt-in
     * (v0.2.50-test). The app always sets it; older
     * firmware ignores the unknown flag, new firmware
     * (CAP_JL1_SNR) then appends one i8 dB SNR byte
     * (0x80 = unknown) after the raw BBS frame in EVENT
     * kind 9. Note: this is the flags byte, not the mask
     * byte where 16 is SUB_STATE.
     */
    public static final int SUB_FLAG_JL1_SNR = 16;

    /**
     * Decode an event-log SNR field (record x/y):
     * 0 = unknown (older firmware), otherwise
     * 1 + clamp(db10 + 300, 0, 700) on the wire, so
     * db = (field - 1 - 300) / 10.0, range -30..+40 dB
     * in 0.1 dB steps. Out-of-range fields are unknown,
     * never guessed.
     */
    public static Double decodeSnrField(int field) {
        if (field <= 0 || field > 701) return null;
        return Double.valueOf((field - 1 - 300) / 10.0);
    }

    /** Inverse of {@link #decodeSnrField} (tests/spec). */
    public static int encodeSnrField(Double db) {
        if (db == null || db.isNaN() || db.isInfinite()) {
            return 0;
        }
        long db10 = Math.round(db.doubleValue() * 10.0);
        long clamped = Math.max(0, Math.min(700, db10 + 300));
        return (int) (1 + clamped);
    }

    /**
     * Decode a trailing/payload i8 SNR byte (whole dB,
     * 0x80 = unknown), as appended to EVENT kind 9 BBS
     * frames and carried in ACK payload byte 6.
     */
    public static Double decodeSnrByte(int b) {
        int v = b & 0xFF;
        return v == 0x80 ? null
                : Double.valueOf((byte) v);
    }

    // EVENT kinds (first payload byte of an EVENT frame). We only
    // subscribe to LOG, but the radio may still push another kind
    // (e.g. STATE) around a renew; those are known and ignored.
    public static final int EVENT_HEARD = 1;
    public static final int EVENT_MSG = 2;
    public static final int EVENT_MSG_STATE = 3;
    public static final int EVENT_UI = 4;
    public static final int EVENT_LOG = 5;
    public static final int EVENT_STATE = 6;
    public static final int EVENT_LISTS = 7;
    public static final int EVENT_ACARS = 8;
    /** One raw JL1 BBS frame (0xB/0xC/0xD) after the kind byte. */
    public static final int EVENT_BBS = 9;
    /** Band-scope head/sweep push (LINK-84), to the owning session only. */
    public static final int EVENT_SCOPE = 10;

    /** True for every published Ferrite link frame type (answers too). */
    public static boolean isKnownFrameType(int type) {
        switch (type & ~ANSWER) {
            case HELLO: case INFO: case AUTH:
            case READ: case WRITE: case DELETE: case BEGIN: case END:
            case USED: case SLOT: case READ_MANY: case WRITE_MANY:
            case STREAM: case STREAM_MORE: case BAUD: case REBOOT:
            case KEY: case CMD: case MORE: case UI: case STATE:
            case TUNE: case BEACON: case PHONE_POS: case FIXED_POS:
            case ACARS: case LOG_READ: case SUBSCRIBE: case EVENT:
            case HEARD: case MSGS: case MSG_SEND: case MSG_STOP:
            case AUDIO: case AUDIO_DATA: case AUDIO_RAW:
            case MSG_DELETE: case MSG_READ: case STOCK_RESTORE:
            case DATA_READ: case DATA_WRITE: case CLOCK: case SSB_WRITE: case SCOPE:
            case JL1:
                return true;
            default:
                return false;
        }
    }

    /** True for unsolicited radio-to-app pushes (not answers). */
    public static boolean isPushFrameType(int type) {
        return type == EVENT || type == AUDIO_DATA || type == AUDIO_RAW
                || type == (STREAM | ANSWER)
                || type == (STREAM_MORE | ANSWER);
    }

    public static boolean isKnownEventKind(int kind) {
        return kind >= EVENT_HEARD && kind <= EVENT_SCOPE;
    }

    public static String eventKindName(int kind) {
        switch (kind) {
            case EVENT_HEARD: return "HEARD";
            case EVENT_MSG: return "MSG";
            case EVENT_MSG_STATE: return "MSG_STATE";
            case EVENT_UI: return "UI";
            case EVENT_LOG: return "LOG";
            case EVENT_STATE: return "STATE";
            case EVENT_LISTS: return "LISTS";
            case EVENT_ACARS: return "ACARS";
            case EVENT_BBS: return "BBS";
            case EVENT_SCOPE: return "SCOPE";
            default: return "kind 0x" + Integer.toHexString(kind);
        }
    }

    // Event-log record (LOG_FIXED = 23 bytes, then optional position,
    // then name and text, each length-prefixed).
    public static final int LOG_FIXED = 23;
    public static final int LOG_UNREAD = 1;
    public static final int LOG_POS = 2;
    public static final int LOG_LONG = 4;
    public static final int LOG_PART = 8;
    public static final int LOG_PART_SHIFT = 4;
    /** Event source byte for JL1 (Src::Jl1, last in Src::ALL). */
    public static final int SRC_JL1 = 9;

    /** STATUS tx-status append byte values (v0.2.28). */
    public static final int JL1_TX_IDLE = 0;
    public static final int JL1_TX_SENDING = 1;
    public static final int JL1_TX_SENT_OK = 2;
    public static final int JL1_TX_FAILED = 3;
    public static final int JL1_TX_ACKED = 4;

    public static String jl1TxStatusName(int txStatus) {
        switch (txStatus) {
            case JL1_TX_IDLE: return "idle";
            case JL1_TX_SENDING: return "sending";
            case JL1_TX_SENT_OK: return "sent ok";
            case JL1_TX_FAILED: return "failed/dropped";
            case JL1_TX_ACKED: return "acked";
            default: return "unknown";
        }
    }

    public static String statusName(int status) {
        switch (status) {
            case STATUS_OK: return "ok";
            case STATUS_BAD_FRAME: return "bad frame";
            case STATUS_UNKNOWN_TYPE: return "unknown type";
            case STATUS_BAD_ARG: return "bad argument";
            case STATUS_REFUSED: return "refused";
            case STATUS_NOT_AUTHORISED: return "not authorised (PIN?)";
            case STATUS_BUSY: return "busy";
            case STATUS_NOT_FOUND: return "not found";
            case STATUS_INVALID: return "invalid";
            case STATUS_CANCELLED: return "cancelled";
            default: return "status " + status;
        }
    }

    /**
     * The radio's bad-frame answer: type 0x80, seq 0, status
     * {@link #STATUS_BAD_FRAME}. It means the radio received
     * bytes it could not parse (COBS/CRC) — the request was
     * never acted on, so resending the whole frame cannot
     * duplicate anything on air. (A JL1 answer 0xE5 carrying
     * status 1 is the same verdict for a frame that did parse
     * far enough to be identified.)
     */
    public static boolean isBadFrameAnswer(Frame frame) {
        return frame != null && frame.type == ANSWER && frame.seq == 0;
    }

    /** Approximate wire length of a frame with this payload. */
    public static int frameWireLength(int payloadLen) {
        // type + seq + payload + crc16, COBS overhead, delimiter.
        return payloadLen + 6 + payloadLen / 254;
    }

    // ------------------------------------------------------------ framing

    /** CRC-16/CCITT-FALSE (check value for "123456789" is 0x29B1). */
    public static int crc16(byte[] data, int off, int len) {
        int crc = 0xFFFF;
        for (int i = off; i < off + len; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return crc;
    }

    public static byte[] cobsEncode(byte[] src) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(src.length + 2);
        int codeAt = 0;
        out.write(0); // placeholder for the first code byte
        int code = 1;
        for (byte b : src) {
            if (b == 0) {
                byte[] cur = out.toByteArray();
                cur[codeAt] = (byte) code;
                out.reset();
                out.write(cur, 0, cur.length);
                codeAt = out.size();
                out.write(0);
                code = 1;
            } else {
                out.write(b);
                code++;
                if (code == 0xFF) {
                    byte[] cur = out.toByteArray();
                    cur[codeAt] = (byte) code;
                    out.reset();
                    out.write(cur, 0, cur.length);
                    codeAt = out.size();
                    out.write(0);
                    code = 1;
                }
            }
        }
        byte[] result = out.toByteArray();
        result[codeAt] = (byte) code;
        return result;
    }

    /** COBS-decode one frame's bytes (no delimiter); null if malformed. */
    public static byte[] cobsDecode(byte[] buf, int off, int len) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(len);
        int i = off;
        int end = off + len;
        while (i < end) {
            int code = buf[i] & 0xFF;
            if (code == 0 || i + code > end) return null;
            for (int k = 1; k < code; k++) out.write(buf[i + k]);
            i += code;
            if (code < 0xFF && i < end) out.write(0);
        }
        return out.toByteArray();
    }

    /** One frame on the wire: COBS body + 0x00 delimiter. */
    public static byte[] buildFrame(int type, int seq, byte[] payload) {
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payload too long: " + payload.length);
        }
        byte[] body = new byte[2 + payload.length + 2];
        body[0] = (byte) type;
        body[1] = (byte) seq;
        System.arraycopy(payload, 0, body, 2, payload.length);
        int crc = crc16(body, 0, 2 + payload.length);
        body[2 + payload.length] = (byte) crc;
        body[3 + payload.length] = (byte) (crc >>> 8);
        byte[] encoded = cobsEncode(body);
        byte[] wire = new byte[encoded.length + 1];
        System.arraycopy(encoded, 0, wire, 0, encoded.length);
        wire[encoded.length] = 0;
        return wire;
    }

    public static final class Frame {
        public final int type;
        public final int seq;
        /** Payload; for answers the first byte is the status. */
        public final byte[] payload;

        Frame(int type, int seq, byte[] payload) {
            this.type = type;
            this.seq = seq;
            this.payload = payload;
        }

        public int status() {
            return payload.length > 0 ? payload[0] & 0xFF : -1;
        }
    }

    /**
     * Streaming parser: feed raw Bluetooth bytes in any chunking, get
     * whole CRC-checked frames back. Bytes before the first delimiter
     * that don't decode are dropped (module noise / partial frames).
     */
    public static final class Parser {
        private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
        private int dropped;
        private final List<String> dropReasons =
                new ArrayList<>();

        public int droppedFrames() { return dropped; }

        /**
         * Why frames were dropped since the last poll
         * (v0.2.52-test): COBS failure, bad length, CRC16
         * mismatch or runaway resync, each with byte counts.
         * Field 2027-01-01: WELCOME fragments the radio
         * ACKed never reached the app and nothing logged
         * why -- a drop must always carry its reason.
         */
        public List<String> pollDropReasons() {
            List<String> out = new ArrayList<>(dropReasons);
            dropReasons.clear();
            return out;
        }

        private void drop(String reason) {
            dropped++;
            dropReasons.add(reason);
        }

        /**
         * Drop any partial frame: bytes from a dead session must
         * not glue onto the next session's first answer.
         */
        public void reset() { pending.reset(); }

        public List<Frame> feed(byte[] data) {
            List<Frame> frames = new ArrayList<>();
            for (byte b : data) {
                if (b != 0) {
                    pending.write(b);
                    if (pending.size() > MAX_PAYLOAD + 16) {
                        // Runaway without a delimiter: resync.
                        drop("link parser drop: runaway "
                                + pending.size()
                                + " bytes without delimiter,"
                                + " resync");
                        pending.reset();
                    }
                    continue;
                }
                if (pending.size() == 0) continue;
                byte[] raw = pending.toByteArray();
                pending.reset();
                String[] reason = new String[1];
                Frame frame = parseOne(raw, reason);
                if (frame != null) frames.add(frame);
                else drop(reason[0]);
            }
            return frames;
        }

        private static Frame parseOne(byte[] raw,
                                      String[] reason) {
            byte[] body = cobsDecode(raw, 0, raw.length);
            if (body == null) {
                reason[0] = "link parser drop: COBS decode"
                        + " failed, " + raw.length
                        + " raw bytes";
                return null;
            }
            if (body.length < 4
                    || body.length > MAX_PAYLOAD + 4) {
                reason[0] = "link parser drop: bad length "
                        + body.length + " bytes (raw "
                        + raw.length + ")";
                return null;
            }
            int n = body.length;
            int crc = (body[n - 2] & 0xFF) | ((body[n - 1] & 0xFF) << 8);
            if (crc16(body, 0, n - 2) != crc) {
                reason[0] = "link parser drop: CRC16"
                        + " mismatch, " + n
                        + " bytes, type 0x"
                        + Integer.toHexString(body[0] & 0xFF);
                return null;
            }
            byte[] payload = new byte[n - 4];
            System.arraycopy(body, 2, payload, 0, payload.length);
            return new Frame(body[0] & 0xFF, body[1] & 0xFF, payload);
        }
    }

    // ------------------------------------------------------------ requests

    /**
     * HELLO payload: protocol version, 8 reserved bytes (bit 0 of the
     * first asks for compression — we don't), then the client name.
     * Firmware test vector: [1, 0,0,0,0,0,0,0,0, 'p','c'].
     */
    public static byte[] helloPayload(String clientName) {
        byte[] name = clientName.getBytes(StandardCharsets.US_ASCII);
        byte[] p = new byte[9 + name.length];
        p[0] = PROTOCOL;
        System.arraycopy(name, 0, p, 9, name.length);
        return p;
    }

    /** AUTH payload: the radio PIN as ASCII digits (4-6). */
    public static byte[] authPayload(String pin) {
        return pin.getBytes(StandardCharsets.US_ASCII);
    }

    /** CMD payload: one terminal command line, no newline. */
    public static byte[] cmdPayload(String line) {
        byte[] p = line.getBytes(StandardCharsets.UTF_8);
        if (p.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("command too long");
        }
        return p;
    }

    /** SUBSCRIBE payload: event mask (SUB_LOG for event-log pushes). */
    public static byte[] subscribePayload(int mask) {
        return subscribePayload(mask, false);
    }

    /**
     * SUBSCRIBE payload: mask, UI gap (0 = radio default), flags.
     * A renew must carry SUB_RENEW or the radio starts a fresh
     * subscription and its log cursor jumps to the newest entry,
     * silently skipping JL1 messages not yet pushed.
     */
    public static byte[] subscribePayload(int mask, boolean renew) {
        // Always opt in to JL1 SNR (v0.2.50-test): older
        // firmware ignores the unknown flags bit, new
        // firmware appends the BBS-frame SNR byte.
        return new byte[]{(byte) mask, 0,
                (byte) ((renew ? SUB_RENEW : 0)
                        | SUB_FLAG_JL1_SNR)};
    }

    /**
     * LOG_READ payload: records with a sequence number below
     * {@code before} (0xFFFFFFFF = from the newest), at most
     * {@code most} of them.
     */
    public static byte[] logReadPayload(long before, int most) {
        return new byte[]{
                (byte) before, (byte) (before >>> 8),
                (byte) (before >>> 16), (byte) (before >>> 24),
                (byte) most};
    }

    // ------------------------------------------ band scope (0x3C)

    // Scope head flags.
    public static final int SCOPE_RUNNING = 1;
    public static final int SCOPE_LISTENING = 2;
    public static final int SCOPE_OPEN = 4;
    public static final int SCOPE_YOURS = 8;
    /** Head size on the wire, after the status/kind byte. */
    public static final int SCOPE_HEAD_BYTES = 13;

    /** Read/probe/keepalive payload: empty. Opens nothing. */
    public static byte[] scopeReadPayload() {
        return new byte[0];
    }

    /** STOP payload. Only stops a scope this session owns. */
    public static byte[] scopeStopPayload() {
        return new byte[] {0};
    }

    /**
     * START/change payload: [1][centre u32 LE, 10 Hz]
     * [step u16 LE, 10 Hz][bars u8]. A zero field keeps
     * the radio's current value. Bars must be 30/60/120/
     * 240 and step a tuning step from 5 kHz up, or the
     * radio answers Invalid with the reason text.
     */
    public static byte[] scopeStartPayload(long centre10Hz,
                                           int step10Hz,
                                           int bars) {
        byte[] b = new byte[8];
        b[0] = 1;
        b[1] = (byte) centre10Hz;
        b[2] = (byte) (centre10Hz >>> 8);
        b[3] = (byte) (centre10Hz >>> 16);
        b[4] = (byte) (centre10Hz >>> 24);
        b[5] = (byte) step10Hz;
        b[6] = (byte) (step10Hz >>> 8);
        b[7] = (byte) bars;
        return b;
    }

    /** Scope head: state every SCOPE answer/event carries. */
    public static final class ScopeHead {
        public int flags;
        /** Centre frequency, 10 Hz units (0 = not running). */
        public long centre10Hz;
        /** Bar spacing, 10 Hz units. */
        public int step10Hz;
        public int bars;
        /** Dwell per bar, 0.1 ms units. */
        public int dwell;
        /** Listened frequency, 10 Hz units (LISTENING). */
        public long listen10Hz;

        public boolean running() {
            return (flags & SCOPE_RUNNING) != 0;
        }
        public boolean listening() {
            return (flags & SCOPE_LISTENING) != 0;
        }
        public boolean squelchOpen() {
            return (flags & SCOPE_OPEN) != 0;
        }
        public boolean yours() {
            return (flags & SCOPE_YOURS) != 0;
        }
        public double centreMHz() {
            return centre10Hz * 10.0 / 1_000_000.0;
        }
        /** Frequency of bar i (0-based), 10 Hz units. */
        public long barFreq10Hz(int i) {
            return centre10Hz + (long) (i - bars / 2) * step10Hz;
        }
        /** Whole span in kHz (bars x step). */
        public double spanKHz() {
            return bars * (double) step10Hz * 10.0 / 1000.0;
        }
    }

    /** Parse a head at {@code off}; null when it does not fit. */
    public static ScopeHead parseScopeHead(byte[] b, int off) {
        if (b == null || off < 0
                || off + SCOPE_HEAD_BYTES > b.length) {
            return null;
        }
        ScopeHead h = new ScopeHead();
        h.flags = b[off] & 0xFF;
        h.centre10Hz = u32(b, off + 1);
        h.step10Hz = u16(b, off + 5);
        h.bars = b[off + 7] & 0xFF;
        h.dwell = b[off + 8] & 0xFF;
        h.listen10Hz = u32(b, off + 9);
        return h;
    }

    /**
     * Head from a SCOPE answer payload ([status][head]);
     * null when the answer carries no head (refusals carry
     * reason text instead — see scopeReasonText).
     */
    public static ScopeHead parseScopeAnswer(byte[] payload) {
        if (payload == null || payload.length < 1
                || payload[0] != STATUS_OK) {
            return null;
        }
        return parseScopeHead(payload, 1);
    }

    /** Refusal reason text after the status byte, or "". */
    public static String scopeReasonText(byte[] payload) {
        if (payload == null || payload.length <= 1
                || payload[0] == STATUS_OK) {
            return "";
        }
        return new String(payload, 1, payload.length - 1,
                StandardCharsets.UTF_8).trim();
    }

    /**
     * One EVENT kind-10 push: head alone (state change), or
     * head + one sweep. Levels are dBm+160 per group;
     * 0 = bar unreachable (draw blank, never as -160 dBm).
     * Group g covers bars g*per .. g*per+per-1, starting at
     * group {@code first} (a wide sweep can split in two).
     */
    public static final class ScopeEvent {
        public ScopeHead head;
        /** Sweep counter (wrapping u8); -1 = head only. */
        public int sweeps = -1;
        public int per;
        public int first;
        /** Level bytes (dBm+160, 0 = no data); empty = none. */
        public int[] levels = new int[0];

        public boolean hasSweep() { return sweeps >= 0; }
    }

    /** Parse an EVENT payload; null when not a scope event. */
    public static ScopeEvent parseEventScope(byte[] payload) {
        if (payload == null || payload.length < 1
                || payload[0] != EVENT_SCOPE) {
            return null;
        }
        ScopeHead head = parseScopeHead(payload, 1);
        if (head == null) return null;
        ScopeEvent e = new ScopeEvent();
        e.head = head;
        int at = 1 + SCOPE_HEAD_BYTES;
        if (payload.length == at) return e; // head only
        if (payload.length < at + 3) return null;
        e.sweeps = payload[at] & 0xFF;
        e.per = payload[at + 1] & 0xFF;
        e.first = payload[at + 2] & 0xFF;
        if (e.per <= 0) return null;
        e.levels = new int[payload.length - at - 3];
        for (int i = 0; i < e.levels.length; i++) {
            e.levels[i] = payload[at + 3 + i] & 0xFF;
        }
        return e;
    }

    /** Level byte to dBm; 0 (no data) stays distinguishable. */
    public static int scopeLevelDbm(int levelByte) {
        return levelByte - 160;
    }

    // ------------------------------------------------- binary JL1 (0x65)

    // JL1 request sub-ops (first payload byte). Fixed wire spec shared
    // with the Monkey Talkie firmware; do not renumber.
    public static final int JL1_STATUS = 0;
    public static final int JL1_SEND = 1;
    public static final int JL1_CQ = 2;
    public static final int JL1_QUICK = 3;
    /** Encryption config (v0.2.21): [4][on u8][key_len u8][passphrase]. */
    public static final int JL1_ENC = 4;
    /**
     * One raw JL1 BBS frame (v0.2.24, CAP_JL1_BBS):
     * [5][kind u8 0xB request / 0xD ACK][dst_len][dst]
     * [msg_id u16 LE][frag_idx][frag_count][flags]
     * [payload_len][payload <= 64]. The radio builds the
     * frame with its own callsign as source, exactly as
     * directed chat; identity stays in the radio. The app
     * owns fragmentation/ARQ (BbsRadio.Transport, 64-byte
     * fragments over Bluetooth). Answer: [0][msg_id u16 LE]
     * or a refusal reason. Received 0xC/0xD frames for the
     * radio come back as EVENT kind 9 raw frames; the radio
     * itself ACKs directed 0xC with 0xD.
     */
    public static final int JL1_BBS = 5;
    /**
     * One link fragment of a JL1 request (v0.2.35,
     * CAP_JL1_FRAGMENT): [6][frag_id u8][index u8]
     * [count u8][slice...]. The slices of one frag_id
     * concatenate to the original JL1 request payload
     * ([sub_op][body...]); the radio executes it only when
     * the final fragment arrives. Each non-final fragment
     * is answered in the normal JL1 answer format —
     * [link status 0][6][frag_id][index][frag status]
     * with frag status 0 = stored, 2 = error (firmware
     * link.rs jl1_fragment: the status byte is payload[0]
     * of every 0xE5 answer, the [6]... body follows it);
     * the final fragment returns
     * the real JL1 answer in the normal format, and a
     * duplicate final fragment returns that cached answer
     * (so retrying the final fragment cannot re-execute).
     * Firmware bounds: count 2..16, slice at most 64 B,
     * reassembled total at most 240 B.
     */
    public static final int JL1_FRAGMENT = 6;
    /**
     * Read-state sync (v0.2.40, CAP_JL1_READ_SYNC):
     * [7][count u8 0..16][seq u32 LE x count] — the
     * event-log seqs (LogRecord.seq) the operator has seen
     * in the app; count 0 is a pure query. Answer after the
     * status byte: [marked u8][jl1_unseen u16 LE]
     * [log_top_seq u32 LE]. Idempotent: marking an already
     * read or unknown seq is a no-op on the radio, so the
     * app may safely resend a batch whose answer was lost.
     * Only ever sent when HELLO caps bit 64 is set.
     */
    public static final int JL1_READ_SYNC = 7;
    /** Max seqs per READ_SYNC request (wire spec). */
    public static final int READ_SYNC_MAX = 16;

    /** Fragment-ack status: slice stored, send the next. */
    public static final int FRAG_ACK_STORED = 0;
    /** Fragment-ack status: radio rejected the fragment. */
    public static final int FRAG_ACK_ERROR = 2;

    /**
     * Largest wire frame the Bluetooth path carries
     * reliably (2 GATT chunks of 20 B). JL1 requests whose
     * wire frame would exceed this are link-fragmented
     * when the radio advertises CAP_JL1_FRAGMENT.
     */
    public static final int MAX_FRAGMENT_WIRE = 40;
    /**
     * Slice size per link fragment. A fragment payload is
     * the 4-byte header plus the slice, and the wire frame
     * adds type/seq/CRC/COBS/delimiter
     * ({@link #frameWireLength}: payload + 6), so a 28 B
     * slice makes a 38 B wire frame — inside the 40 B cap
     * with 2 B of margin. Verified by construction in the
     * tests (every fragment frame built and measured).
     */
    public static final int FRAGMENT_SLICE = 28;
    /** Firmware bound on fragments per request. */
    public static final int MAX_FRAGMENTS = 16;

    /**
     * True when a JL1 request payload must be link-
     * fragmented: radio supports it (caps bit 32) and the
     * whole request would exceed the reliable wire size.
     * Old firmware (no bit) never fragments.
     */
    public static boolean needsFragmentation(int caps,
                                             int payloadLen) {
        return (caps & CAP_JL1_FRAGMENT) != 0
                && frameWireLength(payloadLen)
                        > MAX_FRAGMENT_WIRE;
    }

    /** Fragment count for a payload of this length. */
    public static int fragmentCount(int payloadLen) {
        return (payloadLen + FRAGMENT_SLICE - 1)
                / FRAGMENT_SLICE;
    }

    /**
     * Split one JL1 request payload into link-fragment
     * payloads ([6][frag_id][index][count][slice...]),
     * in send order. Every fragment's wire frame is at
     * most {@link #MAX_FRAGMENT_WIRE} bytes by
     * construction (full slices make 38 B frames).
     */
    public static List<byte[]> fragmentPayloads(byte[] payload,
                                                int fragId) {
        int count = fragmentCount(payload.length);
        if (count < 2 || count > MAX_FRAGMENTS
                || payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException(
                    "cannot fragment " + payload.length
                            + " B JL1 payload into " + count
                            + " link fragments");
        }
        List<byte[]> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int off = i * FRAGMENT_SLICE;
            int len = Math.min(FRAGMENT_SLICE,
                    payload.length - off);
            byte[] p = new byte[4 + len];
            p[0] = (byte) JL1_FRAGMENT;
            p[1] = (byte) fragId;
            p[2] = (byte) i;
            p[3] = (byte) count;
            System.arraycopy(payload, off, p, 4, len);
            out.add(p);
        }
        return out;
    }

    /**
     * Per-fragment ack answer payload:
     * [link status 0][6][frag_id][index][frag status].
     */
    public static final class FragmentAck {
        public int fragId;
        public int index;
        /** FRAG_ACK_STORED (0) or FRAG_ACK_ERROR (2). */
        public int status;
    }

    /**
     * Parse a fragment ack from a JL1 answer payload, or
     * null when it is a real JL1 answer instead. A
     * fragment ack is exactly [0][6][frag_id][index]
     * [frag status] (5 bytes): the link status byte
     * comes first, as in every 0xE5 answer, then the
     * sub-op echo 6. No real answer collides: a queued
     * answer is [0][msg_id u16 LE] (3 bytes), the ENC
     * answer is 5 bytes but payload[1] is enc_on (0/1),
     * the STATUS answer is at least 9 bytes with state
     * 0-2 at payload[1], and a refusal is [4][reason...].
     */
    public static FragmentAck parseFragmentAck(byte[] payload) {
        if (payload == null || payload.length != 5
                || (payload[0] & 0xFF) != STATUS_OK
                || (payload[1] & 0xFF) != JL1_FRAGMENT) {
            return null;
        }
        FragmentAck ack = new FragmentAck();
        ack.fragId = payload[2] & 0xFF;
        ack.index = payload[3] & 0xFF;
        ack.status = payload[4] & 0xFF;
        return ack;
    }

    /** JL1 status request payload: sub-op only, no more bytes. */
    public static byte[] jl1StatusPayload() {
        return new byte[]{(byte) JL1_STATUS};
    }

    /**
     * JL1 directed-send payload:
     * [1][dst_len u8][dst][text_len u8][text], UTF-8.
     */
    public static byte[] jl1SendPayload(String dst, String text) {
        byte[] d = utf8(dst, "destination");
        byte[] t = utf8(text, "text");
        if (d.length == 0) {
            throw new IllegalArgumentException("destination is empty");
        }
        byte[] p = new byte[3 + d.length + t.length];
        p[0] = (byte) JL1_SEND;
        p[1] = (byte) d.length;
        System.arraycopy(d, 0, p, 2, d.length);
        p[2 + d.length] = (byte) t.length;
        System.arraycopy(t, 0, p, 3 + d.length, t.length);
        return checkedJl1(p);
    }

    /** JL1 CQ broadcast payload: [2][text_len u8][text], UTF-8. */
    public static byte[] jl1CqPayload(String text) {
        byte[] t = utf8(text, "text");
        byte[] p = new byte[2 + t.length];
        p[0] = (byte) JL1_CQ;
        p[1] = (byte) t.length;
        System.arraycopy(t, 0, p, 2, t.length);
        return checkedJl1(p);
    }

    /** JL1 Quick Send payload: [3][index u8, 1-16]. */
    public static byte[] jl1QuickPayload(int index) {
        if (index < 1 || index > 16) {
            throw new IllegalArgumentException(
                    "Quick Send index must be 1-16: " + index);
        }
        return new byte[]{(byte) JL1_QUICK, (byte) index};
    }

    /**
     * JL1 encryption-config payload (sub-op 4, v0.2.21):
     * [4][on u8][key_len u8][passphrase UTF-8]. key_len 0 keeps
     * the key already in the radio (toggle only); a non-empty
     * passphrase sets/replaces the radio key (the radio derives
     * and stores only the derived key, like the app). The
     * passphrase travels over the paired Bluetooth link only,
     * never over the air and never into the app history/prefs.
     */
    public static byte[] jl1EncPayload(boolean on, String passphrase) {
        byte[] key = passphrase == null || passphrase.isEmpty()
                ? new byte[0] : utf8(passphrase, "passphrase");
        byte[] p = new byte[3 + key.length];
        p[0] = (byte) JL1_ENC;
        p[1] = (byte) (on ? 1 : 0);
        p[2] = (byte) key.length;
        System.arraycopy(key, 0, p, 3, key.length);
        return checkedJl1(p);
    }


    /** JL1 BBS frame payload (sub-op 5); see JL1_BBS. */
    public static byte[] jl1BbsPayload(int kind, String dst,
                                       int msgId, int fragIndex,
                                       int fragCount, int flags,
                                       byte[] payload) {
        if (kind != BbsRadio.TYPE_REQUEST
                && kind != BbsRadio.TYPE_ACK) {
            throw new IllegalArgumentException(
                    "BBS frame kind must be request or ACK");
        }
        byte[] d = utf8(dst, "destination");
        byte[] body = payload == null ? new byte[0] : payload;
        if (d.length == 0 || body.length == 0
                || body.length > BbsRadio.MAX_FRAGMENT_BT
                || fragCount < 1
                || fragCount > BbsRadio.MAX_FRAGMENTS
                || fragIndex < 0 || fragIndex >= fragCount) {
            throw new IllegalArgumentException(
                    "bad BBS frame");
        }
        byte[] p = new byte[9 + d.length + body.length];
        p[0] = (byte) JL1_BBS;
        p[1] = (byte) kind;
        p[2] = (byte) d.length;
        System.arraycopy(d, 0, p, 3, d.length);
        int at = 3 + d.length;
        p[at] = (byte) msgId;
        p[at + 1] = (byte) (msgId >> 8);
        p[at + 2] = (byte) fragIndex;
        p[at + 3] = (byte) fragCount;
        p[at + 4] = (byte) flags;
        p[at + 5] = (byte) body.length;
        System.arraycopy(body, 0, p, at + 6, body.length);
        return checkedJl1(p);
    }

    /**
     * JL1 read-sync payload (sub-op 7):
     * [7][count u8][seq u32 LE x count], count 0..16
     * (0 = query: how many JL1 records are still unseen on
     * the radio, and where the log top is).
     */
    public static byte[] jl1ReadSyncPayload(long[] seqs) {
        int count = seqs == null ? 0 : seqs.length;
        if (count > READ_SYNC_MAX) {
            throw new IllegalArgumentException(
                    "READ_SYNC takes at most " + READ_SYNC_MAX
                            + " seqs, got " + count);
        }
        byte[] p = new byte[2 + 4 * count];
        p[0] = (byte) JL1_READ_SYNC;
        p[1] = (byte) count;
        for (int i = 0; i < count; i++) {
            long seq = seqs[i];
            int at = 2 + 4 * i;
            p[at] = (byte) seq;
            p[at + 1] = (byte) (seq >>> 8);
            p[at + 2] = (byte) (seq >>> 16);
            p[at + 3] = (byte) (seq >>> 24);
        }
        return checkedJl1(p);
    }

    /** JL1 read-sync answer (sub-op 7). */
    public static final class ReadSyncAnswer {
        public int status = -1;
        /** Records this request newly marked read. */
        public int marked = -1;
        /** JL1 records still unseen on the radio. */
        public int unseen = -1;
        /** Next log seq on the radio (newest + 1). */
        public long topSeq = -1;
        /** Refusal reason (UTF-8) when the radio sent one. */
        public String reason = "";

        public String describe() {
            if (status != STATUS_OK) {
                return "read-sync " + statusName(status)
                        + (reason.isEmpty() ? "" : " — " + reason);
            }
            return "read-sync ok · marked " + marked
                    + " · " + unseen + " unseen on radio"
                    + " · log top " + topSeq;
        }
    }

    /**
     * Parse a read-sync answer payload (status byte first):
     * [0][marked u8][jl1_unseen u16 LE][log_top_seq u32 LE],
     * or [status][reason] on refusal. A truncated success
     * keeps status ok but leaves the fields -1 — the caller
     * treats the batch as confirmed either way (the radio
     * answered ok), never guesses numbers.
     */
    public static ReadSyncAnswer parseReadSyncAnswer(byte[] payload) {
        ReadSyncAnswer a = new ReadSyncAnswer();
        if (payload == null || payload.length == 0) return a;
        a.status = payload[0] & 0xFF;
        if (a.status != STATUS_OK) {
            if (payload.length > 1) {
                a.reason = new String(payload, 1,
                        payload.length - 1,
                        StandardCharsets.UTF_8).trim();
            }
            return a;
        }
        if (payload.length >= 8) {
            a.marked = payload[1] & 0xFF;
            a.unseen = u16(payload, 2);
            a.topSeq = u32(payload, 4);
        }
        return a;
    }

    /** EVENT kind 9 result: exact frame + RX SNR if any. */
    public static final class BbsEvent {
        /** The raw JL1 BBS frame, byte-exact. */
        public byte[] frame;
        /**
         * RX SNR (whole dB) the radio heard this frame
         * at, from the trailing byte new firmware appends
         * after SUB_FLAG_JL1_SNR opt-in; null when absent
         * (older firmware) or reported unknown (0x80).
         */
        public Double snrDb;
    }

    /**
     * Raw JL1 frame from an EVENT kind 9 payload, or null
     * when it is not one / does not decode as a BBS frame.
     * A trailing SNR byte (new firmware) is stripped, so
     * the returned frame is always byte-exact.
     */
    public static byte[] parseEventBbs(byte[] payload) {
        BbsEvent event = parseEventBbsEx(payload);
        return event == null ? null : event.frame;
    }

    /**
     * EVENT kind 9 payload with optional trailing SNR
     * byte (v0.2.50-test): [9][raw JL1 BBS frame] and,
     * only after SUB_FLAG_JL1_SNR opt-in on CAP_JL1_SNR
     * firmware, one i8 dB SNR byte (0x80 = unknown)
     * after the frame. The frame length comes from the
     * JL1 header itself (src/dst identity lengths +
     * payload length + CRC), so a payload exactly one
     * byte longer than the frame carries SNR and a
     * payload exactly frame-sized (older firmware) does
     * not. Anything else is not a BBS event.
     */
    public static BbsEvent parseEventBbsEx(byte[] payload) {
        return parseEventBbsEx(payload, null);
    }

    /**
     * Same, with the drop reason in {@code reason[0]} when
     * the payload claims EVENT kind 9 (BBS) but does not
     * decode (v0.2.52-test). Null reason = not a BBS event
     * at all (other kind / empty), which is normal radio
     * traffic. A kind-9 payload must never vanish quietly:
     * field 2027-01-01, gateway WELCOME fragments ACKed by
     * the radio never showed in the app, no log line.
     */
    public static BbsEvent parseEventBbsEx(byte[] payload,
                                           String[] reason) {
        if (payload == null || payload.length == 0
                || payload[0] != EVENT_BBS) {
            return null;
        }
        if (payload.length < 21) {
            if (reason != null) {
                reason[0] = "BBS event drop: too short, "
                        + payload.length
                        + " payload bytes (min 21)";
            }
            return null;
        }
        int frameLen = jl1FrameLength(payload, 1);
        if (frameLen <= 0) {
            if (reason != null) {
                reason[0] = "BBS event drop: bad JL1 header"
                        + " (magic/identity lengths), "
                        + payload.length + " payload bytes";
            }
            return null;
        }
        int carried = payload.length - 1;
        Double snrDb = null;
        if (carried == frameLen + 1) {
            snrDb = decodeSnrByte(payload[payload.length - 1]);
        } else if (carried != frameLen) {
            if (reason != null) {
                reason[0] = "BBS event drop: length mismatch,"
                        + " header says frame " + frameLen
                        + " bytes, payload carries "
                        + carried;
            }
            return null;
        }
        byte[] frame = new byte[frameLen];
        System.arraycopy(payload, 1, frame, 0, frameLen);
        Jl1Protocol.Frame decoded =
                Jl1Protocol.decodeFrame(frame);
        if (decoded == null) {
            if (reason != null) {
                reason[0] = "BBS event drop: JL1 frame"
                        + " decode failed (CRC/format), "
                        + frameLen + " frame bytes, type 0x"
                        + Integer.toHexString(
                                frame[2] & 0x0F);
            }
            return null;
        }
        if (!BbsRadio.isBbsType(decoded.type)) {
            if (reason != null) {
                reason[0] = "BBS event drop: non-BBS JL1"
                        + " type 0x"
                        + Integer.toHexString(decoded.type)
                        + " from " + decoded.src;
            }
            return null;
        }
        BbsEvent event = new BbsEvent();
        event.frame = frame;
        event.snrDb = snrDb;
        return event;
    }

    /**
     * Total JL1 frame length from its header at
     * {@code off}, or -1 when the header does not fit:
     * 11 fixed bytes through the src-length byte, src,
     * dst-length byte, dst, payload length (u16 BE),
     * payload, CRC32. Mirrors Jl1Protocol.decodeFrame,
     * which still validates the exact slice (CRC incl.).
     */
    private static int jl1FrameLength(byte[] b, int off) {
        if (off < 0 || off + 11 > b.length) return -1;
        if ((b[off] & 0xFF) != 0x4A
                || (b[off + 1] & 0xFF) != 0x4C) {
            return -1;
        }
        int srcLen = b[off + 10] & 0xFF;
        if (srcLen < 2 || srcLen > Jl1Protocol.MAX_IDENTITY) {
            return -1;
        }
        int pos = off + 11 + srcLen;
        if (pos >= b.length) return -1;
        int dstLen = b[pos] & 0xFF;
        if (dstLen < 1 || dstLen > Jl1Protocol.MAX_IDENTITY) {
            return -1;
        }
        pos += 1 + dstLen;
        if (pos + 2 > b.length) return -1;
        int payloadLen = ((b[pos] & 0xFF) << 8)
                | (b[pos + 1] & 0xFF);
        return (pos + 2 - off) + payloadLen + 4;
    }

    private static byte[] utf8(String s, String what) {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        if (b.length > 255) {
            throw new IllegalArgumentException(what + " too long");
        }
        return b;
    }

    private static byte[] checkedJl1(byte[] payload) {
        if (payload.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("JL1 payload too long: "
                    + payload.length + " (max " + MAX_PAYLOAD + ")");
        }
        return payload;
    }

    /** JL1 send/CQ/quick answer: [0][msg_id u16 LE] or [4][reason]. */
    public static final class Jl1Answer {
        public int status = -1;
        /** Queued message id on success; -1 when not carried. */
        public int msgId = -1;
        /** Refusal reason (UTF-8) when the radio sent one. */
        public String reason = "";
        // Encryption-config answer fields (sub-op 4 only, set by
        // parseJl1EncAnswer): the radio answers immediately with
        // [status][enc_on][has_key][deriving][progress %] and
        // derives the key in the background; deriving=1 means
        // poll STATUS until it clears. encKnown/derivingKnown
        // stay false on older firmware that answers a bare
        // [status] after deriving (or not at all).
        public boolean encKnown;
        public boolean encOn;
        public boolean hasKey;
        public boolean derivingKnown;
        public boolean deriving;
        /** Derivation progress 0-100; -1 when not reported. */
        public int encProgress = -1;
    }

    public static Jl1Answer parseJl1Answer(byte[] payload) {
        Jl1Answer a = new Jl1Answer();
        if (payload.length == 0) return a;
        a.status = payload[0] & 0xFF;
        if (a.status == STATUS_OK) {
            if (payload.length >= 3) a.msgId = u16(payload, 1);
        } else if (payload.length > 1) {
            a.reason = new String(payload, 1, payload.length - 1,
                    StandardCharsets.UTF_8).trim();
        }
        return a;
    }

    /**
     * JL1 encryption-config answer (sub-op 4): on success
     * [0][enc_on u8][has_key u8][deriving u8][progress u8 %],
     * answered immediately — the radio derives in chunks and
     * the app polls STATUS (same 4 bytes appended there) until
     * deriving clears, progress 100 when idle. Older firmware
     * answers a bare [0] (encKnown false: it derived before
     * answering, so the config is simply done) or refuses with
     * [status][reason] like every JL1 answer.
     */
    public static Jl1Answer parseJl1EncAnswer(byte[] payload) {
        Jl1Answer a = new Jl1Answer();
        if (payload.length == 0) return a;
        a.status = payload[0] & 0xFF;
        if (a.status != STATUS_OK) {
            if (payload.length > 1) {
                a.reason = new String(payload, 1,
                        payload.length - 1,
                        StandardCharsets.UTF_8).trim();
            }
            return a;
        }
        if (payload.length >= 3) {
            a.encKnown = true;
            a.encOn = payload[1] != 0;
            a.hasKey = payload[2] != 0;
        }
        if (payload.length >= 5) {
            a.derivingKnown = true;
            a.deriving = payload[3] != 0;
            a.encProgress = Math.max(0,
                    Math.min(100, payload[4] & 0xFF));
        }
        return a;
    }

    // JL1 decoder states in the status answer.
    public static final int JL1_STATE_OFF = 0;
    public static final int JL1_STATE_DECODER_ON = 1;
    public static final int JL1_STATE_TOOL_OPEN = 2;

    public static String jl1StateName(int state) {
        switch (state) {
            case JL1_STATE_OFF: return "off";
            case JL1_STATE_DECODER_ON: return "decoder on";
            case JL1_STATE_TOOL_OPEN: return "tool open";
            default: return "state " + state;
        }
    }

    /** Send-location mode name (MENU 0 4 7 7): 0/1/2, else raw. */
    public static String jl1LocModeName(int mode) {
        switch (mode) {
            case 0: return "Off";
            case 1: return "Grid";
            case 2: return "Grid+GPS";
            default: return "mode " + mode;
        }
    }

    /**
     * JL1 status answer: [0][state u8][freq 10 Hz units u32 LE]
     * [heard u16 LE][last_len u8][last bytes UTF-8], then — identity
     * in the radio (v0.2.15) — optionally appended:
     * [identity_len u8][identity][grid_len u8][grid]
     * [loc_mode u8 0/1/2][has_pos u8][lat i32 LE deg*1e7]
     * [lon i32 LE deg*1e7, only when has_pos]. Older firmware ends
     * after {@code last}: identityKnown stays false and the app
     * shows "identity unknown — update radio firmware" instead of
     * guessing. A truncated extension is ignored the same way;
     * the base status is never thrown away over it.
     *
     * <p>Encryption extension (v0.2.21), appended after the
     * identity extension (after lat/lon when present):
     * [enc_on u8][has_key u8], and since the chunked-KDF
     * firmware fix the same 4 bytes as the sub-op 4 answer:
     * [enc_on u8][has_key u8][deriving u8][progress u8 %]
     * (progress 100 when idle). Older firmware ends before the
     * extension (encKnown false, Settings shows unknown) or
     * after the first 2 bytes (derivingKnown false).
     */
    public static final class Jl1Status {
        public int status = -1;
        public int state;
        /** Frequency in 10 Hz units, as the firmware stores it. */
        public long freq10Hz;
        public int heard;
        /** Last heard JL1 text/identity, as the radio reports it. */
        public String last = "";
        /** Refusal reason when status is not ok. */
        public String reason = "";
        /** True when the identity extension was present and whole. */
        public boolean identityKnown;
        /** Radio identity (station identity CALL[-SSID],
         *  -7 = handheld, canonicalised), "" when not set. */
        public String identity = "";
        /** Radio grid (fixed position / GPS), "" when unknown. */
        public String grid = "";
        /** Send location (MENU 0 4 7 7): 0 Off, 1 Grid, 2 Grid+GPS. */
        public int locMode = -1;
        public boolean hasPos;
        public double lat;
        public double lon;
        /** True when the encryption extension was present. */
        public boolean encKnown;
        /** Radio payload encryption on (only when encKnown). */
        public boolean encOn;
        /** A key is set in the radio (only when encKnown). */
        public boolean hasKey;
        /** True when deriving/progress were reported (new fw). */
        public boolean derivingKnown;
        /** Radio is deriving a key right now (chunked KDF). */
        public boolean deriving;
        /** Derivation progress 0-100 (100 idle); -1 unknown. */
        public int encProgress = -1;
        /** True when the tx-status append byte was present. */
        public boolean txStatusKnown;
        /** Last JL1 TX: 0 idle, 1 sending, 2 sent ok,
         *  3 failed/dropped, 4 acked; -1 unknown. */
        public int txStatus = -1;

        public String txStatusName() {
            return jl1TxStatusName(txStatus);
        }

        public double freqMHz() { return freq10Hz * 10.0 / 1_000_000.0; }

        /** One console line, e.g. for the Monkey Talkie panel. */
        public String describe() {
            if (status != STATUS_OK) {
                return "JL1 status: " + statusName(status)
                        + (reason.isEmpty() ? "" : " — " + reason);
            }
            StringBuilder sb = new StringBuilder("JL1 binary: ")
                    .append(jl1StateName(state));
            if (freq10Hz > 0) {
                sb.append(" · ").append(String.format(
                        java.util.Locale.US, "%.3f MHz", freqMHz()));
            }
            sb.append(" · heard ").append(heard);
            if (txStatusKnown) {
                sb.append(" · tx ").append(txStatusName())
                        .append(" (").append(txStatus)
                        .append(")");
            }
            if (!last.isEmpty()) sb.append(" · last: ").append(last);
            sb.append(" · ").append(identityLine());
            return sb.toString();
        }

        /**
         * The radio identity in one line for Settings/header:
         * "radio PD1XYZ · grid JO22NC · send location Grid", or
         * the graceful old-firmware / no-callsign wording.
         */
        public String identityLine() {
            if (!identityKnown) {
                return "identity unknown — update radio firmware";
            }
            StringBuilder sb = new StringBuilder("radio ");
            sb.append(identity.isEmpty()
                    ? "(no callsign set — MENU 0 8 6 1)" : identity);
            if (!grid.isEmpty()) sb.append(" · grid ").append(grid);
            if (locMode >= 0) {
                sb.append(" · send location ")
                        .append(jl1LocModeName(locMode));
            }
            if (encKnown) sb.append(" · ").append(encLine());
            return sb.toString();
        }

        /**
         * Radio encryption in one line for Settings:
         * "radio ENC on · key set in radio", "radio ENC off ·
         * no key in radio", or the unknown wording for older
         * firmware that does not report it.
         */
        public String encLine() {
            if (!encKnown) {
                return "radio ENC unknown — update radio firmware";
            }
            String line = "radio ENC " + (encOn ? "on" : "off")
                    + (hasKey ? " · key set in radio"
                              : " · no key in radio");
            if (derivingKnown && deriving) {
                line += " · setting key… "
                        + Math.max(0, encProgress) + "%";
            }
            return line;
        }
    }

    public static Jl1Status parseJl1Status(byte[] payload) {
        Jl1Status s = new Jl1Status();
        if (payload.length == 0) return s;
        s.status = payload[0] & 0xFF;
        if (s.status != STATUS_OK) {
            if (payload.length > 1) {
                s.reason = new String(payload, 1, payload.length - 1,
                        StandardCharsets.UTF_8).trim();
            }
            return s;
        }
        if (payload.length < 9) {
            // Truncated success: treat as malformed, never guess.
            s.status = STATUS_BAD_FRAME;
            s.reason = "short JL1 status answer";
            return s;
        }
        s.state = payload[1] & 0xFF;
        s.freq10Hz = u32(payload, 2);
        s.heard = u16(payload, 6);
        int lastLen = payload[8] & 0xFF;
        int take = Math.min(lastLen, payload.length - 9);
        s.last = new String(payload, 9, take, StandardCharsets.UTF_8);
        // Identity extension (optional, appended after last). Any
        // shortfall leaves identityKnown false — old firmware and
        // truncated answers degrade to "identity unknown".
        int i = 9 + lastLen;
        if (take == lastLen && i < payload.length) {
            int idLen = payload[i++] & 0xFF;
            if (i + idLen < payload.length) {
                String identity = new String(payload, i, idLen,
                        StandardCharsets.UTF_8).trim();
                i += idLen;
                int gridLen = payload[i++] & 0xFF;
                if (i + gridLen + 2 <= payload.length) {
                    String grid = new String(payload, i, gridLen,
                            StandardCharsets.UTF_8).trim();
                    i += gridLen;
                    int locMode = payload[i++] & 0xFF;
                    int hasPos = payload[i++] & 0xFF;
                    boolean posOk = true;
                    double lat = 0, lon = 0;
                    if (hasPos != 0) {
                        if (i + 8 <= payload.length) {
                            lat = i32(payload, i) / 1e7;
                            lon = i32(payload, i + 4) / 1e7;
                        } else {
                            posOk = false;
                        }
                    }
                    if (posOk) {
                        s.identityKnown = true;
                        // Canonical station identity: the
                        // radio reports e.g. PD1XYZ-7; -0 and
                        // case fold to the bare call. An
                        // unparseable identity stays raw so
                        // Settings shows what the radio said.
                        String canonical = Jl1Protocol
                                .normalizeIdentity(identity);
                        s.identity = canonical.isEmpty()
                                ? identity : canonical;
                        s.grid = grid;
                        s.locMode = locMode;
                        s.hasPos = hasPos != 0;
                        s.lat = lat;
                        s.lon = lon;
                        // Encryption extension (v0.2.21),
                        // appended after lat/lon when present:
                        // [enc_on][has_key], new firmware adds
                        // [deriving][progress %] (100 idle).
                        int encAt = i + (hasPos != 0 ? 8 : 0);
                        if (encAt + 2 <= payload.length) {
                            s.encKnown = true;
                            s.encOn = payload[encAt] != 0;
                            s.hasKey = payload[encAt + 1] != 0;
                            if (encAt + 4 <= payload.length) {
                                s.derivingKnown = true;
                                s.deriving =
                                        payload[encAt + 2] != 0;
                                s.encProgress = Math.max(0,
                                        Math.min(100,
                                                payload[encAt + 3]
                                                        & 0xFF));
                                // TX-status append byte
                                // after ENC progress (new
                                // firmware); absent = old.
                                if (encAt + 5
                                        <= payload.length) {
                                    s.txStatusKnown = true;
                                    s.txStatus =
                                            payload[encAt + 4]
                                                    & 0xFF;
                                }
                            }
                        }
                    }
                }
            }
        }
        return s;
    }

    // ------------------------------------------------------------ answers

    public static final class Hello {
        public int protocol;
        public int maxPayload;
        /** False: send AUTH (PIN) first. */
        public boolean mayGoOn;
        public String firmwareVersion = "";
        public int build;
        public int caps;

        public boolean hasLineCmds() { return (caps & CAP_LINE_CMDS) != 0; }
        /** Binary JL1 send/CQ/quick/status (type 0x65) supported. */
        public boolean hasJl1() { return (caps & CAP_JL1) != 0; }
        /** JL1 BBS-via-radio frames (sub-op 5) supported. */
        public boolean hasJl1Bbs() {
            return (caps & CAP_JL1_BBS) != 0;
        }
        /** JL1 link fragmentation (sub-op 6) supported. */
        public boolean hasJl1Fragment() {
            return (caps & CAP_JL1_FRAGMENT) != 0;
        }
        /** JL1 read-state sync (sub-op 7) supported. */
        public boolean hasJl1ReadSync() {
            return (caps & CAP_JL1_READ_SYNC) != 0;
        }
        /** JL1 SNR in log records / BBS events (caps 128). */
        public boolean hasJl1Snr() {
            return (caps & CAP_JL1_SNR) != 0;
        }
    }

    /**
     * Parse a HELLO answer payload (status byte first): protocol, max
     * payload, may-go-on, length-prefixed firmware version, build byte,
     * capability byte, then layout/list bytes we don't need.
     */
    public static Hello parseHello(byte[] payload) {
        if (payload.length < 4 || payload[0] != STATUS_OK) return null;
        Hello h = new Hello();
        h.protocol = payload[1] & 0xFF;
        h.maxPayload = payload[2] & 0xFF;
        h.mayGoOn = payload[3] != 0;
        int i = 4;
        if (i < payload.length) {
            int len = payload[i] & 0xFF;
            i++;
            int take = Math.min(len, payload.length - i);
            h.firmwareVersion = new String(payload, i, take, StandardCharsets.UTF_8);
            i += len;
        }
        if (i < payload.length) h.build = payload[i++] & 0xFF;
        if (i < payload.length) h.caps = payload[i] & 0xFF;
        return h;
    }

    /** CMD/MORE answer: status, more-flag, then output text. */
    public static final class CmdAnswer {
        public int status;
        public boolean more;
        public String text = "";
    }

    public static CmdAnswer parseCmdAnswer(byte[] payload) {
        CmdAnswer a = new CmdAnswer();
        if (payload.length == 0) {
            a.status = -1;
            return a;
        }
        a.status = payload[0] & 0xFF;
        if (a.status == STATUS_OK) {
            a.more = payload.length > 1 && payload[1] != 0;
            if (payload.length > 2) {
                a.text = new String(payload, 2, payload.length - 2,
                        StandardCharsets.UTF_8);
            }
        } else if (payload.length > 1) {
            // Refusals carry the terminal's reason as text.
            a.text = new String(payload, 1, payload.length - 1,
                    StandardCharsets.UTF_8);
        }
        return a;
    }

    // ------------------------------------------------------------ event log

    public static final class LogRecord {
        public long seq;
        public long agoSeconds;
        public int src;
        public int slot;
        public int flags;
        /** Frequency in 10 Hz units, as the firmware stores it. */
        public long freq10Hz;
        public long id;
        public int x;
        public int y;
        public boolean hasPos;
        public double lat;
        public double lon;
        public String name = "";
        public String text = "";
        /** Offset just past this record in the parsed buffer. */
        public int nextOffset;

        public boolean isJl1() { return src == SRC_JL1; }
        /** Still unseen on the radio (red lamp / event log). */
        public boolean isUnread() {
            return (flags & LOG_UNREAD) != 0;
        }
        public boolean isLongHead() { return (flags & LOG_LONG) != 0; }
        public boolean isPart() { return (flags & LOG_PART) != 0; }
        public int partNumber() { return (flags >>> LOG_PART_SHIFT) & 3; }
        public double freqMHz() { return freq10Hz * 10.0 / 1_000_000.0; }
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xFFL) | ((b[off + 1] & 0xFFL) << 8)
                | ((b[off + 2] & 0xFFL) << 16) | ((b[off + 3] & 0xFFL) << 24);
    }

    private static int i32(byte[] b, int off) {
        return (int) u32(b, off);
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    /**
     * Parse one event-log record at {@code off} (as LOG_READ and the
     * SUB_LOG EVENT give it); null if it doesn't fit / is malformed.
     */
    public static LogRecord parseLogRecord(byte[] b, int off) {
        if (off < 0 || off + LOG_FIXED > b.length) return null;
        LogRecord r = new LogRecord();
        r.seq = u32(b, off);
        r.agoSeconds = u32(b, off + 4);
        r.src = b[off + 8] & 0xFF;
        r.slot = b[off + 9] & 0xFF;
        r.flags = b[off + 10] & 0xFF;
        r.freq10Hz = u32(b, off + 11);
        r.id = u32(b, off + 15);
        r.x = u16(b, off + 19);
        r.y = u16(b, off + 21);
        int i = off + LOG_FIXED;
        r.hasPos = (r.flags & LOG_POS) != 0;
        if (r.hasPos) {
            if (i + 8 > b.length) return null;
            r.lat = i32(b, i) / 1e7;
            r.lon = i32(b, i + 4) / 1e7;
            i += 8;
        }
        if (i >= b.length) return null;
        int nameLen = b[i++] & 0xFF;
        if (i + nameLen > b.length) return null;
        r.name = new String(b, i, nameLen, StandardCharsets.UTF_8);
        i += nameLen;
        if (i >= b.length) return null;
        int textLen = b[i++] & 0xFF;
        if (i + textLen > b.length) return null;
        r.text = new String(b, i, textLen, StandardCharsets.UTF_8);
        i += textLen;
        r.nextOffset = i;
        return r;
    }

    public static final class LogRead {
        public int status;
        /** Next sequence number (newest + 1; 0 when the log is empty). */
        public long topSeq;
        public int kept;
        public final List<LogRecord> records = new ArrayList<>();
    }

    /**
     * Parse a LOG_READ answer payload (status first): next seq (u32),
     * records held (u16), count (u8), then that many records,
     * newest first.
     */
    public static LogRead parseLogRead(byte[] payload) {
        LogRead out = new LogRead();
        if (payload.length == 0) {
            out.status = -1;
            return out;
        }
        out.status = payload[0] & 0xFF;
        if (out.status != STATUS_OK || payload.length < 8) return out;
        out.topSeq = u32(payload, 1);
        out.kept = u16(payload, 5);
        int count = payload[7] & 0xFF;
        int off = 8;
        for (int n = 0; n < count; n++) {
            LogRecord r = parseLogRecord(payload, off);
            if (r == null) break;
            out.records.add(r);
            off = r.nextOffset;
        }
        return out;
    }

    /**
     * Parse an EVENT frame payload; returns the log record for a
     * SUB_LOG event (kind 5, then one record), else null.
     */
    public static LogRecord parseEventLog(byte[] payload) {
        if (payload.length < 1 + LOG_FIXED || payload[0] != EVENT_LOG) {
            return null;
        }
        return parseLogRecord(payload, 1);
    }

    // ------------------------------------------------------------ JL1 in the log

    /**
     * A JL1 message as the radio's event log carries it: name is the
     * sender identity; text is the display text the firmware built —
     * directed chat as "SRC &gt; DST: text", CQ as "CQ text", HELLO as
     * "HELLO text", ACK as "ACK SRC &gt; DST msg N", broadcast chat as
     * the plain text. Long texts continue in LOG_PART records.
     */
    public static final class Jl1Log {
        public String from = "";
        /** "*" for broadcast/CQ/HELLO, else the addressed station. */
        public String dst = "*";
        public boolean broadcast = true;
        public String text = "";
        public boolean ack;
        /** ACKed message id ("ACK SRC > DST msg N"); -1 if absent. */
        public int ackMsgId = -1;
        /**
         * RX SNR (dB) the radio heard this frame at, from
         * record x (v0.2.50-test, CAP_JL1_SNR firmware);
         * null on older firmware (x = 0). For a relayed
         * copy this is the repeater path's SNR, never the
         * originator's direct SNR.
         */
        public Double rxSnrDb;
        /**
         * ACK records only: SNR (dB) the ACKing station
         * reported for OUR signal in its ACK payload,
         * from record y; null when unknown / not an ACK.
         * This is the TX reading for {@link #from}.
         */
        public Double ackSnrDb;
        /**
         * Relay station from a "[via X hN]" annotation
         * (ACK records), or "" for a direct copy. A
         * relayed ACK proves reachability but its SNR
         * values are not direct-path readings.
         */
        public String relayVia = "";
    }

    public static Jl1Log parseJl1Log(LogRecord r) {
        if (r == null || !r.isJl1()) return null;
        Jl1Log j = new Jl1Log();
        j.rxSnrDb = decodeSnrField(r.x);
        j.from = canonicalIdentity(
                r.name == null ? "" : r.name.trim());
        String text = r.text == null ? "" : r.text;
        // "[Part i/n] " prefix on multi-fragment messages.
        if (text.startsWith("[Part ") && text.length() > 13
                && text.charAt(12) == ' ') {
            text = text.substring(13);
        }
        // ACK first, but only the real ACK shape
        // "ACK SRC > DST msg N" (optionally relay-annotated
        // "[via X h1]"): a broadcast chat that merely starts
        // with "ACK " is a message, not an ACK (v0.2.37
        // audit — it used to be swallowed whole).
        if (text.startsWith("ACK ")) {
            String core = text;
            int viaAt = core.lastIndexOf(" [via ");
            if (viaAt > 0 && core.endsWith("]")) {
                String ann = core.substring(
                        viaAt + 6, core.length() - 1).trim();
                int space = ann.indexOf(' ');
                j.relayVia = canonicalIdentity(space > 0
                        ? ann.substring(0, space) : ann);
                core = core.substring(0, viaAt);
            }
            String[] route = splitRoute(core.substring(4));
            int msgAt = core.lastIndexOf(" msg ");
            int ackId = -1;
            if (msgAt >= 0) {
                try {
                    ackId = Integer.parseInt(
                            core.substring(msgAt + 5).trim());
                } catch (NumberFormatException ignored) {
                    ackId = -1;
                }
            }
            if (route != null && ackId >= 0) {
                j.ack = true;
                j.text = text;
                if (j.from.isEmpty()) j.from = route[0];
                j.dst = canonicalIdentity(route[1]);
                j.broadcast = false;
                j.ackMsgId = ackId;
                j.ackSnrDb = decodeSnrField(r.y);
                return j;
            }
            // Not the ACK shape: fall through as chat text.
        }
        // Directed: "SRC > DST: text". Do not require SRC to equal
        // the record name byte-for-byte (case, identity@grid suffix
        // or a truncated name must not demote a directed message to
        // anonymous broadcast — field bug 2026-12-24). The record
        // name stays the sender when present; SRC fills an empty one.
        String[] route = splitRoute(text);
        if (route != null && senderMatches(route[0], j.from)) {
            int colon = text.indexOf(": ", route[2].length());
            if (colon >= 0) {
                if (j.from.isEmpty()) j.from = route[0];
                j.dst = canonicalIdentity(route[1]);
                j.broadcast = false;
                j.text = text.substring(colon + 2);
                return j;
            }
        }
        if (j.from.isEmpty()) j.from = "?";
        j.text = text;
        return j;
    }

    /**
     * Split "SRC > DST: rest" (or "SRC > DST msg N") into
     * {src, dst, prefixUpToDst}; null when the shape does not fit.
     * Identities are single tokens without spaces or colons.
     */
    /**
     * Canonical station identity (CALL[-SSID], -0 dropped)
     * when the token parses as one; the raw token otherwise
     * (display names, "?", broadcast "*").
     */
    private static String canonicalIdentity(String token) {
        String normalized = Jl1Protocol.normalizeIdentity(token);
        return normalized.isEmpty() ? token : normalized;
    }

    private static String[] splitRoute(String text) {
        int arrow = text.indexOf(" > ");
        if (arrow <= 0) return null;
        String src = text.substring(0, arrow).trim();
        if (!isIdentityToken(src)
                || Jl1Protocol.normalizeIdentity(src).isEmpty()) {
            return null;
        }
        int dstStart = arrow + 3;
        int dstEnd = dstStart;
        while (dstEnd < text.length()) {
            char c = text.charAt(dstEnd);
            if (c == ':' || c == ' ') break;
            dstEnd++;
        }
        if (dstEnd == dstStart) return null;
        String dst = text.substring(dstStart, dstEnd);
        if (!isIdentityToken(dst)
                || Jl1Protocol.normalizeIdentity(dst).isEmpty()) {
            return null;
        }
        return new String[]{src, dst, text.substring(0, dstEnd)};
    }

    /**
     * The SRC token in the display text versus the record name:
     * equal ignoring case and @suffix, one a truncation of the
     * other, or no name at all. Anything else is plain broadcast
     * text that merely contains " > " and stays broadcast.
     */
    private static boolean senderMatches(String src, String name) {
        if (name.isEmpty()) return true;
        // Same operator, any SSID: the record name may carry
        // the bare call while the route text names CALL-7
        // (or the other way round); truncation tolerance as
        // before. The sender identity itself is kept exact.
        if (ChatRouting.sameOperator(src, name)) return true;
        String a = ChatRouting.callsignOf(src);
        String b = ChatRouting.callsignOf(name);
        return a.equals(b) || a.startsWith(b) || b.startsWith(a);
    }

    private static boolean isIdentityToken(String s) {
        if (s.isEmpty() || s.length() > 32) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '@' || c == '.'
                    || c == '-' || c == '_' || c == '/' || c == '*';
            if (!ok) return false;
        }
        return true;
    }
}
