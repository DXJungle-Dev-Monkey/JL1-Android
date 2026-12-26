// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * JL1 relay / multihop extension trailer (v0.2.25), shared
 * wire spec with the Monkey Talkie firmware and the DX Jungle
 * site repeater. By DX Jungle — dxjungle.nl (Dev-Monkey).
 *
 * <p>Flags (Jl1Protocol): {@code 0x20} RELAYED, {@code 0x40}
 * EXT_TRAILER, {@code 0x80} reserved. The trailer sits at the
 * END of the payload, after the core payload:
 *
 * <pre>
 *   [core][ext_body][ext_len u8][0x4A 'J'][0x58 'X']
 * </pre>
 *
 * {@code ext_len} is the total trailer length in bytes,
 * including the ext_len byte itself and the 2 magic bytes, so
 * {@code ext_body} is {@code ext_len - 3} bytes and the trailer
 * starts at {@code payload.length - ext_len}.
 * {@code ext_body = [version=1][hop_count][hop_limit][TLVs]},
 * TLV = {@code [type][len][value]}:
 *
 * <ul>
 *   <li>1 ORIGIN — identity bytes (UTF-8)</li>
 *   <li>2 LAST_RELAY — identity bytes</li>
 *   <li>3 PATH — length-prefixed identities, at most 4</li>
 *   <li>4 ORIGIN_MSG — u16 BE</li>
 *   <li>5 GATEWAY — identity bytes</li>
 *   <li>6 SESSION_BINDING — opaque bytes</li>
 *   <li>7 RX_SNR — i8 dB</li>
 *   <li>8 FREQ_HZ — u32 BE</li>
 *   <li>9 TIMESTAMP — u32 BE (unix seconds)</li>
 *   <li>10 ROLE — bits: 0 repeater, 1 gateway, 2 BBS,
 *       3 internet-bridge</li>
 * </ul>
 *
 * Unknown TLVs are skipped on parse and preserved verbatim
 * when a trailer is re-encoded, so a future gateway/repeater
 * can forward headers it does not understand. The parser
 * validates flag + magic + length + version; anything invalid
 * means the whole payload is ordinary core payload — never a
 * crash, never a silent strip of real text.
 *
 * <p>ENC interaction: with flag {@code 0x10} the trailer sits
 * after ciphertext+tag, is stripped before decryption, and is
 * not part of the AAD (Jl1Crypto.aad binds src/dst/msg/kind
 * only). A repeater keeps src/dst/kind/session/msg_id/frag
 * and the core payload byte-identical and only appends or
 * updates the trailer — that is what makes relay copies
 * dedupable on src+dst+kind+msg_id+frag+hash(core).
 *
 * <p>Pure Java 8, no Android imports, unit-tested.
 */
public final class Jl1Ext {

    public static final int VERSION = 1;
    public static final int MAGIC_J = 0x4a; // 'J'
    public static final int MAGIC_X = 0x58; // 'X'
    /** version + hop_count + hop_limit. */
    public static final int BODY_HEADER = 3;
    /** ext_len byte + 2 magic bytes. */
    public static final int TRAILER_TAIL = 3;
    public static final int MAX_PATH = 4;

    public static final int TLV_ORIGIN = 1;
    public static final int TLV_LAST_RELAY = 2;
    public static final int TLV_PATH = 3;
    public static final int TLV_ORIGIN_MSG = 4;
    public static final int TLV_GATEWAY = 5;
    public static final int TLV_SESSION_BINDING = 6;
    public static final int TLV_RX_SNR = 7;
    public static final int TLV_FREQ_HZ = 8;
    public static final int TLV_TIMESTAMP = 9;
    public static final int TLV_ROLE = 10;

    public static final int ROLE_REPEATER = 1;
    public static final int ROLE_GATEWAY = 2;
    public static final int ROLE_BBS = 4;
    public static final int ROLE_INTERNET_BRIDGE = 8;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Jl1Ext() {
    }

