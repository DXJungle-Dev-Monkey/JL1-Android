// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.nio.charset.Charset;
import java.util.Map;

/**
 * JL5 public BBS room over JL1 radio (v0.2.26, DX Jungle
 * — dxjungle.nl): the offgrid visitor client. Connect goes
 * straight over the air to a gateway station (for example
 * {@code login@PD1XYZ-1}); there is NO internet login, NO
 * per-operation grant and NO pairing in this flow — the
 * whole point is that it works with no internet at all.
 * Anyone in range sees the visitor station (the claimed
 * {@code CALL-7} TX identity) and can leave a message in
 * the public room with POST. There is no private mail on
 * this link and the identity is a claim, not a proof: the
 * gateway owns anti-spam/rate limiting, and an
 * authenticated user session / pairing key is a reserved
 * future capability ("offgrid1"), not built here.
 *
 * <p>Wire (JSON inside the existing BBS frames 0xB request
 * / 0xC response / 0xD transport ACK, fragmented and
 * ACKed by {@link BbsRadio.Transport} over Bluetooth
 * sub-op 5; ENC must be off, this is public traffic):
 * <pre>
 * CONNECT {"v":2,"op":"connect","id":"PD1XYZ-7",
 *          "gw":"PD1XYZ-1","caps":["public1"]}
 * WELCOME {"v":2,"op":"welcome","sid":"&lt;16hex&gt;",
 *          "gw":"PD1XYZ-1","station":"...","text":"...",
 *          "more":bool}
 * CMD     {"v":2,"op":"cmd","sid":..,"ctr":N,"cmd":"LIST"}
 * RESP    {"v":2,"op":"resp","sid":..,"ctr":N,
 *          "more":bool,"text":"..."}
 * ERROR   {"v":2,"op":"error",
 *          "code":"rate_limited|too_long|unknown_session|busy",
 *          "text":"..."}
 * </pre>
 * MORE and BYE are ordinary commands ("MORE" / "BYE").
 * {@code ctr} starts at 1 and rises by one per command;
 * a retransmission repeats the same ctr and command
 * byte-for-byte, and the next ctr is only used after the
 * matching RESP/ERROR arrived. A timeout ends the session
 * (reconnect for a fresh sid, ctr back at 1) so a late
 * reply can never be mistaken for the next command's.
 * RESP/ERROR with a wrong sid or ctr is ignored, never
 * shown. {@code unknown_session} ends the session;
 * the other error codes keep it connected.
 *
 * <p>Pure Java 8, no Android imports, so the state machine
 * is host-tested. The host sends the JSON this class
 * builds through BbsRadio.Transport and feeds complete
 * 0xC messages back into {@link Session#onMessage}.
 */
public final class BbsPublic {

    /** Capability advertised in CONNECT. */
    public static final String CAP_PUBLIC = "public1";
    /**
     * Reserved for a future authenticated session /
     * pairing key (spec name "auth1"). Documented only;
     * never sent today, public1 works without it.
     */
    public static final String CAP_AUTH_RESERVED = "auth1";

    /**
     * Connect/welcome deadline (radio is slow). Field
     * 2026-12-31: CONNECT retries alone ate 120 s and the
     * gateway needed ~2 s preparation per TX, so 180 s
     * could kill a session whose WELCOME was already on
     * its way; 300 s matches the real gateway cycle.
     */
    public static final long CONNECT_TIMEOUT_MS = 300000;
    /** One command/response deadline. */
    public static final long COMMAND_TIMEOUT_MS = 300000;
    /**
     * Fragment size asked of the gateway in CONNECT
     * ("frag"): the companion Bluetooth path garbles
     * large link frames, so response fragments should
     * stay as small as the client's own (32 bytes).
     * Gateways that ignore the field keep working; the
     * app accepts up to 180-byte fragments regardless.
     */
    public static final int ASK_FRAGMENT_BYTES = 32;
    /** Welcome/resp text cap (gateway pages with MORE). */
    public static final int MAX_TEXT_BYTES = 2400;

    private static final Charset UTF8 =
            Charset.forName("UTF-8");

    private BbsPublic() {
    }

    // ------------------------------------------------ block reason

