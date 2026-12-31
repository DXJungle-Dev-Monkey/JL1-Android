// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * JungleLink JL1 protocol layer: bit-compatible Java port of the framing
 * half of {@code site/js/junglelink-protocol.mjs}, plus a deliberately
 * simple session/ARQ layer for a chat app.
 *
 * <p>Pure Java 8, no Android imports, no side effects: the host feeds
 * decoded frame bytes to {@link Session#receive(byte[], Double)} and
 * transmits the frame bytes the session emits through
 * {@link Session.Transmit}. Received text is data only; nothing here
 * executes it or authenticates a station. A callsign/username in a frame
 * is a claim, never proof of identity.
 *
 * <p>Deliberate differences from the JS {@code JungleLinkSession}
 * (framing itself is byte-identical):
 * <ul>
 *   <li>Directed chat needs no CONNECT handshake: {@code sendChat} sends
 *       immediately with ACK_REQUESTED and selective-repeat retries via
 *       {@code tick()} (attempt budget set by the host, default
 *       3 attempts total incl. the first send — v0.2.16; the JS
 *       session retries 8 times — 9 s base timeout, same backoff
 *       as JS). Session id is always 0 on frames we originate.</li>
 *   <li>Every received chat message is reported through
 *       {@code Events.onChat} with its destination, including directed
 *       messages addressed to other stations (overheard traffic is
 *       visible, like on the Monkey Talkie). Auto-ACK is sent only for
 *       directed messages addressed to this station, never for broadcast
 *       or for other stations' traffic.</li>
 *   <li>"Addressed to me" also matches the bare callsign when my
 *       station identity carries an APRS SSID (e.g. my identity is
 *       {@code PD1XYZ-7}, the handheld, and a legacy frame is
 *       addressed to {@code PD1XYZ}), and the {@code @username}
 *       part never has to match. A frame addressed to a different
 *       SSID of my callsign ({@code PD1XYZ-9}, or {@code PD1XYZ-7}
 *       while I am the bare home station) is another station of
 *       the same operator: overheard, never ACKed by me. The same
 *       bare-call relaxation applies to matching an incoming ACK's
 *       source against the destination we sent to (sent to
 *       {@code PD1XYZ}, ACK from {@code PD1XYZ-7} counts).</li>
 *   <li>An incoming CONNECT addressed to me is answered with CONNECT_ACK
 *       (JS parity, so a web Studio station can connect to the app), but
 *       no session state is kept and chat works with or without it.
 *       PING addressed to me is answered with PONG; an incoming PONG is
 *       surfaced through {@code onHeard} only.</li>
 * </ul>
 */
public final class Jl1Protocol {

    public static final int VERSION = 1;
    public static final int MAX_IDENTITY = 32;
    public static final int MAX_FRAGMENT_DATA = 180;
    public static final int MAX_MESSAGE_BYTES = 4096;
    public static final int MAX_FRAGMENTS = 24;
    public static final int WINDOW = 4;
    /** JS-parity retry ceiling; the session budget is host-set. */
    public static final int MAX_RETRIES = 8;

    // Frame types (low nibble of byte 2).
    public static final int TYPE_HELLO = 0x1;
    public static final int TYPE_CONNECT = 0x2;
    public static final int TYPE_CONNECT_ACK = 0x3;
    public static final int TYPE_CHAT = 0x4;
    public static final int TYPE_CQ = 0x5;
    public static final int TYPE_ACK = 0x6;
    public static final int TYPE_BYE = 0x7;
    public static final int TYPE_PING = 0x8;
    public static final int TYPE_PONG = 0x9;
    // Reserved for a future, separately reviewed JungleBBS adapter. Never
    // sent here and ignored on receive (observed via onHeard only).
    public static final int TYPE_BBS_REQUEST_RESERVED = 0xb;
    public static final int TYPE_BBS_RESPONSE_RESERVED = 0xc;
    public static final int TYPE_BBS_MAIL_RESERVED = 0xd;

    // Frame flags (byte 3).
    public static final int FLAG_ACK_REQUESTED = 0x01;
    public static final int FLAG_BROADCAST = 0x02;
    public static final int FLAG_RETRANSMISSION = 0x04;
    public static final int FLAG_MORE_FRAGMENTS = 0x08;
    /**
     * Payload words are ChaCha20-Poly1305 encrypted (v0.2.21,
     * see Jl1Crypto); CHAT/CQ only, header + readable
     * callsign/grid prefix stay in the clear.
     */
    public static final int FLAG_ENCRYPTED = 0x10;
    /**
     * This copy was relayed by a repeater/gateway (v0.2.25,
     * see Jl1Ext). The repeater preserves src/dst/kind/
     * session/msg_id/frag and the core payload; only this
     * flag and the ext-trailer change, so relay copies
     * dedupe against the direct copy.
     */
    public static final int FLAG_RELAYED = 0x20;
    /** Payload ends with an ext-trailer (Jl1Ext). */
    public static final int FLAG_EXT_TRAILER = 0x40;
    /** Reserved flag bit; ignored on receive, never sent. */
    public static final int FLAG_RESERVED = 0x80;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Jl1Protocol() {
    }

    public static String typeName(int type) {
        switch (type) {
            case TYPE_HELLO: return "HELLO";
            case TYPE_CONNECT: return "CONNECT";
            case TYPE_CONNECT_ACK: return "CONNECT_ACK";
            case TYPE_CHAT: return "CHAT";
            case TYPE_CQ: return "CQ";
            case TYPE_ACK: return "ACK";
            case TYPE_BYE: return "BYE";
            case TYPE_PING: return "PING";
            case TYPE_PONG: return "PONG";
            case TYPE_BBS_REQUEST_RESERVED: return "BBS_REQUEST_RESERVED";
            case TYPE_BBS_RESPONSE_RESERVED: return "BBS_RESPONSE_RESERVED";
            case TYPE_BBS_MAIL_RESERVED: return "BBS_MAIL_RESERVED";
            default: return "UNKNOWN_" + type;
        }
    }

    // ---------------------------------------------------------------- CRC32
    private static final int[] CRC_TABLE = new int[256];

    static {
        for (int n = 0; n < 256; n++) {
            int c = n;
            for (int k = 0; k < 8; k++) {
                c = (c & 1) != 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
            }
            CRC_TABLE[n] = c;
        }
    }

    /** CRC-32 (IEEE, same as JS/zlib), returned as an unsigned value. */
    public static long crc32(byte[] bytes) {
        return crc32(bytes, 0, bytes.length);
    }

    private static long crc32(byte[] bytes, int offset, int length) {
        int crc = 0xffffffff;
        for (int i = offset; i < offset + length; i++) {
            crc = CRC_TABLE[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8);
        }
        return (crc ^ 0xffffffff) & 0xffffffffL;
    }

    // ------------------------------------------------------------- identities
    // Identity wire form: "CALLSIGN[-SSID][@username]" (v0.2.25
    // SSID round, APRS convention adopted by DX Jungle —
    // dxjungle.nl): SSID 0..15 distinguishes stations of one
    // operator, -7 is the handheld (Monkey Talkie), SSID 0 is
    // the bare callsign and canonicalises away ("PD1XYZ-0" ->
    // "PD1XYZ", "PD1XYZ-07" -> "PD1XYZ-7"). Broadcast is "*",
    // group addresses start with "@" (for example "@JUNGLE").
    // CALL and CALL-7 are separate stations/chats; they are the
    // same operator only for echo/RP/text-dedupe matching and
    // for the bare-call addressing relaxation (addressedTo).
    private static final Pattern IDENTITY_PATTERN = Pattern.compile(
            "^([A-Z0-9/]{2,16})(?:-([0-9]{1,2}))?"
                    + "(@[A-Z0-9_.-]{1,20})?$");
    private static final Pattern GROUP_PATTERN =
            Pattern.compile("^@[A-Z0-9_.-]{1,20}$");

    /**
     * Normalize an identity (trim + uppercase, SSID
     * canonicalised: -0 dropped, leading zero dropped), or
     * return "" when invalid — including an SSID above 15.
     * Extends the JS {@code normalizeIdentity} with the
     * optional APRS SSID; bare identities normalize exactly
     * as before.
     */
    public static String normalizeIdentity(String value) {
        String text = (value == null ? "" : value).trim()
                .toUpperCase(Locale.ROOT);
        if (text.equals("*")) return "*";
        if (GROUP_PATTERN.matcher(text).matches()) {
            return text.length() <= MAX_IDENTITY ? text : "";
        }
        java.util.regex.Matcher m =
                IDENTITY_PATTERN.matcher(text);
        if (!m.matches()) return "";
        StringBuilder out = new StringBuilder(m.group(1));
        if (m.group(2) != null) {
            int ssid = Integer.parseInt(m.group(2));
            if (ssid > 15) return "";
            if (ssid > 0) out.append('-').append(ssid);
        }
        if (m.group(3) != null) out.append(m.group(3));
        String normalized = out.toString();
        return normalized.length() <= MAX_IDENTITY
                ? normalized : "";
    }

    /**
     * Station identity without the @username part, SSID kept:
     * "PD1XYZ-7@name" -> "PD1XYZ-7", "PD1XYZ-0" -> "PD1XYZ".
     * "" for broadcast/group/invalid.
     */
    public static String identityCallsign(String identity) {
        String text = normalizeIdentity(identity);
        if (text.length() == 0 || text.equals("*")
                || text.startsWith("@")) return "";
        int at = text.indexOf('@');
        return at >= 0 ? text.substring(0, at) : text;
    }

    /**
     * Bare callsign of an identity, SSID and @username
     * stripped: "PD1XYZ-7@name" -> "PD1XYZ". This is the
     * operator, not the station. "" for broadcast/group/
     * invalid.
     */
    public static String baseCallsign(String identity) {
        String station = identityCallsign(identity);
        int dash = station.lastIndexOf('-');
        return dash > 0 ? station.substring(0, dash) : station;
    }

    /**
     * APRS SSID of an identity: 0 for the bare callsign (and
     * for an explicit -0), 1..15 for CALL-SSID, -1 for
     * broadcast/group/invalid.
     */
    public static int ssidOf(String identity) {
        String station = identityCallsign(identity);
        if (station.isEmpty()) return -1;
        int dash = station.lastIndexOf('-');
        if (dash <= 0) return 0;
        try {
            return Integer.parseInt(station.substring(dash + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** True when both identities are the same station
     *  (CALL-SSID equal, @username ignored): PD1XYZ and
     *  PD1XYZ-7 are NOT the same station. */
    public static boolean sameStation(String a, String b) {
        String station = identityCallsign(a);
        return !station.isEmpty()
                && station.equals(identityCallsign(b));
    }

    /** True when both identities belong to the same operator
     *  (bare callsign equal, any SSID): PD1XYZ and PD1XYZ-7
     *  are the same operator. For echo/RP/text-dedupe
     *  matching only — never for station/chat identity. */
    public static boolean sameOperator(String a, String b) {
        String base = baseCallsign(a);
        return !base.isEmpty() && base.equals(baseCallsign(b));
    }

    /**
     * True when a directed frame addressed to {@code dst} is
     * for station {@code me}: exact station match, or dst is
     * the bare callsign of my operator (legacy senders address
     * PD1XYZ while the handheld is PD1XYZ-7). A dst with a
     * different SSID than mine is another station of the same
     * operator and is NOT for me — the home station must not
     * ACK traffic for the handheld or vice versa.
     * @username parts never have to match.
     */
    public static boolean addressedTo(String dst, String me) {
        if (sameStation(dst, me)) return true;
        return ssidOf(dst) == 0 && sameOperator(dst, me);
    }

    /**
     * Symmetric bare-call-tolerant identity match, for ACK
     * sources and gateway replies: exact station, or either
     * side is the bare callsign of the same operator (sent to
     * PD1XYZ, ACK from PD1XYZ-7; sent to PD1XYZ-7, legacy ACK
     * from PD1XYZ). Two different non-zero SSIDs never match.
     */
    public static boolean identityMatches(String a, String b) {
        if (sameStation(a, b)) return true;
        if (!sameOperator(a, b)) return false;
        return ssidOf(a) == 0 || ssidOf(b) == 0;
    }

    public static String identityUsername(String identity) {
        String text = normalizeIdentity(identity);
        int at = text.indexOf('@');
        return at > 0 ? text.substring(at + 1) : "";
    }

    /**
     * Truncate to at most {@code maxChars} UTF-16 chars without
     * splitting a surrogate pair: when the cut would land between
     * the halves of an emoji (or any astral character), the whole
     * character is dropped instead of leaving a lone surrogate
     * that later UTF-8 encoding would mangle into '?'. Emoji and
     * accented text are first-class JL1 text (v0.2.20); every
     * character cap on user text goes through here.
     */
    public static String truncateToChars(String text, int maxChars) {
        String s = text == null ? "" : text;
        if (maxChars <= 0) return "";
        if (s.length() <= maxChars) return s;
        int end = maxChars;
        if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return s.substring(0, end);
    }

    public static boolean isBroadcastIdentity(String identity) {
        String text = normalizeIdentity(identity);
        return text.equals("*") || text.startsWith("@");
    }

    // ---------------------------------------------------------------- framing
    // Frame layout (all multi-byte integers big-endian):
    //   0..1   magic "JL"
    //   2      version (high nibble) | type (low nibble)
    //   3      flags
    //   4..5   session id (0 = no session: CQ/broadcast/hello)
    //   6..7   message id (per sender, wraps; 0 for control frames)
    //   8      fragment index (0-based)
    //   9      fragment count (1..24)
    //   10     source identity length, then source identity bytes (UTF-8)
    //   ..     destination identity length, then destination identity bytes
    //   ..     payload length (u16), then payload bytes
    //   last 4 CRC32 over every preceding byte

    /** One JL1 frame. Field defaults mirror the JS encodeFrame defaults. */
    public static class Frame {
        public int version = VERSION;
        public int type;
        public int flags;
        public int sessionId;
        public int msgId;
        public int fragIndex;
        public int fragCount = 1;
        public String src;
        /** Destination identity; null/empty encodes as broadcast "*". */
        public String dst;
        public byte[] payload;

        public Frame() {
        }

        public Frame(int type, String src, String dst, byte[] payload) {
            this.type = type;
            this.src = src;
            this.dst = dst;
            this.payload = payload;
        }

        public String typeName() {
            return Jl1Protocol.typeName(type);
        }

        /** Parsed ext-trailer (Jl1Ext), or null when absent/invalid. */
        public Jl1Ext.Trailer ext() {
            return Jl1Ext.parse(payload, flags);
        }

        /**
         * Core payload: a valid ext-trailer stripped, anything
         * else unchanged. For ENC the trailer sits after
         * ciphertext+tag and this strip happens before
         * decryption; the trailer is never part of the AAD.
         * {@link #payload} itself stays the full wire payload
         * so BBS/gateway forwarding keeps the trailer intact.
         */
        public byte[] corePayload() {
            return Jl1Ext.core(payload, flags);
        }

        /** True when this copy came through a relay. */
        public boolean relayed() {
            if ((flags & FLAG_RELAYED) != 0) return true;
            Jl1Ext.Trailer ext = ext();
            return ext != null && ext.relayed();
        }
    }

    public static byte[] encodeFrame(Frame frame) {
        String src = normalizeIdentity(frame.src);
        String dst = normalizeIdentity(
                frame.dst == null || frame.dst.length() == 0 ? "*" : frame.dst);
        if (src.length() == 0 || src.equals("*") || src.startsWith("@")) {
            throw new IllegalArgumentException("Invalid source identity.");
        }
        if (dst.length() == 0) {
            throw new IllegalArgumentException("Invalid destination identity.");
        }
        byte[] payload = frame.payload == null ? new byte[0] : frame.payload;
        if (payload.length > MAX_FRAGMENT_DATA && frame.type == TYPE_CHAT) {
            throw new IllegalArgumentException(
                    "Chat fragment payload too large; fragment the message first.");
        }
        if (payload.length > 512) {
            throw new IllegalArgumentException("Frame payload too large.");
        }
        int fragCount = frame.fragCount;
        int fragIndex = frame.fragIndex;
        if (fragCount < 1 || fragCount > MAX_FRAGMENTS
                || fragIndex < 0 || fragIndex >= fragCount) {
            throw new IllegalArgumentException("Invalid fragment index/count.");
        }
        byte[] srcBytes = src.getBytes(UTF8);
        byte[] dstBytes = dst.getBytes(UTF8);
        int head = 12 + srcBytes.length + dstBytes.length;
        byte[] out = new byte[head + 2 + payload.length + 4];
        out[0] = 0x4a; // 'J'
        out[1] = 0x4c; // 'L'
        out[2] = (byte) (((VERSION & 0x0f) << 4) | (frame.type & 0x0f));
        out[3] = (byte) frame.flags;
        putU16(out, 4, frame.sessionId);
        putU16(out, 6, frame.msgId);
        out[8] = (byte) fragIndex;
        out[9] = (byte) fragCount;
        out[10] = (byte) srcBytes.length;
        System.arraycopy(srcBytes, 0, out, 11, srcBytes.length);
        int pos = 11 + srcBytes.length;
        out[pos] = (byte) dstBytes.length;
        System.arraycopy(dstBytes, 0, out, pos + 1, dstBytes.length);
        pos += 1 + dstBytes.length;
        putU16(out, pos, payload.length);
        pos += 2;
        System.arraycopy(payload, 0, out, pos, payload.length);
        pos += payload.length;
        long crc = crc32(out, 0, pos);
        out[pos] = (byte) (crc >>> 24);
        out[pos + 1] = (byte) (crc >>> 16);
        out[pos + 2] = (byte) (crc >>> 8);
        out[pos + 3] = (byte) crc;
        return out;
    }

    /** Decode one frame, or return null when invalid (same checks as JS). */
    public static Frame decodeFrame(byte[] bytes) {
        if (bytes == null || bytes.length < 20) return null;
        if ((bytes[0] & 0xff) != 0x4a || (bytes[1] & 0xff) != 0x4c) return null;
        int version = (bytes[2] & 0xff) >> 4;
        int type = bytes[2] & 0x0f;
        if (version != VERSION) return null;
        long storedCrc = getU32(bytes, bytes.length - 4);
        if (crc32(bytes, 0, bytes.length - 4) != storedCrc) return null;
        int srcLen = bytes[10] & 0xff;
        if (srcLen < 2 || srcLen > MAX_IDENTITY) return null;
        int pos = 11 + srcLen;
        if (pos >= bytes.length - 4) return null;
        int dstLen = bytes[pos] & 0xff;
        if (dstLen < 1 || dstLen > MAX_IDENTITY) return null;
        pos += 1 + dstLen;
        if (pos + 2 > bytes.length - 4) return null;
        int payloadLen = getU16(bytes, pos);
        pos += 2;
        if (pos + payloadLen != bytes.length - 4) return null;
        String src = normalizeIdentity(new String(bytes, 11, srcLen, UTF8));
        String dst = normalizeIdentity(new String(bytes, 12 + srcLen, dstLen, UTF8));
        if (src.length() == 0 || dst.length() == 0) return null;
        int fragIndex = bytes[8] & 0xff;
        int fragCount = bytes[9] & 0xff;
        if (fragCount < 1 || fragCount > MAX_FRAGMENTS || fragIndex >= fragCount) {
            return null;
        }
        Frame frame = new Frame();
        frame.version = version;
        frame.type = type;
        frame.flags = bytes[3] & 0xff;
        frame.sessionId = getU16(bytes, 4);
        frame.msgId = getU16(bytes, 6);
        frame.fragIndex = fragIndex;
        frame.fragCount = fragCount;
        frame.src = src;
        frame.dst = dst;
        frame.payload = new byte[payloadLen];
        System.arraycopy(bytes, pos, frame.payload, 0, payloadLen);
        return frame;
    }

    private static void putU16(byte[] out, int pos, int value) {
        out[pos] = (byte) ((value >> 8) & 0xff);
        out[pos + 1] = (byte) (value & 0xff);
    }

    private static int getU16(byte[] bytes, int pos) {
        return ((bytes[pos] & 0xff) << 8) | (bytes[pos + 1] & 0xff);
    }

    private static long getU32(byte[] bytes, int pos) {
        return ((bytes[pos] & 0xffL) << 24) | ((bytes[pos + 1] & 0xffL) << 16)
                | ((bytes[pos + 2] & 0xffL) << 8) | (bytes[pos + 3] & 0xffL);
    }

    public static byte[][] fragmentMessage(byte[] bytes) {
        return fragmentMessage(bytes, MAX_FRAGMENT_DATA);
    }

    public static byte[][] fragmentMessage(byte[] bytes, int maxData) {
        if (bytes.length > MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException(
                    "Message too large (max " + MAX_MESSAGE_BYTES + " bytes).");
        }
        if (bytes.length == 0) return new byte[][]{new byte[0]};
        List<byte[]> fragments = new ArrayList<byte[]>();
        for (int i = 0; i < bytes.length; i += maxData) {
            int len = Math.min(maxData, bytes.length - i);
            byte[] fragment = new byte[len];
            System.arraycopy(bytes, i, fragment, 0, len);
            fragments.add(fragment);
        }
        if (fragments.size() > MAX_FRAGMENTS) {
            throw new IllegalArgumentException("Too many fragments.");
        }
        return fragments.toArray(new byte[fragments.size()][]);
    }

    // ACK payload: acked msgId u16 | received-fragment bitmap u32 |
    // receiver SNR estimate i8 (dB, -128 = unknown) | suggested speed u8
    // (0 robust, 1 normal, 2 fast, 255 = no suggestion).
    public static class AckPayload {
        public int msgId;
        /** Received-fragment bitmap; bit i = fragment i received. */
        public int bitmap;
        /** Receiver-reported SNR in dB, or null when unknown. */
        public Double snrDb;
        public int suggestedSpeed = 255;
    }

    public static byte[] encodeAckPayload(int msgId, int bitmap, Double snrDb,
                                          int suggestedSpeed) {
        byte[] out = new byte[8];
        putU16(out, 0, msgId);
        out[2] = (byte) (bitmap >>> 24);
        out[3] = (byte) (bitmap >>> 16);
        out[4] = (byte) (bitmap >>> 8);
        out[5] = (byte) bitmap;
        if (snrDb == null || snrDb.isNaN() || snrDb.isInfinite()) {
            out[6] = (byte) 0x80;
        } else {
            long rounded = Math.round(snrDb.doubleValue());
            long clamped = Math.max(-127, Math.min(127, rounded));
            out[6] = (byte) (clamped & 0xff);
        }
        out[7] = (byte) suggestedSpeed;
        return out;
    }

    public static AckPayload decodeAckPayload(byte[] payload) {
        if (payload == null || payload.length < 8) return null;
        AckPayload ack = new AckPayload();
        ack.msgId = getU16(payload, 0);
        ack.bitmap = (int) getU32(payload, 2);
        ack.snrDb = (payload[6] & 0xff) == 0x80
                ? null : Double.valueOf(payload[6]); // signed byte, as JS
        ack.suggestedSpeed = payload[7] & 0xff;
        return ack;
    }

    // HELLO/CONNECT payload: grid (4 or 6 chars, space padded) |
    // capability speed bitmap u8 (bit0 robust, bit1 normal, bit2 fast) |
    // max fragment data u16 | free text (station info, bounded).
    public static class HelloPayload {
        public String grid = "";
        public int speeds = 0x07;
        public int maxFragment = MAX_FRAGMENT_DATA;
        public String info = "";
    }

    public static byte[] encodeHelloPayload(String grid, int speeds,
                                            int maxFragment, String info) {
        String gridText = (grid == null ? "" : grid).toUpperCase(Locale.ROOT);
        StringBuilder padded = new StringBuilder(gridText);
        while (padded.length() < 6) padded.append(' ');
        byte[] gridBytes = truncateToChars(padded.toString(), 6)
                .getBytes(UTF8);
        String infoText = truncateToChars(info, 60);
        byte[] infoBytes = infoText.getBytes(UTF8);
        byte[] out = new byte[6 + 1 + 2 + infoBytes.length];
        // Grid is ASCII in practice; a non-ASCII grid is truncated to the
        // 6-byte field here (the JS would produce a longer field), backing
        // off so a multi-byte UTF-8 sequence is never split in half.
        int gridTake = Math.min(6, gridBytes.length);
        while (gridTake > 0 && gridTake < gridBytes.length
                && (gridBytes[gridTake] & 0xc0) == 0x80) {
            gridTake--;
        }
        System.arraycopy(gridBytes, 0, out, 0, gridTake);
        out[6] = (byte) (speeds & 0x07);
        putU16(out, 7, maxFragment);
        System.arraycopy(infoBytes, 0, out, 9, infoBytes.length);
        return out;
    }

    public static byte[] encodeHelloPayload(String grid, String info) {
        return encodeHelloPayload(grid, 0x07, MAX_FRAGMENT_DATA, info);
    }

    public static HelloPayload decodeHelloPayload(byte[] payload) {
        if (payload == null || payload.length < 9) return null;
        HelloPayload hello = new HelloPayload();
        hello.grid = new String(payload, 0, 6, UTF8).trim();
        hello.speeds = payload[6] & 0x07;
        hello.maxFragment = getU16(payload, 7);
        hello.info = new String(payload, 9, payload.length - 9, UTF8);
        return hello;
    }

    /** Suggested speed for a reported SNR; 255 = no suggestion. */
    public static int suggestSpeed(Double snrDb) {
        if (snrDb == null || snrDb.isNaN() || snrDb.isInfinite()) return 255;
        return suggestSpeed(snrDb.doubleValue());
    }

    /** Suggested speed for a reported SNR (JS suggestSpeedForSnr scale). */
    public static int suggestSpeed(double snrDb) {
        if (Double.isNaN(snrDb) || Double.isInfinite(snrDb)) return 255;
        if (snrDb >= 11) return 2; // fast 16-QAM (reported-SNR scale)
        if (snrDb >= 6) return 1;  // normal QPSK (reported-SNR scale)
        return 0;                  // robust BPSK
    }

    // ------------------------------------------------------- session + ARQ
    /**
     * One local station: directed chat with selective-repeat ARQ (no
     * CONNECT needed), broadcast/group chat fire-and-forget, HELLO/CQ/
     * PING, auto-ACK for directed traffic addressed to this station, and
     * reassembly/dedupe of incoming chat. All received chat is reported,
     * including directed messages to other stations; those are never
     * ACKed.
     *
     * <p>The host must call {@link #tick()} periodically (for example
     * every 250 ms) so retransmission timers run. Nothing is transmitted
     * without an explicit host call ({@code sendChat/hello/cq/ping}),
     * except ACKs for directed traffic addressed to this station, PONG
     * replies to PINGs addressed to this station, and CONNECT_ACK for an
     * incoming CONNECT addressed to this station.
     *
     * <p>Not thread-safe; call from one thread (or synchronize externally).
     */
    public static class Session {

        /** Called for every frame the session wants transmitted. */
        public interface Transmit {
            void send(byte[] frame, int type, String dst, int msgId);
        }

        /** Session events. All methods are called on the caller's thread. */
        public interface Events {
            /**
             * A complete chat message was received and reassembled.
             * {@code broadcast} is true for "*" and "@group" destinations;
             * directed messages to other stations are reported too, with
             * {@code dst} set to that station (and are not ACKed).
             */
            void onChat(String from, String dst, boolean broadcast, String text,
                        int msgId, Double snrDb);

            /**
             * An ACK addressed to me was received. {@code snrDb} is the
             * receiver-reported SNR from the ACK payload, or null.
             */
            void onAck(String from, int msgId, int bitmap, Double snrDb);

            /**
             * ACK with both SNR directions (v0.2.50-test):
             * {@code txSnrDb} is the receiver-reported SNR
             * from the ACK payload (how well the peer heard
             * us), {@code rxSnrDb} the modem SNR of the ACK
             * frame itself (how well we hear the peer).
             * {@code relayed} marks a relay copy, whose SNR
             * values are not direct-path readings. Default
             * forwards to onAck so existing hosts keep
             * working unchanged.
             */
            default void onAckEx(String from, int msgId,
                                 int bitmap, Double txSnrDb,
                                 Double rxSnrDb,
                                 boolean relayed) {
                onAck(from, msgId, bitmap, txSnrDb);
            }

            /**
             * Outbound message finished: {@code ok && confirmed} = ACKed
             * by the peer; {@code ok && broadcast && !confirmed} = sent
             * fire-and-forget; {@code !ok} = retries exhausted.
             */
            void onDelivery(int msgId, boolean ok, boolean confirmed,
                            boolean broadcast);

            /** Any frame from {@code identity} was heard (also PONGs). */
            void onHeard(String identity, Double snrDb, String grid);

            /**
             * A PONG addressed to this station was received
             * (v0.2.37 station ping). Default ignores it so
             * existing hosts keep working; PONGs to other
             * stations are only observed via onHeard.
             */
            default void onPong(String from, Double snrDb) {
            }

            void onCq(String from, String text, Double snrDb);

            /**
             * Chat with encryption state (v0.2.21). {@code text}
             * is prefix+words when decrypted, or
             * Jl1Crypto.PLACEHOLDER when encrypted but not
             * readable here (no/wrong key); {@code prefix} is
             * the readable callsign/grid prefix ("" for plain).
             * Default forwards to onChat so existing hosts keep
             * working unchanged.
             */
            default void onChatEx(String from, String dst,
                                  boolean broadcast, String text,
                                  int msgId, Double snrDb,
                                  boolean encrypted,
                                  boolean decrypted, String prefix) {
                onChat(from, dst, broadcast, text, msgId, snrDb);
            }

            /** CQ with encryption state; see onChatEx. */
            default void onCqEx(String from, String text,
                                Double snrDb, boolean encrypted,
                                boolean decrypted, String prefix) {
                onCq(from, text, snrDb);
            }

            void onHello(String from, String grid, String info);

            /**
             * Chat with relay info (v0.2.25): {@code relay} is
             * the ext-trailer of the (first) copy heard, or
             * null for a direct copy. Default forwards to
             * onChatEx so existing hosts keep working.
             */
            default void onChatRelay(String from, String dst,
                                     boolean broadcast,
                                     String text, int msgId,
                                     Double snrDb,
                                     boolean encrypted,
                                     boolean decrypted,
                                     String prefix,
                                     Jl1Ext.Trailer relay) {
                onChatEx(from, dst, broadcast, text, msgId,
                        snrDb, encrypted, decrypted, prefix);
            }

            /** CQ with relay info; see onChatRelay. */
            default void onCqRelay(String from, String text,
                                   Double snrDb,
                                   boolean encrypted,
                                   boolean decrypted,
                                   String prefix,
                                   Jl1Ext.Trailer relay) {
                onCqEx(from, text, snrDb, encrypted, decrypted,
                        prefix);
            }

            /**
             * A relay copy of a message already shown (or of
             * our own sent message) was heard: no new bubble,
             * no unread, no sound — the host marks the existing
             * bubble ↻ with the relay details. Fired once per
             * relay copy (per last-relay/hop), not per fragment.
             */
            default void onRepeat(String from, String dst,
                                  int kind, int msgId,
                                  Jl1Ext.Trailer relay,
                                  Double snrDb) {
            }
        }

        /** Injectable clock (milliseconds), mainly for tests. */
        public interface Clock {
            long nowMs();
        }

        private static class Outbound {
            int msgId;
            String dst;
            byte[][] fragments;
            boolean broadcast;
            boolean encrypted;
            final boolean[] acked;
            final boolean[] sent;
            final long[] sentAt;
            final int[] retries;

            Outbound(int fragmentCount) {
                acked = new boolean[fragmentCount];
                sent = new boolean[fragmentCount];
                sentAt = new long[fragmentCount];
                retries = new int[fragmentCount];
            }
        }

        private static class Inbound {
            String src;
            String dst;
            int fragCount;
            boolean broadcast;
            boolean encrypted;
            /** Ext-trailer of a relayed copy, when heard. */
            Jl1Ext.Trailer relay;
            final Map<Integer, byte[]> fragments = new HashMap<Integer, byte[]>();
            long updatedAt;
        }

        private static class Heard {
            String grid = "";
            Double snrDb;
            long lastAt;
        }

        private String identity;
        private final Transmit transmit;
        private final Events events;
        private Clock clock;
        private long ackTimeoutMs = 9000;
        /** Attempts per directed message, first send included. */
        private int maxAttempts = AckRetry.DEFAULT_ATTEMPTS;
        /** Derived encryption key (Jl1Crypto), null = none set. */
        private byte[] encryptionKey;
        private int nextMsgId;
        private final Map<Integer, Outbound> outbound =
                new LinkedHashMap<Integer, Outbound>();
        private final Map<String, Inbound> inbound =
                new LinkedHashMap<String, Inbound>();
        private final Map<String, Long> completed = new HashMap<String, Long>();
        /** Relay copies already reported via onRepeat (dedupe). */
        private final Map<String, Long> repeatNotified =
                new HashMap<String, Long>();
        private final Map<String, Heard> heard = new LinkedHashMap<String, Heard>();

        // Counters, mirroring the JS session stats.
        public int txFrames;
        public int rxFrames;
        public int retransmissions;
        public int delivered;
        public int failed;

        public Session(String identity, Transmit transmit, Events events) {
            String normalized = normalizeIdentity(identity);
            if (normalized.length() == 0 || isBroadcastIdentity(normalized)) {
                throw new IllegalArgumentException("Invalid local identity.");
            }
            this.identity = normalized;
            this.transmit = transmit;
            this.events = events;
            this.clock = new Clock() {
                @Override
                public long nowMs() {
                    return System.currentTimeMillis();
                }
            };
            this.nextMsgId = 1 + new Random().nextInt(0x7000);
        }

        public String getIdentity() {
            return identity;
        }

        public void setIdentity(String identity) {
            String next = normalizeIdentity(identity);
            if (next.length() == 0 || isBroadcastIdentity(next)) {
                throw new IllegalArgumentException("Invalid local identity.");
            }
            this.identity = next;
        }

        /** Override the clock (tests); null restores the system clock. */
        public void setClock(Clock clock) {
            this.clock = clock != null ? clock : new Clock() {
                @Override
                public long nowMs() {
                    return System.currentTimeMillis();
                }
            };
        }

        /** Base ACK timeout in ms (default 9000, as JS). */
        public void setAckTimeoutMs(long ackTimeoutMs) {
            this.ackTimeoutMs = ackTimeoutMs;
        }

        /**
         * Attempt budget for directed messages (v0.2.16):
         * total transmissions including the first, clamped
         * to 1..5, default 3. Applies to messages sent after
         * the change and to the remaining retries of messages
         * already in flight (lowering it can give up sooner,
         * never resurrects a finished message).
         */
        public void setMaxAttempts(int attempts) {
            this.maxAttempts = AckRetry.clampAttempts(attempts);
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        /**
         * Set/clear the derived payload-encryption key
         * (Jl1Crypto.deriveKey). Incoming FLAG_ENCRYPTED
         * CHAT/CQ is decrypted whenever a key is set; outgoing
         * encryption is explicit per send (sendChatEncrypted /
         * cqEncrypted) so the host's toggle decides. The key
         * is copied; the caller may wipe its array.
         */
        public void setEncryptionKey(byte[] key) {
            encryptionKey = key == null ? null : key.clone();
        }

        public boolean hasEncryptionKey() {
            return encryptionKey != null;
        }

        /** Live attempt progress of one outbound message. */
        public static final class Progress {
            /** Attempt in progress, 1-based (first send = 1). */
            public int attempt;
            public int maxAttempts;
            /** When the next attempt is due; 0 on the last one. */
            public long nextAttemptAtMs;
            /** ACK deadline of the current attempt. */
            public long deadlineMs;
        }

        /**
         * Progress for the bubble's "attempt x/N · next try
         * in …" line, or null when the message is unknown /
         * finished (ACKed, gave up, broadcast). Attempt is
         * the most-retried unacked fragment + 1; the deadline
         * is the earliest unacked fragment's ACK timeout.
         */
        public Progress progress(int msgId) {
            Outbound msg = outbound.get(Integer.valueOf(msgId));
            if (msg == null || msg.broadcast) return null;
            Progress progress = new Progress();
            progress.maxAttempts = maxAttempts;
            int attempt = 1;
            long deadline = 0;
            for (int index = 0; index < msg.fragments.length; index++) {
                if (msg.acked[index] || !msg.sent[index]) continue;
                attempt = Math.max(attempt, msg.retries[index] + 1);
                double timeout = ackTimeoutMs
                        * Math.min(4, 1 + msg.retries[index] * 0.5);
                long fragmentDeadline = msg.sentAt[index]
                        + (long) timeout;
                if (deadline == 0 || fragmentDeadline < deadline) {
                    deadline = fragmentDeadline;
                }
            }
            progress.attempt = Math.min(maxAttempts, attempt);
            progress.deadlineMs = deadline;
            progress.nextAttemptAtMs = progress.attempt < maxAttempts
                    ? deadline : 0;
            return progress;
        }

        private long now() {
            return clock.nowMs();
        }

        private byte[] sendFrame(Frame frame) {
            frame.src = identity;
            byte[] bytes = encodeFrame(frame);
            txFrames++;
            if (transmit != null) {
                transmit.send(bytes, frame.type, frame.dst, frame.msgId);
            }
            return bytes;
        }

        /** Broadcast a HELLO with station info and Maidenhead grid. */
        public void hello(String info, String grid) {
            Frame frame = new Frame(TYPE_HELLO, identity, "*",
                    encodeHelloPayload(grid, info));
            frame.flags = FLAG_BROADCAST;
            sendFrame(frame);
        }

        /**
         * Broadcast a CQ (text truncated to 240 chars, as JS,
         * surrogate-safe so an emoji at the cut is dropped whole
         * rather than split).
         */
        public void cq(String text) {
            String body = truncateToChars(text, 240);
            Frame frame = new Frame(TYPE_CQ, identity, "*", body.getBytes(UTF8));
            frame.flags = FLAG_BROADCAST;
            sendFrame(frame);
        }

        /**
         * Broadcast an encrypted CQ (v0.2.21): readable prefix
         * (e.g. "CQ PD1XYZ JO22NC ") + encrypted words (may be
         * empty). Gets a real message id (plain CQ keeps 0) so
         * the AAD binds this exact frame. Single fragment,
         * payload at most Jl1Crypto.MAX_PAYLOAD; too-long
         * words throw with a friendly message, never truncate.
         */
        public int cqEncrypted(String prefix, String words) {
            if (encryptionKey == null) {
                throw new IllegalStateException(
                        "No encryption key set.");
            }
            int msgId = nextMsgId;
            nextMsgId = (nextMsgId + 1) & 0xffff;
            if (nextMsgId == 0) nextMsgId = 1;
            byte[] payload = Jl1Crypto.encryptPayload(encryptionKey,
                    prefix, words, identity, "*", msgId, TYPE_CQ);
            Frame frame = new Frame(TYPE_CQ, identity, "*", payload);
            frame.flags = FLAG_BROADCAST | FLAG_ENCRYPTED;
            frame.msgId = msgId;
            sendFrame(frame);
            return msgId;
        }

        /** Ping a station; a PING addressed to me is answered with PONG. */
        public void ping(String dst) {
            String target = normalizeIdentity(dst);
            if (target.length() == 0 || isBroadcastIdentity(target)) {
                throw new IllegalArgumentException("Ping needs a station identity.");
            }
            sendFrame(new Frame(TYPE_PING, identity, target, new byte[0]));
        }

        /**
         * Queue a chat message and transmit the first window immediately.
         * Directed messages (dst = station identity) use selective-repeat
         * ARQ with ACK_REQUESTED and retries from {@link #tick()} - no
         * CONNECT handshake. Broadcast/group messages (dst = "*" or
         * "@group") are sent once per fragment, unacked, and reported as
         * sent (not delivered) through {@code onDelivery}.
         *
         * @return the message id (also used in onAck/onDelivery)
         */
        public int sendChat(String text, String dst) {
            String target = normalizeIdentity(dst);
            if (target.length() == 0) {
                throw new IllegalArgumentException("No destination station.");
            }
            byte[] bytes = (text == null ? "" : text).getBytes(UTF8);
            if (bytes.length == 0) {
                throw new IllegalArgumentException("Empty message.");
            }
            byte[][] fragments = fragmentMessage(bytes);
            int msgId = nextMsgId;
            nextMsgId = (nextMsgId + 1) & 0xffff;
            if (nextMsgId == 0) nextMsgId = 1;
            Outbound msg = new Outbound(fragments.length);
            msg.msgId = msgId;
            msg.dst = target;
            msg.fragments = fragments;
            msg.broadcast = isBroadcastIdentity(target);
            outbound.put(Integer.valueOf(msgId), msg);
            pump(msg);
            return msgId;
        }

        /**
         * Queue an encrypted chat message (v0.2.21): readable
         * prefix (callsign/grid) + encrypted user words, one
         * fragment of at most Jl1Crypto.MAX_PAYLOAD payload
         * bytes (firmware parity; encrypted messages are not
         * fragmented). Directed messages ACK/retry exactly like
         * plain chat and every retry reuses the identical
         * payload bytes (same nonce/ciphertext). Too-long words
         * throw IllegalArgumentException with a friendly
         * message; nothing is truncated or sent.
         *
         * @return the message id (also used in onAck/onDelivery)
         */
        public int sendChatEncrypted(String prefix, String words,
                                     String dst) {
            if (encryptionKey == null) {
                throw new IllegalStateException(
                        "No encryption key set.");
            }
            String target = normalizeIdentity(dst);
            if (target.length() == 0) {
                throw new IllegalArgumentException(
                        "No destination station.");
            }
            int msgId = nextMsgId;
            nextMsgId = (nextMsgId + 1) & 0xffff;
            if (nextMsgId == 0) nextMsgId = 1;
            byte[] payload = Jl1Crypto.encryptPayload(encryptionKey,
                    prefix, words, identity, target, msgId, TYPE_CHAT);
            Outbound msg = new Outbound(1);
            msg.msgId = msgId;
            msg.dst = target;
            msg.fragments = new byte[][]{payload};
            msg.broadcast = isBroadcastIdentity(target);
            msg.encrypted = true;
            outbound.put(Integer.valueOf(msgId), msg);
            pump(msg);
            return msgId;
        }

        private void pump(Outbound msg) {
            int inFlight = 0;
            for (int i = 0; i < msg.fragments.length; i++) {
                if (msg.sent[i] && !msg.acked[i]) inFlight++;
            }
            for (int index = 0; index < msg.fragments.length; index++) {
                if (msg.acked[index] || msg.sent[index]) continue;
                if (!msg.broadcast && inFlight >= WINDOW) break;
                transmitFragment(msg, index, false);
                inFlight++;
            }
            if (msg.broadcast) {
                // Broadcast is fire-and-forget: report as sent, not delivered.
                outbound.remove(Integer.valueOf(msg.msgId));
                if (events != null) {
                    events.onDelivery(msg.msgId, true, false, true);
                }
            }
        }

        private void transmitFragment(Outbound msg, int index, boolean isRetry) {
            boolean last = index == msg.fragments.length - 1;
            Frame frame = new Frame(TYPE_CHAT, identity, msg.dst,
                    msg.fragments[index]);
            frame.msgId = msg.msgId;
            frame.fragIndex = index;
            frame.fragCount = msg.fragments.length;
            frame.flags = (msg.broadcast ? FLAG_BROADCAST : FLAG_ACK_REQUESTED)
                    | (last ? 0 : FLAG_MORE_FRAGMENTS)
                    | (isRetry ? FLAG_RETRANSMISSION : 0)
                    | (msg.encrypted ? FLAG_ENCRYPTED : 0);
            sendFrame(frame);
            msg.sent[index] = true;
            msg.sentAt[index] = now();
            if (isRetry) {
                msg.retries[index]++;
                retransmissions++;
            }
        }

        /**
         * The host actually played the audio for this message just
         * now (manual PTT prompt answered, or VOX playback done):
         * restart its ACK timeout from the real transmission, not
         * from when it was queued. Without this the 9 s timer runs
         * while the operator is still reaching for the PTT, retry
         * prompts stack up, and a retry can key the radio over the
         * peer's incoming ACK. Unknown/broadcast ids are a no-op.
         */
        public void noteTransmitted(int msgId) {
            Outbound msg = outbound.get(Integer.valueOf(msgId));
            if (msg == null) return;
            long now = now();
            for (int index = 0; index < msg.fragments.length; index++) {
                if (msg.sent[index] && !msg.acked[index]) {
                    msg.sentAt[index] = now;
                }
            }
        }

        /**
         * Run retransmission timers and bound reassembly/dedupe memory.
         * Call periodically (e.g. every 250 ms).
         */
        public void tick() {
            long now = now();
            List<Outbound> messages = new ArrayList<Outbound>(outbound.values());
            for (Outbound msg : messages) {
                boolean failedMsg = false;
                for (int index = 0; index < msg.fragments.length; index++) {
                    if (msg.acked[index] || !msg.sent[index]) continue;
                    int retries = msg.retries[index];
                    double timeout = ackTimeoutMs * Math.min(4, 1 + retries * 0.5);
                    if (now - msg.sentAt[index] <= timeout) continue;
                    if (retries >= AckRetry.retriesFor(maxAttempts)) {
                        failedMsg = true;
                        break;
                    }
                    transmitFragment(msg, index, true);
                }
                if (failedMsg) {
                    outbound.remove(Integer.valueOf(msg.msgId));
                    failed++;
                    if (events != null) {
                        events.onDelivery(msg.msgId, false, false, false);
                    }
                } else if (outbound.containsKey(Integer.valueOf(msg.msgId))) {
                    pump(msg);
                }
            }
            // Bound reassembly and dedupe memory.
            Iterator<Map.Entry<String, Inbound>> inboundIt =
                    inbound.entrySet().iterator();
            while (inboundIt.hasNext()) {
                if (now - inboundIt.next().getValue().updatedAt > 180000) {
                    inboundIt.remove();
                }
            }
            Iterator<Map.Entry<String, Long>> completedIt =
                    completed.entrySet().iterator();
            while (completedIt.hasNext()) {
                if (now - completedIt.next().getValue().longValue() > 600000) {
                    completedIt.remove();
                }
            }
            Iterator<Map.Entry<String, Long>> repeatIt =
                    repeatNotified.entrySet().iterator();
            while (repeatIt.hasNext()) {
                if (now - repeatIt.next().getValue().longValue() > 600000) {
                    repeatIt.remove();
                }
            }
            if (heard.size() > 200) {
                List<Map.Entry<String, Heard>> entries =
                        new ArrayList<Map.Entry<String, Heard>>(heard.entrySet());
                // Insertion order is close enough to oldest-first here;
                // drop from the front until back at the bound.
                int excess = heard.size() - 200;
                for (int i = 0; i < excess; i++) {
                    heard.remove(entries.get(i).getKey());
                }
            }
        }

        /**
         * True when {@code dst} addresses this station: exact
         * station (CALL-SSID), or the bare callsign of my
         * operator (legacy addressing). Another SSID of my
         * callsign is another station. See addressedTo.
         */
        private boolean isForMe(String dst) {
            return addressedTo(dst, identity);
        }

        /**
         * Plot a heard frame on its ORIGINATOR, never on a
         * repeater (v0.2.25 originator rule): a relayed copy
         * (ext-trailer ORIGIN, else the preserved frame src)
         * updates the originator's last-heard with no SNR —
         * the RF path measured is the repeater's, not the
         * originator's — and a legacy RP chat/CQ creates no
         * heard entry for the repeating frame sender at all
         * (the chat event plots the RP origin; the repeater
         * becomes a station only through its own HELLO/CQ/
         * chat). Direct frames plot their sender with SNR.
         */
        private void noteHeard(Frame frame, Double snrDb) {
            String plotIdentity = frame.src;
            Double plotSnr = snrDb;
            Jl1Ext.Trailer ext = frame.ext();
            if (frame.relayed()) {
                if (ext != null && !ext.origin.isEmpty()) {
                    plotIdentity = ext.origin;
                }
                plotSnr = null;
            } else if ((frame.type == TYPE_CHAT
                    || frame.type == TYPE_CQ)
                    && (frame.flags & FLAG_ENCRYPTED) == 0
                    && RpRepeat.parse(new String(
                            frame.corePayload(), UTF8),
                            frame.src) != null) {
                return; // legacy RP: origin plotted via onChat
            }
            Heard entry = heard.get(plotIdentity);
            if (entry == null) {
                entry = new Heard();
                heard.put(plotIdentity, entry);
            }
            if (plotSnr != null) entry.snrDb = plotSnr;
            entry.lastAt = now();
            if (frame.type == TYPE_HELLO || frame.type == TYPE_CONNECT
                    || frame.type == TYPE_CONNECT_ACK) {
                HelloPayload hello =
                        decodeHelloPayload(frame.corePayload());
                if (hello != null && hello.grid.length() > 0) {
                    entry.grid = hello.grid;
                }
            }
            if (events != null) {
                // Relayed copy: SNR null (repeater RF path must
                // not overwrite the originator's direct SNR);
                // the host still refreshes last-heard + grid.
                events.onHeard(plotIdentity,
                        frame.relayed() ? null
                                : snrDb != null ? snrDb
                                        : entry.snrDb,
                        entry.grid);
            }
        }

        /**
         * Feed one decoded frame. {@code snrDb} may be null when unknown.
         * Returns the decoded frame, or null when the bytes are not a
         * valid JL1 frame. Own echo (src == my identity) is ignored.
         */
        public Frame receive(byte[] bytes, Double snrDb) {
            Frame frame = decodeFrame(bytes);
            if (frame == null) return null;
            if (sameStation(frame.src, identity)) {
                // Own echo / loopback is ignored — unless a
                // relay repeated our message back to us: that
                // is the ↻ on our own bubble, not a new message.
                // Exact station only: the bare home station
                // (PD1XYZ) heard by the handheld (PD1XYZ-7) is
                // another station, never own echo.
                if (frame.relayed() && events != null
                        && (frame.type == TYPE_CHAT
                                || frame.type == TYPE_CQ)) {
                    notifyRepeat(frame, snrDb);
                }
                return frame;
            }
            rxFrames++;
            noteHeard(frame, snrDb);
            boolean forMe = isForMe(frame.dst);
            boolean broadcast = isBroadcastIdentity(frame.dst);

            switch (frame.type) {
                case TYPE_HELLO: {
                    HelloPayload hello =
                            decodeHelloPayload(frame.corePayload());
                    if (events != null) {
                        events.onHello(frame.src,
                                hello == null ? "" : hello.grid,
                                hello == null ? "" : hello.info);
                    }
                    break;
                }
                case TYPE_CQ:
                    if (events != null) {
                        // Strip a valid ext-trailer before any
                        // decryption/display; it is not in the
                        // AAD and never shown as text.
                        byte[] core = frame.corePayload();
                        if ((frame.flags & FLAG_ENCRYPTED) != 0) {
                            Jl1Crypto.Opened opened =
                                    Jl1Crypto.decryptPayload(
                                            encryptionKey, core,
                                            frame.src, frame.dst,
                                            frame.msgId, TYPE_CQ);
                            events.onCqRelay(frame.src,
                                    opened.displayText(), snrDb,
                                    true, opened.decrypted,
                                    opened.prefix, frame.ext());
                        } else {
                            events.onCqRelay(frame.src,
                                    new String(core, UTF8),
                                    snrDb, false, false, "",
                                    frame.ext());
                        }
                    }
                    break;
                case TYPE_CONNECT:
                    // No session state is kept; answering CONNECT_ACK lets a
                    // web Studio station connect to us (JS parity). Chat
                    // works with or without this handshake.
                    if (forMe) {
                        Frame ack = new Frame(TYPE_CONNECT_ACK, identity,
                                frame.src, encodeHelloPayload("", ""));
                        ack.sessionId = frame.sessionId;
                        sendFrame(ack);
                    }
                    break;
                case TYPE_PING:
                    if (forMe) {
                        Frame pong = new Frame(TYPE_PONG, identity, frame.src,
                                new byte[0]);
                        pong.sessionId = frame.sessionId;
                        sendFrame(pong);
                    }
                    break;
                case TYPE_ACK:
                    if (forMe) handleAck(frame, snrDb);
                    break;
                case TYPE_PONG:
                    if (forMe && events != null) {
                        events.onPong(frame.src, snrDb);
                    }
                    break;
                case TYPE_CHAT:
                    // All chat is reported, also directed to other
                    // stations; only directed-to-me is ACKed (in
                    // handleChat).
                    handleChat(frame, snrDb, broadcast, forMe);
                    break;
                default:
                    // CONNECT_ACK, BYE and reserved/unknown types
                    // (including BBS) are observed via onHeard, never acted
                    // on.
                    break;
            }
            return frame;
        }

        private void handleAck(Frame frame, Double rxSnrDb) {
            AckPayload ack = decodeAckPayload(frame.corePayload());
            if (ack == null) return;
            if (events != null) {
                events.onAckEx(frame.src, ack.msgId,
                        ack.bitmap, ack.snrDb, rxSnrDb,
                        frame.relayed());
            }
            Outbound msg = outbound.get(Integer.valueOf(ack.msgId));
            if (msg == null || !ackSourceMatches(msg.dst, frame.src)) return;
            for (int index = 0; index < msg.fragments.length; index++) {
                if ((ack.bitmap & (1 << index)) != 0) msg.acked[index] = true;
            }
            boolean complete = true;
            for (boolean acked : msg.acked) {
                if (!acked) complete = false;
            }
            if (complete) {
                outbound.remove(Integer.valueOf(msg.msgId));
                delivered++;
                if (events != null) {
                    events.onDelivery(msg.msgId, true, true, false);
                }
            } else {
                pump(msg);
            }
        }

        /**
         * An ACK counts when it comes from the station we sent
         * to: exact station, or bare-call tolerant (sent to
         * PD1XYZ, ACK from the handheld PD1XYZ-7; sent to
         * PD1XYZ-7, legacy ACK from PD1XYZ). A different
         * non-zero SSID never ACKs for another station.
         */
        private static boolean ackSourceMatches(String dst,
                                                String src) {
            return identityMatches(dst, src);
        }

        /**
         * Fire onRepeat once per relay copy (same message +
         * last relay + hop count), however many fragments of
         * that copy arrive. Direct retransmissions (no relay
         * flag/trailer) stay silent here; the host's text
         * dedupe already counts those.
         */
        private void notifyRepeat(Frame frame, Double snrDb) {
            if (events == null || !frame.relayed()) return;
            Jl1Ext.Trailer ext = frame.ext();
            String key = frame.src + "|" + frame.dst + "|"
                    + frame.type + "|" + frame.msgId + "|"
                    + (ext == null ? "" : ext.lastRelay) + "|"
                    + (ext == null ? 0 : ext.hopCount) + "|"
                    + Jl1Ext.coreHash(frame.corePayload());
            if (repeatNotified.containsKey(key)) return;
            if (repeatNotified.size() > 512) {
                repeatNotified.clear();
            }
            repeatNotified.put(key, Long.valueOf(now()));
            events.onRepeat(frame.src, frame.dst, frame.type,
                    frame.msgId, ext, snrDb);
        }

        /**
         * Legacy RP inside a chat frame: the originator and
         * the inner destination, or null. The repeater is the
         * frame sender; routing/ACK follow the originator and
         * the inner dst, never the repeater (originator rule).
         */
        private RpRepeat.Parsed rpOf(Frame frame) {
            if ((frame.flags & FLAG_ENCRYPTED) != 0) return null;
            return RpRepeat.parse(new String(
                    frame.corePayload(), UTF8), frame.src);
        }

        private void handleChat(Frame frame, Double snrDb, boolean broadcast,
                                boolean forMe) {
            // A legacy repeat addressed inside the RP text to
            // me (exact CALL-7 or the bare-call alias) is for
            // me even when the repeater sent it broadcast, and
            // its ACK goes to the originator, not the repeater.
            RpRepeat.Parsed rp = rpOf(frame);
            String ackTarget = frame.src;
            if (rp != null) {
                ackTarget = rp.origin;
                if (!rp.dst.isEmpty()
                        && addressedTo(rp.dst, identity)) {
                    forMe = true;
                    broadcast = false;
                }
            }
            // Relay copies preserve src/dst/kind/msg_id/frag
            // and the core, so this key (and the fragment
            // core hash in notifyRepeat) dedupes direct and
            // relayed copies against each other.
            String key = frame.src + "|" + frame.dst + "|"
                    + frame.type + "|" + frame.msgId;
            if (completed.containsKey(key)) {
                if (forMe && !broadcast) {
                    sendAck(frame, snrDb,
                            (1 << frame.fragCount) - 1, ackTarget);
                }
                notifyRepeat(frame, snrDb);
                return;
            }
            Inbound part = inbound.get(key);
            if (part == null) {
                if (inbound.size() >= 8) {
                    // Evict the least recently updated reassembly.
                    String oldestKey = null;
                    long oldestAt = Long.MAX_VALUE;
                    for (Map.Entry<String, Inbound> entry : inbound.entrySet()) {
                        if (entry.getValue().updatedAt < oldestAt) {
                            oldestAt = entry.getValue().updatedAt;
                            oldestKey = entry.getKey();
                        }
                    }
                    if (oldestKey != null) inbound.remove(oldestKey);
                }
                part = new Inbound();
                part.src = frame.src;
                part.dst = frame.dst;
                part.fragCount = frame.fragCount;
                part.broadcast = broadcast;
                part.encrypted =
                        (frame.flags & FLAG_ENCRYPTED) != 0;
                part.updatedAt = now();
                inbound.put(key, part);
            }
            if (part.fragCount != frame.fragCount) return;
            // Fragments store core only: each fragment frame
            // may carry its own trailer, stripped here before
            // reassembly/decryption and kept as relay info.
            byte[] core = frame.corePayload();
            byte[] existing = part.fragments.get(
                    Integer.valueOf(frame.fragIndex));
            if (existing != null
                    && java.util.Arrays.equals(existing, core)) {
                // Same fragment again, this time via a relay:
                // mark the bubble-to-be, never double-count.
                notifyRepeat(frame, snrDb);
            }
            if (frame.ext() != null
                    && (part.relay == null
                            || frame.ext().hopCount
                                    > part.relay.hopCount)) {
                part.relay = frame.ext();
            }
            part.fragments.put(Integer.valueOf(frame.fragIndex), core);
            part.updatedAt = now();
            int bitmap = 0;
            for (Integer index : part.fragments.keySet()) {
                bitmap |= 1 << index.intValue();
            }
            if (forMe && !broadcast) {
                sendAck(frame, snrDb, bitmap, ackTarget);
            }
            if (part.fragments.size() == part.fragCount) {
                int total = 0;
                for (byte[] fragment : part.fragments.values()) {
                    total += fragment.length;
                }
                if (total > MAX_MESSAGE_BYTES) {
                    inbound.remove(key);
                    return;
                }
                byte[] bytes = new byte[total];
                int pos = 0;
                for (int i = 0; i < part.fragCount; i++) {
                    byte[] fragment = part.fragments.get(Integer.valueOf(i));
                    System.arraycopy(fragment, 0, bytes, pos, fragment.length);
                    pos += fragment.length;
                }
                inbound.remove(key);
                completed.put(key, Long.valueOf(now()));
                if (events != null) {
                    if (part.encrypted) {
                        // Decrypt after reassembly (senders use
                        // one fragment; a fragmented encrypted
                        // payload still opens). No/wrong key:
                        // locked placeholder, routing/ACK above
                        // already behaved exactly like plain.
                        Jl1Crypto.Opened opened =
                                Jl1Crypto.decryptPayload(
                                        encryptionKey, bytes,
                                        frame.src, part.dst,
                                        frame.msgId, TYPE_CHAT);
                        events.onChatRelay(frame.src, part.dst,
                                part.broadcast,
                                opened.displayText(), frame.msgId,
                                snrDb, true, opened.decrypted,
                                opened.prefix, part.relay);
                    } else {
                        events.onChatRelay(frame.src, part.dst,
                                part.broadcast,
                                new String(bytes, UTF8),
                                frame.msgId, snrDb, false, false,
                                "", part.relay);
                    }
                }
            }
        }

        private void sendAck(Frame frame, Double snrDb, int bitmap,
                             String target) {
            Frame ack = new Frame(TYPE_ACK, identity, target,
                    encodeAckPayload(frame.msgId, bitmap, snrDb,
                            suggestSpeed(snrDb)));
            ack.sessionId = frame.sessionId;
            sendFrame(ack);
        }
    }
}