    /** One parsed (or to-be-built) extension trailer. */
    public static final class Trailer {
        public int version = VERSION;
        public int hopCount;
        public int hopLimit;
        public String origin = "";
        public String lastRelay = "";
        public final List<String> path = new ArrayList<String>();
        /** -1 = absent. */
        public int originMsg = -1;
        public String gateway = "";
        /** Opaque, null = absent. Never interpreted here. */
        public byte[] sessionBinding;
        /** Null = absent. */
        public Integer rxSnrDb;
        /** -1 = absent. */
        public long freqHz = -1;
        /** -1 = absent, unix seconds. */
        public long timestamp = -1;
        /** -1 = absent, else ROLE_* bits. */
        public int role = -1;
        /** Unknown TLVs, preserved verbatim on re-encode. */
        public final List<byte[]> unknownTlvs =
                new ArrayList<byte[]>();

        /** True when this copy travelled through a relay. */
        public boolean relayed() {
            return hopCount > 0 || !lastRelay.isEmpty()
                    || !path.isEmpty();
        }

        /** Deep-enough copy (lists/arrays cloned). */
        public Trailer copy() {
            Trailer t = new Trailer();
            t.version = version;
            t.hopCount = hopCount;
            t.hopLimit = hopLimit;
            t.origin = origin;
            t.lastRelay = lastRelay;
            t.path.addAll(path);
            t.originMsg = originMsg;
            t.gateway = gateway;
            t.sessionBinding = sessionBinding == null
                    ? null : sessionBinding.clone();
            t.rxSnrDb = rxSnrDb;
            t.freqHz = freqHz;
            t.timestamp = timestamp;
            t.role = role;
            for (byte[] raw : unknownTlvs) {
                t.unknownTlvs.add(raw.clone());
            }
            return t;
        }

        /**
         * The trailer a repeater/gateway forwards after one
         * more hop through {@code me}: hop_count + 1,
         * LAST_RELAY = me, PATH appended (capped at 4, oldest
         * middle entries drop first so origin-side and latest
         * relays stay visible). The core payload and header
         * are the caller's to keep byte-identical.
         */
        public Trailer withHop(String me) {
            Trailer t = copy();
            String id = Jl1Protocol.normalizeIdentity(me);
            t.hopCount = Math.min(255, hopCount + 1);
            if (!id.isEmpty()) {
                t.lastRelay = id;
                if (t.path.isEmpty()
                        || !id.equals(t.path.get(
                                t.path.size() - 1))) {
                    t.path.add(id);
                }
                while (t.path.size() > MAX_PATH) {
                    // Keep the first relay and the newest ones.
                    t.path.remove(1);
                }
            }
            return t;
        }

        /** Short bubble sub-line, e.g. "↻ via 19XX01 · hop 2/4". */
        public String label() {
            StringBuilder sb = new StringBuilder("↻");
            if (!lastRelay.isEmpty()) {
                sb.append(" via ").append(lastRelay);
            }
            if (hopCount > 0) {
                sb.append(" · hop ").append(hopCount);
                if (hopLimit > 0) {
                    sb.append('/').append(hopLimit);
                }
            }
            return sb.toString();
        }

        /** Full tap-for-details text ("" when nothing known). */
        public String detail() {
            StringBuilder sb = new StringBuilder();
            if (!origin.isEmpty()) {
                sb.append("Origin: ").append(origin).append('\n');
            }
            if (!lastRelay.isEmpty()) {
                sb.append("Last relay: ").append(lastRelay)
                        .append('\n');
            }
            if (!path.isEmpty()) {
                sb.append("Path: ");
                for (int i = 0; i < path.size(); i++) {
                    if (i > 0) sb.append(" → ");
                    sb.append(path.get(i));
                }
                sb.append('\n');
            }
            if (hopCount > 0 || hopLimit > 0) {
                sb.append("Hops: ").append(hopCount);
                if (hopLimit > 0) {
                    sb.append(" of max ").append(hopLimit);
                }
                sb.append('\n');
            }
            if (originMsg >= 0) {
                sb.append("Origin message id: ")
                        .append(originMsg).append('\n');
            }
            if (!gateway.isEmpty()) {
                sb.append("Gateway: ").append(gateway)
                        .append('\n');
            }
            if (role >= 0) {
                sb.append("Relay role: ")
                        .append(roleLabel(role)).append('\n');
            }
            if (rxSnrDb != null) {
                sb.append("Relay RX SNR: ").append(rxSnrDb)
                        .append(" dB\n");
            }
            if (freqHz > 0) {
                sb.append("Relay frequency: ")
                        .append(String.format(Locale.US,
                                "%.4f MHz", freqHz / 1000000.0))
                        .append('\n');
            }
            if (timestamp > 0) {
                sb.append("Relay time (unix): ")
                        .append(timestamp).append('\n');
            }
            return sb.toString().trim();
        }
    }

