// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.Arrays;

/**
 * BBS link architecture (v0.2.25): the transport/role
 * abstraction that keeps today's BBS <em>client</em> from
 * painting the app into a corner when an Android BBS
 * <em>gateway</em> arrives later. By DX Jungle — dxjungle.nl
 * (Dev-Monkey). Design notes: docs/BBS-CLIENT.md.
 *
 * <p>The split, deliberately:
 * <ul>
 *   <li><b>Frame transport</b> ({@link Endpoint}) moves whole
 *       JL1 frames with their full header — src, dst, kind,
 *       session, msg_id, frag index/count, flags and the raw
 *       ext-trailer (Jl1Ext) — preserved and handed through,
 *       never re-derived from chat text. Bluetooth sub-op 5 /
 *       EVENT kind 9 is one endpoint; the acoustic modem is
 *       another; a future gateway endpoint (radio frames in,
 *       BBS server out, and back) plugs in here without the
 *       session logic changing.</li>
 *   <li><b>Role</b> ({@link Role}) says which side of the
 *       visit this station is: CLIENT (visitor, what the app
 *       is today) or GATEWAY (home station offering its radio,
 *       not built yet). BbsRadio.Transport carries the role so
 *       no client-only assumption (who ACKs, who originates
 *       0xB vs 0xC, whose identity the grant binds) leaks into
 *       the fragmentation/ARQ layer.</li>
 *   <li><b>Session state</b> ({@link State}) is the one
 *       vocabulary the terminal UI, the status line and the
 *       tests share: disconnected / connecting / connected /
 *       waiting / timeout, derived from the session + transport
 *       facts in one pure function.</li>
 * </ul>
 *
 * Headers are values, not chat bubbles: a gateway must be
 * able to forward a frame whose payload it cannot read, with
 * GATEWAY / SESSION_BINDING / ROLE ext-TLVs attached, so
 * {@link Header} keeps the raw trailer bytes alongside the
 * parsed form.
 *
 * <p>Pure Java 8, no Android imports, unit-tested.
 */
public final class BbsLink {

    private BbsLink() {
    }

    /** Which side of a BBS visit this station plays. */
    public enum Role {
        /** Visitor: originates 0xB requests, reads 0xC replies. */
        CLIENT,
        /**
         * Home station offering its radio to visitors:
         * receives 0xB, originates 0xC. Reserved — the app
         * does not offer a gateway yet (docs/BBS-CLIENT.md).
         */
        GATEWAY
    }

    /** Terminal-client session states, one shared vocabulary. */
    public enum State {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        /** Connected, one operation in flight (grant/TX/reply). */
        WAITING,
        /** Last operation timed out; result uncertain. */
        TIMEOUT;

        /** Status-line label, e.g. "● Connected". */
        public String label() {
            switch (this) {
                case CONNECTING: return "◐ Connecting";
                case CONNECTED: return "● Connected";
                case WAITING: return "◐ Waiting";
                case TIMEOUT: return "⚠ Timeout";
                default: return "○ Disconnected";
            }
        }
    }

    /**
     * Derive the UI state from session facts. Pure, so the
     * terminal, the connect button and the tests can never
     * disagree about what state the visit is in.
     *
     * @param connected     a verified link is up
     * @param pending       an operation is in flight
     * @param pendingIsConnect the in-flight operation is connect
     * @param timedOut      the last operation hit its deadline
     *                      (cleared by the next attempt)
     */
    public static State state(boolean connected, boolean pending,
                              boolean pendingIsConnect,
                              boolean timedOut) {
        if (pending) {
            return pendingIsConnect && !connected
                    ? State.CONNECTING : State.WAITING;
        }
        if (connected) return State.CONNECTED;
        return timedOut ? State.TIMEOUT : State.DISCONNECTED;
    }

    /**
     * Full JL1 frame header, preserved end to end. The raw
     * ext-trailer rides along byte-identical so unknown TLVs
     * (future GATEWAY/SESSION_BINDING/ROLE uses) survive a
     * forward through this station.
     */
    public static final class Header {
        public String src = "";
        public String dst = "";
        /** Frame kind/type (0xB request, 0xC response, 0xD ACK…). */
        public int kind;
        public int sessionId;
        public int msgId;
        public int fragIndex;
        public int fragCount = 1;
        public int flags;
        /** Parsed ext-trailer, or null when absent/invalid. */
        public Jl1Ext.Trailer ext;
        /** Raw trailer bytes, or null; forwarded untouched. */
        public byte[] rawTrailer;

        public static Header of(Jl1Protocol.Frame frame) {
            Header h = new Header();
            h.src = frame.src;
            h.dst = frame.dst;
            h.kind = frame.type;
            h.sessionId = frame.sessionId;
            h.msgId = frame.msgId;
            h.fragIndex = frame.fragIndex;
            h.fragCount = frame.fragCount;
            h.flags = frame.flags;
            h.ext = Jl1Ext.parse(frame.payload, frame.flags);
            h.rawTrailer = Jl1Ext.rawTrailer(frame.payload,
                    frame.flags);
            return h;
        }

        /** Relay dedup key for this header + core payload. */
        public String dedupKey(byte[] core) {
            return Jl1Ext.dedupKey(src, dst, kind, msgId,
                    fragIndex, fragCount, core);
        }

        @Override public String toString() {
            return src + " > " + dst + " kind 0x"
                    + Integer.toHexString(kind) + " msg " + msgId
                    + " frag " + fragIndex + "/" + fragCount
                    + " flags 0x" + Integer.toHexString(flags)
                    + (ext == null ? "" : " " + ext.label());
        }
    }

    /**
     * One frame endpoint: Bluetooth radio, acoustic modem, or
     * (later) a gateway bridge. Implementations move whole
     * frames; they never parse BBS JSON, never invent an
     * identity, and report real transmission so ARQ timers
     * run from the air, not from a queue.
     */
    public interface Endpoint {
        Role role();

        /** Local station identity on this endpoint. */
        String identity();

        /**
         * Send one frame. {@code core} is the payload without
         * any ext-trailer; {@code header.rawTrailer}, when
         * set, is appended untouched (gateway forwarding).
         * Returns false when the frame could not be queued.
         */
        boolean sendFrame(Header header, byte[] core);

        /** Why sending is impossible right now, or "". */
        String blockReason();
    }

    /** Core + preserved raw trailer, ready to encode. */
    public static byte[] payloadWithTrailer(Header header,
                                            byte[] core) {
        byte[] body = core == null ? new byte[0] : core;
        if (header == null || header.rawTrailer == null) {
            return body;
        }
        byte[] out = Arrays.copyOf(body,
                body.length + header.rawTrailer.length);
        System.arraycopy(header.rawTrailer, 0, out, body.length,
                header.rawTrailer.length);
        return out;
    }
}