    /**
     * Why the public room cannot start now, or "" when it
     * can. Deliberately has no login/internet parameter:
     * the public room never needs an account, a grant or
     * pairing — only Monkey Talkie mode, a connected radio
     * with BBS-frame firmware (caps bit 16), ENC off and a
     * known TX identity.
     */
    public static String blockReason(boolean btMode,
                                     boolean btReady,
                                     boolean hasBbsCaps,
                                     boolean encOn,
                                     String identity) {
        if (!btMode) {
            return "BBS works in Monkey Talkie (Bluetooth) "
                    + "mode only: Settings → Connection → "
                    + "Monkey Talkie, then open the BBS tab.";
        }
        if (!btReady) {
            return "Monkey Talkie not connected — "
                    + "connect it in Settings first, then "
                    + "come back to the BBS tab.";
        }
        if (!hasBbsCaps) {
            return "This Monkey Talkie firmware is too "
                    + "old for BBS via radio: update it "
                    + "to a JL1 Chat Edition with JL1 BBS "
                    + "frames (caps bit 16), then "
                    + "reconnect. Nothing was sent.";
        }
        if (encOn) {
            return "⚠ ENC is ON in the radio. The public "
                    + "BBS room needs ENC off (radio MENU "
                    + "0 4 7 8, or Settings → "
                    + "Encryption).";
        }
        if (identity == null || identity.isEmpty()) {
            return "Radio identity unknown yet — wait for "
                    + "the Monkey Talkie status, or "
                    + "update its firmware.";
        }
        return "";
    }

    // ------------------------------------------------ wire JSON

    /** CONNECT JSON; id/gw are full station identities. */
    public static String buildConnectJson(String identity,
                                          String gateway) {
        return "{\"v\":2,\"op\":\"connect\",\"id\":\""
                + BbsClient.jsonEscape(identity)
                + "\",\"gw\":\""
                + BbsClient.jsonEscape(gateway)
                + "\",\"caps\":[\"" + CAP_PUBLIC + "\"]"
                + ",\"frag\":" + ASK_FRAGMENT_BYTES + "}";
    }

    /** CMD JSON for one command (MORE/BYE included). */
    public static String buildCommandJson(String sid, int ctr,
                                          String command) {
        return "{\"v\":2,\"op\":\"cmd\",\"sid\":\""
                + BbsClient.jsonEscape(sid)
                + "\",\"ctr\":" + ctr
                + ",\"cmd\":\""
                + BbsClient.jsonEscape(command) + "\"}";
    }

    // ------------------------------------------------ session

    public enum State { IDLE, CONNECTING, CONNECTED }

    public enum Kind {
        /** WELCOME accepted; session is connected. */
        WELCOME,
        /** RESP accepted for the pending command. */
        RESP,
        /** ERROR accepted; see code/sessionAlive. */
        ERROR,
        /** Not ours / wrong sid/ctr / malformed: ignore. */
        IGNORED
    }

    /** Outcome of feeding one 0xC message to the session. */
    public static final class Result {
        public Kind kind = Kind.IGNORED;
        public String text = "";
        public String station = "";
        public String code = "";
        public boolean more;
        /** False when this result ended the session. */
        public boolean sessionAlive;
        /** True when the pending command was BYE. */
        public boolean bye;
        /**
         * Why IGNORED (v0.2.48-test): never wait in
         * silence again — the terminal logs this exact
         * reason for every dropped gateway reply.
         */
        public String reason = "";
        /** Tolerated deviation note (accepted anyway). */
        public String note = "";
    }

    private static Result ignored(Result r, String reason) {
        r.kind = Kind.IGNORED;
        r.reason = reason;
        return r;
    }

    /**
     * One public-room visit: claimed identity, chosen
     * gateway, session id, command counter and the single
     * pending operation (window 1, like the transport).
     */
    public static final class Session {
        private State state = State.IDLE;
        private String identity = "";
        private String gateway = "";
        private String sid = "";
        private String station = "";
        private boolean more;
        private int nextCtr = 1;
        private int pendingCtr; // 0 = none
        private String pendingCommand = "";
        private long pendingSinceMs;
        private boolean connectPending;