    /** Human label for ROLE bits. */
    public static String roleLabel(int role) {
        StringBuilder sb = new StringBuilder();
        if ((role & ROLE_REPEATER) != 0) appendRole(sb, "repeater");
        if ((role & ROLE_GATEWAY) != 0) appendRole(sb, "gateway");
        if ((role & ROLE_BBS) != 0) appendRole(sb, "BBS");
        if ((role & ROLE_INTERNET_BRIDGE) != 0) {
            appendRole(sb, "internet bridge");
        }
        return sb.length() == 0 ? "none" : sb.toString();
    }

    private static void appendRole(StringBuilder sb, String word) {
        if (sb.length() > 0) sb.append(", ");
        sb.append(word);
    }

    // ------------------------------------------------------------ parse

    /**
     * Parse the trailer of a payload, or null when there is no
     * valid trailer: EXT_TRAILER flag absent, magic/length/
     * version wrong, or a TLV running past the body. Null
     * means "treat the whole payload as core" — the caller
     * must never strip bytes on a null.
     */
    public static Trailer parse(byte[] payload, int flags) {
        if (payload == null
                || (flags & Jl1Protocol.FLAG_EXT_TRAILER) == 0) {
            return null;
        }
        int len = payload.length;
        if (len < BODY_HEADER + TRAILER_TAIL) return null;
        if ((payload[len - 2] & 0xff) != MAGIC_J
                || (payload[len - 1] & 0xff) != MAGIC_X) {
            return null;
        }
        int extLen = payload[len - 3] & 0xff;
        if (extLen < BODY_HEADER + TRAILER_TAIL
                || extLen > len) {
            return null;
        }
        int bodyAt = len - extLen;
        int bodyLen = extLen - TRAILER_TAIL;
        if ((payload[bodyAt] & 0xff) != VERSION) return null;
        Trailer t = new Trailer();
        t.version = VERSION;
        t.hopCount = payload[bodyAt + 1] & 0xff;
        t.hopLimit = payload[bodyAt + 2] & 0xff;
        int pos = bodyAt + BODY_HEADER;
        int end = bodyAt + bodyLen;
        while (pos < end) {
            if (pos + 2 > end) return null; // truncated TLV head
            int type = payload[pos] & 0xff;
            int valueLen = payload[pos + 1] & 0xff;
            if (pos + 2 + valueLen > end) return null;
            if (!applyTlv(t, type, payload, pos + 2, valueLen)) {
                return null;
            }
            pos += 2 + valueLen;
        }
        return pos == end ? t : null;
    }

    /** Apply one TLV; false = malformed value, trailer invalid. */
    private static boolean applyTlv(Trailer t, int type,
                                    byte[] payload, int at,
                                    int valueLen) {
        switch (type) {
            case TLV_ORIGIN:
                t.origin = identityValue(payload, at, valueLen);
                return t.origin != null;
            case TLV_LAST_RELAY:
                t.lastRelay = identityValue(payload, at, valueLen);
                return t.lastRelay != null;
            case TLV_GATEWAY:
                t.gateway = identityValue(payload, at, valueLen);
                return t.gateway != null;
            case TLV_PATH: {
                t.path.clear();
                int pos = at;
                int end = at + valueLen;
                while (pos < end) {
                    int idLen = payload[pos] & 0xff;
                    if (idLen == 0 || pos + 1 + idLen > end) {
                        return false;
                    }
                    String id = identityValue(payload, pos + 1,
                            idLen);
                    if (id == null) return false;
                    if (t.path.size() < MAX_PATH) t.path.add(id);
                    pos += 1 + idLen;
                }
                return pos == end;
            }
            case TLV_ORIGIN_MSG:
                if (valueLen != 2) return false;
                t.originMsg = ((payload[at] & 0xff) << 8)
                        | (payload[at + 1] & 0xff);
                return true;
            case TLV_SESSION_BINDING:
                t.sessionBinding = Arrays.copyOfRange(payload, at,
                        at + valueLen);
                return true;
            case TLV_RX_SNR:
                if (valueLen != 1) return false;
                t.rxSnrDb = Integer.valueOf(payload[at]);
                return true;
            case TLV_FREQ_HZ:
                if (valueLen != 4) return false;
                t.freqHz = u32(payload, at);
                return true;
            case TLV_TIMESTAMP:
                if (valueLen != 4) return false;
                t.timestamp = u32(payload, at);
                return true;
            case TLV_ROLE:
                if (valueLen != 1) return false;
                t.role = payload[at] & 0xff;
                return true;
            default: {
                // Unknown TLV: skip now, preserve for forwarding.
                byte[] raw = new byte[2 + valueLen];
                raw[0] = (byte) type;
                raw[1] = (byte) valueLen;
                System.arraycopy(payload, at, raw, 2, valueLen);
                t.unknownTlvs.add(raw);
                return true;
            }
        }
    }

    private static long u32(byte[] bytes, int at) {
        return ((bytes[at] & 0xffL) << 24)
                | ((bytes[at + 1] & 0xffL) << 16)
                | ((bytes[at + 2] & 0xffL) << 8)
                | (bytes[at + 3] & 0xffL);
    }

    /** Identity TLV value, or null when not a valid identity. */
    private static String identityValue(byte[] payload, int at,
                                        int len) {
        if (len == 0 || len > Jl1Protocol.MAX_IDENTITY) {
            return null;
        }
        String id = Jl1Protocol.normalizeIdentity(
                new String(payload, at, len, UTF8));
        return id.isEmpty() ? null : id;
    }

    // ------------------------------------------------------------ strip

    /**
     * Core payload with a valid trailer stripped. No valid
     * trailer (flag absent or parse failed) returns the
     * payload unchanged — for ENC this is the strip that must
     * happen before decryptPayload, and the trailer is never
     * part of the AAD.
     */
    public static byte[] core(byte[] payload, int flags) {
        if (parse(payload, flags) == null) {
            return payload == null ? new byte[0] : payload;
        }
        int extLen = payload[payload.length - 3] & 0xff;
        return Arrays.copyOf(payload, payload.length - extLen);
    }

    /** Raw trailer bytes of a valid trailer, or null. */
    public static byte[] rawTrailer(byte[] payload, int flags) {
        if (parse(payload, flags) == null) return null;
        int extLen = payload[payload.length - 3] & 0xff;
        return Arrays.copyOfRange(payload,
                payload.length - extLen, payload.length);
    }

    // ------------------------------------------------------------ build