        public State state() {
            return state;
        }

        public boolean connected() {
            return state == State.CONNECTED;
        }

        public boolean active() {
            return state != State.IDLE;
        }

        /** Waiting for WELCOME or for a RESP/ERROR. */
        public boolean pending() {
            return connectPending || pendingCtr > 0;
        }

        public String identity() {
            return identity;
        }

        public String gateway() {
            return gateway;
        }

        public String sid() {
            return sid;
        }

        /** Gateway station label from WELCOME ("" if none). */
        public String station() {
            return station;
        }

        public boolean more() {
            return more;
        }

        public int nextCtr() {
            return nextCtr;
        }

        public int pendingCtr() {
            return pendingCtr;
        }

        public String pendingCommand() {
            return pendingCommand;
        }

        /**
         * Start a visit: returns the CONNECT JSON to send
         * to the gateway, or null when identity/gateway
         * are not distinct directed stations.
         */
        public String beginConnect(String identity,
                                   String gateway,
                                   long nowMs) {
            String id = Jl1Protocol.normalizeIdentity(
                    identity);
            String gw = Jl1Protocol.normalizeIdentity(
                    gateway);
            if (id.isEmpty() || gw.isEmpty()
                    || Jl1Protocol.isBroadcastIdentity(id)
                    || Jl1Protocol.isBroadcastIdentity(gw)
                    || Jl1Protocol.sameStation(id, gw)) {
                return null;
            }
            reset();
            this.identity = id;
            this.gateway = gw;
            state = State.CONNECTING;
            connectPending = true;
            pendingSinceMs = nowMs;
            return buildConnectJson(id, gw);
        }

        /**
         * Build the CMD JSON for one command. POST (leave
         * a message), LIST, READ, MORE, BYE and the rest
         * of the room vocabulary are all allowed — this
         * is a public room, no login. Returns null when
         * not connected, a command is already pending
         * (retransmit that one instead), or the command
         * is empty/over the wire cap.
         */
        public String buildCommand(String rawCommand,
                                   long nowMs) {
            if (!connected() || pendingCtr > 0) return null;
            String command =
                    BbsRadio.cleanCommand(rawCommand);
            if (command.isEmpty()
                    || command.getBytes(UTF8).length
                            > BbsRadio.MAX_COMMAND_BYTES) {
                return null;
            }
            pendingCtr = nextCtr;
            pendingCommand = command;
            pendingSinceMs = nowMs;
            return buildCommandJson(sid, pendingCtr, command);
        }

        /**
         * The pending command again, same ctr and same
         * bytes (app-level retransmission; the transport
         * already retries fragments). Null when nothing
         * is pending.
         */
        /**
         * Cancel the pending command locally (field
         * 2027-01-01: a wedged LIST left BYE unreachable
         * until the 300 s deadline). The session stays
         * connected; the ctr is consumed because the
         * gateway may already hold (part of) the command,
         * so the next command must not reuse it. Returns
         * the cancelled command, or "" when none pending.
         */
        public String cancelPendingCommand() {
            if (pendingCtr <= 0) return "";
            String was = pendingCommand;
            clearPendingCommand();
            nextCtr++;
            return was;
        }

        public String retransmitJson() {
            if (pendingCtr <= 0) return null;
            return buildCommandJson(sid, pendingCtr,
                    pendingCommand);
        }

        /**
         * Feed one complete 0xC message. {@code from} is
         * the frame source; anything not from the chosen
         * gateway (bare-call tolerant), with a wrong
         * sid/ctr, or malformed is IGNORED and never
         * shown. A RESP to BYE ends the session.
         */
        public Result onMessage(String from, String wire,
                                long nowMs) {
            Result r = new Result();
            r.sessionAlive = active();
            if (!active()) {
                return ignored(r, "no active session"
                        + " (state=" + state + ")");
            }
            if (wire == null) {
                return ignored(r, "empty wire");
            }
            if (wire.getBytes(UTF8).length
                    > BbsRadio.MAX_MESSAGE_BYTES) {
                return ignored(r, "message too large ("
                        + wire.getBytes(UTF8).length
                        + " bytes)");
            }
            if (!Jl1Protocol.identityMatches(gateway, from)) {
                return ignored(r, "from=" + from
                        + " is not gateway " + gateway);
            }
            Map<String, Object> map =
                    BbsClient.tryParseObject(wire);
            if (map == null) {
                return ignored(r, "JSON parse failed ("
                        + wire.length() + " chars)");
            }
            Object v = map.get("v");
            if (!(v instanceof Number)
                    || ((Number) v).intValue() != 2) {
                return ignored(r, "v=" + v + ", want 2");
            }
            String op = BbsRadio.stringField(map, "op");
            if ("welcome".equals(op)) {
                return onWelcome(map, r);
            }
            if ("resp".equals(op)) {
                return onResp(map, r);
            }
            if ("error".equals(op)) {
                return onError(map, r);
            }
            return ignored(r, "unknown op \"" + op + "\"");
        }