    /**
     * Encode a trailer (ext_body + ext_len + magic). Throws
     * IllegalArgumentException when it cannot fit the u8
     * ext_len (max 255 trailer bytes) — a repeater then
     * forwards without a trailer instead of truncating one.
     */
    public static byte[] encode(Trailer t) {
        List<byte[]> tlvs = new ArrayList<byte[]>();
        addIdentityTlv(tlvs, TLV_ORIGIN, t.origin);
        addIdentityTlv(tlvs, TLV_LAST_RELAY, t.lastRelay);
        if (!t.path.isEmpty()) {
            int size = 0;
            List<byte[]> ids = new ArrayList<byte[]>();
            for (String id : t.path) {
                if (ids.size() >= MAX_PATH) break;
                byte[] b = id.getBytes(UTF8);
                ids.add(b);
                size += 1 + b.length;
            }
            byte[] value = new byte[size];
            int pos = 0;
            for (byte[] b : ids) {
                value[pos++] = (byte) b.length;
                System.arraycopy(b, 0, value, pos, b.length);
                pos += b.length;
            }
            tlvs.add(tlv(TLV_PATH, value));
        }
        if (t.originMsg >= 0) {
            tlvs.add(tlv(TLV_ORIGIN_MSG, new byte[]{
                    (byte) (t.originMsg >> 8),
                    (byte) t.originMsg}));
        }
        addIdentityTlv(tlvs, TLV_GATEWAY, t.gateway);
        if (t.sessionBinding != null) {
            tlvs.add(tlv(TLV_SESSION_BINDING, t.sessionBinding));
        }
        if (t.rxSnrDb != null) {
            tlvs.add(tlv(TLV_RX_SNR,
                    new byte[]{(byte) t.rxSnrDb.intValue()}));
        }
        if (t.freqHz >= 0) tlvs.add(tlv(TLV_FREQ_HZ, u32Bytes(t.freqHz)));
        if (t.timestamp >= 0) {
            tlvs.add(tlv(TLV_TIMESTAMP, u32Bytes(t.timestamp)));
        }
        if (t.role >= 0) {
            tlvs.add(tlv(TLV_ROLE, new byte[]{(byte) t.role}));
        }
        tlvs.addAll(t.unknownTlvs);
        int bodyLen = BODY_HEADER;
        for (byte[] raw : tlvs) bodyLen += raw.length;
        int extLen = bodyLen + TRAILER_TAIL;
        if (extLen > 255) {
            throw new IllegalArgumentException(
                    "ext trailer too long: " + extLen);
        }
        byte[] out = new byte[extLen];
        out[0] = (byte) VERSION;
        out[1] = (byte) t.hopCount;
        out[2] = (byte) t.hopLimit;
        int pos = BODY_HEADER;
        for (byte[] raw : tlvs) {
            System.arraycopy(raw, 0, out, pos, raw.length);
            pos += raw.length;
        }
        out[pos] = (byte) extLen;
        out[pos + 1] = (byte) MAGIC_J;
        out[pos + 2] = (byte) MAGIC_X;
        return out;
    }

    private static void addIdentityTlv(List<byte[]> tlvs, int type,
                                       String identity) {
        String id = Jl1Protocol.normalizeIdentity(identity);
        if (!id.isEmpty()) tlvs.add(tlv(type, id.getBytes(UTF8)));
    }

    private static byte[] tlv(int type, byte[] value) {
        if (value.length > 255) {
            throw new IllegalArgumentException("TLV too long");
        }
        byte[] raw = new byte[2 + value.length];
        raw[0] = (byte) type;
        raw[1] = (byte) value.length;
        System.arraycopy(value, 0, raw, 2, value.length);
        return raw;
    }

    private static byte[] u32Bytes(long value) {
        return new byte[]{(byte) (value >>> 24),
                (byte) (value >>> 16), (byte) (value >>> 8),
                (byte) value};
    }

    /**
     * Core + trailer as one payload. The caller sets
     * FLAG_EXT_TRAILER (and FLAG_RELAYED when relayed) on the
     * frame; for ENC the core is prefix+nonce+ciphertext+tag
     * and the trailer lands after the tag, outside the AAD.
     */
    public static byte[] append(byte[] core, Trailer t) {
        byte[] trailer = encode(t);
        byte[] body = core == null ? new byte[0] : core;
        byte[] out = new byte[body.length + trailer.length];
        System.arraycopy(body, 0, out, 0, body.length);
        System.arraycopy(trailer, 0, out, body.length,
                trailer.length);
        return out;
    }

    // ------------------------------------------------------------ dedup

    /** SHA-256 hex of the core payload (relay dedup hash). */
    public static String coreHash(byte[] core) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(core == null ? new byte[0] : core);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x",
                        b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            // SHA-256 is mandatory on Android and the JVM.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Relay-copy dedup key: src+dst+kind+msg_id+frag+hash(core).
     * A repeater preserves every field in this key, so the
     * direct copy and every relay copy share it; a different
     * message (other id or other core) never does.
     */
    public static String dedupKey(String src, String dst, int kind,
                                  int msgId, int fragIndex,
                                  int fragCount, byte[] core) {
        return Jl1Protocol.normalizeIdentity(src) + "|"
                + Jl1Protocol.normalizeIdentity(dst) + "|" + kind
                + "|" + msgId + "|" + fragIndex + "/" + fragCount
                + "|" + coreHash(core);
    }

    /** Dedup key straight from a decoded frame (core stripped). */
    public static String dedupKey(Jl1Protocol.Frame frame) {
        return dedupKey(frame.src, frame.dst, frame.type,
                frame.msgId, frame.fragIndex, frame.fragCount,
                core(frame.payload, frame.flags));
    }
}