        /** Sid usable as an opaque session token. */
        private static boolean usableSid(String sid) {
            if (sid == null || sid.length() < 8
                    || sid.length() > 64) {
                return false;
            }
            for (int i = 0; i < sid.length(); i++) {
                char c = sid.charAt(i);
                boolean ok = (c >= '0' && c <= '9')
                        || (c >= 'a' && c <= 'z')
                        || (c >= 'A' && c <= 'Z')
                        || c == '-' || c == '_';
                if (!ok) return false;
            }
            return true;
        }

        private Result onWelcome(Map<String, Object> map,
                                 Result r) {
            if (state != State.CONNECTING
                    || !connectPending) {
                return ignored(r, "welcome but not"
                        + " connecting (state=" + state
                        + ") -- replay or session timed out");
            }
            String newSid = BbsRadio.stringField(map, "sid");
            String gw = BbsRadio.stringField(map, "gw");
            String text = BbsRadio.stringField(map, "text");
            // Tolerant where unambiguous (field 2026-12-31:
            // a fully received WELCOME must never die on a
            // format detail): the frame source already
            // matched the gateway, so a differing gw field
            // or a non-16hex sid is noted, not fatal. Only
            // an unusable sid still refuses.
            if (!usableSid(newSid)) {
                return ignored(r, "welcome sid unusable: \""
                        + newSid + "\" (want 16 hex)");
            }
            if (!BbsRadio.isHex(newSid, 16)) {
                r.note = "welcome sid is not 16 hex (\""
                        + newSid + "\"); accepted,"
                        + " gateway should send 16 hex";
            }
            if (!gw.isEmpty()
                    && !Jl1Protocol.identityMatches(
                            gateway, gw)) {
                r.note = (r.note.isEmpty() ? "" : r.note
                        + "; ") + "welcome gw field \"" + gw
                        + "\" differs from gateway "
                        + gateway + "; accepted on frame"
                        + " source";
            }
            if (text.getBytes(UTF8).length
                    > MAX_TEXT_BYTES) {
                text = text.substring(0,
                        Math.min(text.length(),
                                MAX_TEXT_BYTES));
                r.note = (r.note.isEmpty() ? "" : r.note
                        + "; ") + "welcome text truncated"
                        + " to " + MAX_TEXT_BYTES + " bytes";
            }
            sid = newSid.toLowerCase(java.util.Locale.ROOT);
            station = BbsRadio.stringField(map, "station");
            more = Boolean.TRUE.equals(map.get("more"));
            state = State.CONNECTED;
            connectPending = false;
            nextCtr = 1;
            r.kind = Kind.WELCOME;
            r.text = text;
            r.station = station;
            r.more = more;
            r.sessionAlive = true;
            return r;
        }

        private Result onResp(Map<String, Object> map,
                              Result r) {
            if (!connected() || pendingCtr <= 0) {
                return ignored(r, "resp but nothing"
                        + " pending (state=" + state + ")");
            }
            String respSid = BbsRadio.stringField(map, "sid");
            Object ctr = map.get("ctr");
            String text = BbsRadio.stringField(map, "text");
            if (!sid.equalsIgnoreCase(respSid)) {
                return ignored(r, "resp sid \"" + respSid
                        + "\" != session sid");
            }
            if (!(ctr instanceof Number)
                    || ((Number) ctr).intValue()
                            != pendingCtr) {
                return ignored(r, "resp ctr=" + ctr
                        + " != pending ctr " + pendingCtr);
            }
            if (text.getBytes(UTF8).length
                    > MAX_TEXT_BYTES) {
                text = text.substring(0,
                        Math.min(text.length(),
                                MAX_TEXT_BYTES));
                r.note = "resp text truncated to "
                        + MAX_TEXT_BYTES + " bytes";
            }
            boolean wasBye = isBye(pendingCommand);
            clearPendingCommand();
            nextCtr++;
            more = Boolean.TRUE.equals(map.get("more"));
            r.kind = Kind.RESP;
            r.text = text;
            r.more = more;
            r.bye = wasBye;
            if (wasBye) {
                reset();
                r.sessionAlive = false;
            } else {
                r.sessionAlive = true;
            }
            return r;
        }

        private Result onError(Map<String, Object> map,
                               Result r) {
            String code = BbsRadio.stringField(map, "code");
            if (code.isEmpty()) {
                return ignored(r, "error without code");
            }
            // Known codes get specific handling below;
            // unknown codes (bad_command, not_found, ...)
            // are shown generically, never a crash.
            // An error answering a command may carry the
            // sid/ctr; when present they must match.
            String errSid = BbsRadio.stringField(map, "sid");
            if (!errSid.isEmpty()
                    && !sid.equalsIgnoreCase(errSid)) {
                return ignored(r, "error sid \"" + errSid
                        + "\" != session sid");
            }
            Object ctr = map.get("ctr");
            if (ctr instanceof Number
                    && pendingCtr > 0
                    && ((Number) ctr).intValue()
                            != pendingCtr) {
                return ignored(r, "error ctr=" + ctr
                        + " != pending ctr " + pendingCtr);
            }
            if (!connectPending && pendingCtr <= 0) {
                return ignored(r, "unsolicited error"
                        + " code=" + code);
            }
            boolean wasBye = pendingCtr > 0
                    && isBye(pendingCommand);
            boolean wasConnecting = connectPending;
            connectPending = false;
            if (pendingCtr > 0) {
                clearPendingCommand();
                nextCtr++; // the ctr was consumed
            }
            r.kind = Kind.ERROR;
            r.code = code;
            r.text = BbsRadio.stringField(map, "text");
            r.bye = wasBye;
            if ("unknown_session".equals(code)
                    || wasConnecting || wasBye) {
                reset();
                r.sessionAlive = false;
            } else {
                r.sessionAlive = true;
            }
            return r;
        }

        public static boolean isKnownErrorCode(String code) {
            return "rate_limited".equals(code)
                    || "too_long".equals(code)
                    || "unknown_session".equals(code)
                    || "busy".equals(code);
        }

        /** BYE/Q/QUIT/DISCONNECT as a command word. */
        public static boolean isBye(String command) {
            String word = BbsRadio.cleanCommand(command)
                    .toUpperCase(java.util.Locale.ROOT);
            int sp = word.indexOf(' ');
            if (sp >= 0) word = word.substring(0, sp);
            return word.equals("BYE") || word.equals("Q")
                    || word.equals("QUIT")
                    || word.equals("DISCONNECT");
        }

        /**
         * Deadline check (host ticks about once a
         * second). True exactly once when the pending
         * CONNECT/command timed out; the session is then
         * over and the user reconnects for a fresh sid.
         */
        public boolean tickTimedOut(long nowMs) {
            if (!pending()) return false;
            long limit = connectPending
                    ? CONNECT_TIMEOUT_MS
                    : COMMAND_TIMEOUT_MS;
            if (nowMs - pendingSinceMs <= limit) return false;
            reset();
            return true;
        }

        private void clearPendingCommand() {
            pendingCtr = 0;
            pendingCommand = "";
        }

        /** Forget the visit (stop/mode/identity change). */
        public void reset() {
            state = State.IDLE;
            identity = "";
            gateway = "";
            sid = "";
            station = "";
            more = false;
            nextCtr = 1;
            pendingCtr = 0;
            pendingCommand = "";
            connectPending = false;
            pendingSinceMs = 0;
        }
    }
}
