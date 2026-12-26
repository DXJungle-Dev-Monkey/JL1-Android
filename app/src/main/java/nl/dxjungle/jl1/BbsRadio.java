// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * JL1 BBS-via-radio visitor client (v0.2.24): the public
 * JungleBBS room over JL1 frames, as specified by the
 * JungleLink Studio gateway adapter (dxjungle PR #1,
 * docs/junglelink-bbs-public.md, head bd1b5d74 checked
 * 2026-12-25). A signed-in member's Studio + radio at the
 * home station is the gateway; this app is a visitor.
 *
 * <p>Wire profile (unchanged JL1 framing): type 0xB BBS
 * request (UTF-8 JSON), 0xC BBS response (UTF-8 JSON), 0xD
 * transport ACK (the existing ACK payload). Directed only,
 * fragments of at most 180 bytes (64 over Bluetooth, where
 * the radio's TX packet is smaller — the gateway accepts
 * any fragment size up to 180), at most 18 fragments /
 * 3000 bytes per application message, window 1
 * (stop-and-wait), bounded retries, duplicate suppression.
 * Transport message ids here are separate from chat ids, so
 * chat ACKs and BBS ACKs can never consume each other.
 * JL1E/ENC must be Off: this is public traffic.
 *
 * <p>Auth: per operation the visitor fetches a one-use
 * grant over HTTPS from {@code /api/junglelink-bbs.php}
 * (existing DX Jungle login + CSRF, see BbsClient); the
 * radio request carries the random 48-hex token, never a
 * password. The received response bytes are verified
 * against the server receipt over HTTPS before display.
 * Tokens are never logged or shown.
 *
 * <p>Role/transport split (v0.2.25, see BbsLink): this
 * transport is role-aware (CLIENT today, GATEWAY reserved
 * for a future Android home-station gateway) and preserves
 * full frame headers including the raw ext-trailer
 * (Jl1Ext GATEWAY/SESSION_BINDING/ROLE TLVs) instead of
 * re-deriving anything from text. Fragment payloads are
 * core bytes; a trailer on an incoming fragment is stripped
 * for reassembly and kept on the header, untouched.
 *
 * <p>Pure Java 8, no Android imports: the host transmits
 * the frames {@link Transport} emits, feeds received BBS
 * frames back, calls {@link Transport#tick()} about once a
 * second, and reports real transmission via
 * {@link Transport#noteTransmitted(int, int)} so the ACK
 * timer runs from the air, not from the queue (manual PTT).
 */
public final class BbsRadio {

    public static final int TYPE_REQUEST = 0xb;
    public static final int TYPE_RESPONSE = 0xc;
    public static final int TYPE_ACK = 0xd;

    public static final int MAX_FRAGMENT = 180;
    /** Bluetooth/radio TX fragment cap (radio packet size). */
    public static final int MAX_FRAGMENT_BT = 64;
    public static final int MAX_FRAGMENTS = 18;
    public static final int MAX_MESSAGE_BYTES = 3000;
    public static final int MAX_COMMAND_BYTES = 1000;
    public static final int MAX_RESPONSE_TEXT_BYTES = 650;
    /** Attempts per fragment, first send included. */
    public static final int MAX_ATTEMPTS = 4;
    /** ACK wait after a fragment really went on air. */
    public static final long ACK_TIMEOUT_MS = 20000;
    /**
     * Whole-operation deadline: a grant lives 180 s and the
     * receipt check must land inside it, so give up at
     * 150 s and say the result is uncertain.
     */
    public static final long OPERATION_TIMEOUT_MS = 150000;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private BbsRadio() {
    }

    public static boolean isBbsType(int type) {
        return type == TYPE_REQUEST || type == TYPE_RESPONSE
                || type == TYPE_ACK;
    }

    // ------------------------------------------------ gateway input

    /**
     * Resolve what the user typed as gateway: {@code 19XX01},
     * a gateway station identity {@code 19XX01-10} (APRS
     * SSID), a DX Jungle username/ID, an identity
     * {@code 19XX01@name}, or {@code login@19XX01} (the
     * Studio input form). Returns the canonical target the
     * grant API resolves, or "" when it cannot be one. The
     * SSID is never stripped here: headers and grants carry
     * the full station identity.
     */
    public static String parseGatewayInput(String raw) {
        String s = raw == null ? "" : raw.trim()
                .toUpperCase(java.util.Locale.ROOT);
        if (s.startsWith("LOGIN@")) s = s.substring(6);
        if (s.isEmpty() || s.length() > 32) return "";
        // A bare username/ID is also a valid identity shape
        // (the server matches gateway identity, username or
        // DX Jungle ID), so one check covers all forms.
        // Broadcast/group addresses are never a gateway.
        String normalized = Jl1Protocol.normalizeIdentity(s);
        return Jl1Protocol.isBroadcastIdentity(normalized)
                ? "" : normalized;
    }

    /**
     * Clean a command exactly as the server grant does
     * (JungleBBS::clean): strip control characters, trim.
     * The wire command must equal the granted command, so
     * both sides send this cleaned form.
     */
    public static String cleanCommand(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 && c != '\t' && c != '\n') continue;
            if (c == 0x7f || (c >= 0x80 && c <= 0x9f)) continue;
            sb.append(c);
        }
        return sb.toString().trim();
    }

    /** Operation for a typed command, Studio parity. */
    public static String operationForCommand(String cleaned) {
        String word = cleaned.trim().toUpperCase(
                java.util.Locale.ROOT);
        int sp = word.indexOf(' ');
        if (sp >= 0) word = word.substring(0, sp);
        if (word.equals("MORE")) return "more";
        if (word.equals("BYE") || word.equals("Q")
                || word.equals("QUIT")
                || word.equals("DISCONNECT")) return "close";
        return "command";
    }

    public static boolean isValidOperation(String op) {
        return "connect".equals(op) || "command".equals(op)
                || "more".equals(op) || "close".equals(op);
    }

    // ------------------------------------------------ wire JSON

    /**
     * Request JSON {v,request,token,operation,command,link}.
     * Field order matches the Studio visitor; the gateway
     * parses JSON and compares operation/command/link with
     * the grant exactly.
     */
    public static String buildRequestJson(String request,
                                          String token,
                                          String operation,
                                          String command,
                                          String link) {
        return "{\"v\":1,\"request\":\""
                + BbsClient.jsonEscape(request)
                + "\",\"token\":\""
                + BbsClient.jsonEscape(token)
                + "\",\"operation\":\""
                + BbsClient.jsonEscape(operation)
                + "\",\"command\":\""
                + BbsClient.jsonEscape(command)
                + "\",\"link\":\""
                + BbsClient.jsonEscape(link) + "\"}";
    }

    /** One parsed BBS response {v,request,link,text,more,prompt,closed,error?}. */
    public static final class Response {
        public String request = "";
        public String link = "";
        public String text = "";
        public String prompt = "";
        public boolean more;
        public boolean closed;
        public boolean error;
    }

    /** Parse a response wire string, or null when invalid. */
    public static Response parseResponse(String wire) {
        if (wire == null
                || wire.getBytes(UTF8).length
                        > MAX_MESSAGE_BYTES) {
            return null;
        }
        Map<String, Object> map = BbsClient.tryParseObject(wire);
        if (map == null) return null;
        Object v = map.get("v");
        if (!(v instanceof Number)
                || ((Number) v).intValue() != 1) {
            return null;
        }
        Response r = new Response();
        r.request = stringField(map, "request");
        if (!isHex(r.request, 32)) return null;
        r.link = stringField(map, "link");
        r.text = stringField(map, "text");
        if (r.text.getBytes(UTF8).length
                > MAX_RESPONSE_TEXT_BYTES + 64) {
            // Server pages at 650 bytes; a little slack for
            // the error form, never an unbounded terminal.
            return null;
        }
        r.prompt = stringField(map, "prompt");
        r.more = Boolean.TRUE.equals(map.get("more"));
        r.closed = Boolean.TRUE.equals(map.get("closed"));
        r.error = Boolean.TRUE.equals(map.get("error"));
        return r;
    }

    static String stringField(Map<String, Object> map,
                              String key) {
        Object v = map == null ? null : map.get(key);
        return v instanceof String ? (String) v : "";
    }

    public static boolean isHex(String s, int length) {
        if (s == null || s.length() != length) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    // ------------------------------------------------ transport

    /**
     * Stop-and-wait (window 1) fragmentation/ARQ for BBS
     * request/response JSON, mirroring the Studio adapter's
     * separate session instance. One outbound message at a
     * time; inbound assemblies are bounded and duplicates
     * are re-ACKed but delivered once.
     */
    public static final class Transport {

        /** Called for every frame the transport wants sent. */
        public interface Sender {
            void send(byte[] frame, int type, String dst,
                      int msgId, int fragIndex);
        }

        public interface Events {
            /** A complete BBS message (JSON text) arrived. */
            void onMessage(String from, int type, String text,
                           int msgId);

            /**
             * Outbound message finished: ok = every fragment
             * ACKed by the peer; !ok = retries exhausted.
             */
            void onDelivery(int msgId, boolean ok);

            /** Retry progress for the status line. */
            default void onProgress(int msgId, int fragIndex,
                                    int fragCount, int attempt,
                                    int maxAttempts) {
            }
        }

        public interface Clock {
            long nowMs();
        }

        private final String identity;
        private BbsLink.Role role = BbsLink.Role.CLIENT;
        /** Header of the last inbound frame, trailer included. */
        private BbsLink.Header lastInboundHeader;
        private final Sender sender;
        private final Events events;
        private final int maxFragment;
        private boolean ackInbound = true;
        private Clock clock;
        private int nextMsgId;

        // Outbound (one message, window 1).
        private int outMsgId = -1;
        private String outDst = "";
        private int outType;
        private byte[][] outFragments;
        private int outIndex;
        private int outAttempt; // attempts sent for outIndex
        private long outSentAt; // 0 = queued, not yet on air
        private boolean outWaitingTx;

        private static final class Inbound {
            int type;
            int fragCount;
            final Map<Integer, byte[]> fragments =
                    new HashMap<Integer, byte[]>();
            long updatedAt;
        }

        private final Map<String, Inbound> inbound =
                new LinkedHashMap<String, Inbound>();
        private final Map<String, Long> completed =
                new HashMap<String, Long>();

        /**
         * @param identity full local station identity
         *        (CALL[-SSID][@user]); in Monkey Talkie mode
         *        this is the radio's CALL-7 and it goes into
         *        the grant request and every frame header
         *        unstripped — the server must accept/match it
         *        (see docs/BBS-CLIENT.md, Codex feedback).
         */
        public Transport(String identity, int maxFragment,
                         Sender sender, Events events) {
            String normalized =
                    Jl1Protocol.normalizeIdentity(identity);
            if (normalized.isEmpty()
                    || Jl1Protocol.isBroadcastIdentity(
                            normalized)) {
                throw new IllegalArgumentException(
                        "Invalid local identity.");
            }
            this.identity = normalized;
            this.maxFragment = Math.max(16,
                    Math.min(MAX_FRAGMENT, maxFragment));
            this.sender = sender;
            this.events = events;
            this.clock = new Clock() {
                @Override public long nowMs() {
                    return System.currentTimeMillis();
                }
            };
            this.nextMsgId = 1 + new Random().nextInt(0x7000);
        }

        public String identity() {
            return identity;
        }

        /** Client today; gateway is the reserved future role. */
        public BbsLink.Role role() {
            return role;
        }

        public void setRole(BbsLink.Role role) {
            if (role != null) this.role = role;
        }

        /**
         * Full header (src/dst/kind/session/msg_id/frag/flags
         * + raw ext-trailer) of the last inbound BBS frame,
         * or null. A future gateway forwards from this, never
         * from rendered text.
         */
        public BbsLink.Header lastInboundHeader() {
            return lastInboundHeader;
        }

        /**
         * False in Monkey Talkie mode: the radio itself
         * ACKs directed 0xC fragments with 0xD, so the app
         * must not ACK a second time over Bluetooth.
         */
        public void setAckInbound(boolean ackInbound) {
            this.ackInbound = ackInbound;
        }

        public void setClock(Clock clock) {
            if (clock != null) this.clock = clock;
        }

        private long now() {
            return clock.nowMs();
        }

        public boolean busy() {
            return outMsgId >= 0;
        }

        /** Drop outbound state without a delivery event. */
        public void cancel() {
            outMsgId = -1;
            outFragments = null;
            outWaitingTx = false;
        }

        /**
         * Queue one BBS JSON message to a directed gateway.
         * Returns the transport message id. Throws when busy,
         * undirected, self-addressed or over the wire caps.
         */
        public int send(String dst, String text, int type) {
            String target = Jl1Protocol.normalizeIdentity(dst);
            if (target.isEmpty()
                    || Jl1Protocol.isBroadcastIdentity(target)
                    || target.equals(identity)) {
                throw new IllegalArgumentException(
                        "BBS needs a distinct directed station.");
            }
            if (type != TYPE_REQUEST && type != TYPE_RESPONSE) {
                throw new IllegalArgumentException(
                        "BBS data type must be request/response.");
            }
            if (busy()) {
                throw new IllegalStateException("BBS TX busy.");
            }
            byte[] bytes = (text == null ? "" : text)
                    .getBytes(UTF8);
            if (bytes.length == 0
                    || bytes.length > MAX_MESSAGE_BYTES) {
                throw new IllegalArgumentException(
                        "BBS packet too large.");
            }
            int count = (bytes.length + maxFragment - 1)
                    / maxFragment;
            if (count > MAX_FRAGMENTS) {
                throw new IllegalArgumentException(
                        "BBS packet too large for this link.");
            }
            byte[][] fragments = new byte[count][];
            for (int i = 0; i < count; i++) {
                int off = i * maxFragment;
                int len = Math.min(maxFragment,
                        bytes.length - off);
                fragments[i] = new byte[len];
                System.arraycopy(bytes, off, fragments[i], 0,
                        len);
            }
            int msgId = nextMsgId;
            nextMsgId = (nextMsgId + 1) & 0xffff;
            if (nextMsgId == 0) nextMsgId = 1;
            outMsgId = msgId;
            outDst = target;
            outType = type;
            outFragments = fragments;
            outIndex = 0;
            outAttempt = 0;
            transmitCurrent(false);
            return msgId;
        }

        private void transmitCurrent(boolean retry) {
            Jl1Protocol.Frame frame = new Jl1Protocol.Frame(
                    outType, identity, outDst,
                    outFragments[outIndex]);
            frame.msgId = outMsgId;
            frame.fragIndex = outIndex;
            frame.fragCount = outFragments.length;
            frame.flags = Jl1Protocol.FLAG_ACK_REQUESTED
                    | (outIndex < outFragments.length - 1
                            ? Jl1Protocol.FLAG_MORE_FRAGMENTS : 0)
                    | (retry
                            ? Jl1Protocol.FLAG_RETRANSMISSION : 0);
            outAttempt++;
            outSentAt = 0;
            outWaitingTx = true;
            if (events != null) {
                events.onProgress(outMsgId, outIndex,
                        outFragments.length, outAttempt,
                        MAX_ATTEMPTS);
            }
            sender.send(Jl1Protocol.encodeFrame(frame), outType,
                    outDst, outMsgId, outIndex);
        }

        /**
         * The host really put this fragment on air (audio
         * played / radio queued it): start its ACK timer.
         * ACK frames (fragIndex -1) need no timer.
         */
        public void noteTransmitted(int msgId, int fragIndex) {
            if (msgId == outMsgId && fragIndex == outIndex
                    && outWaitingTx) {
                outWaitingTx = false;
                outSentAt = now();
            }
        }

        /**
         * The host could not put this fragment on air
         * (radio busy/refused, TX cancelled): count the
         * attempt and retry after a short pause instead of
         * waiting for an ACK that cannot come. Bounded by
         * the same attempt budget.
         */
        public void noteSendFailed(int msgId, int fragIndex) {
            if (msgId == outMsgId && fragIndex == outIndex
                    && outWaitingTx) {
                outWaitingTx = false;
                outSentAt = now() - ACK_TIMEOUT_MS + 3000;
            }
        }

        /** Run retry timers; call about once a second. */
        public void tick() {
            long now = now();
            if (busy() && !outWaitingTx
                    && now - outSentAt > ACK_TIMEOUT_MS) {
                if (outAttempt >= MAX_ATTEMPTS) {
                    int msgId = outMsgId;
                    cancel();
                    if (events != null) {
                        events.onDelivery(msgId, false);
                    }
                } else {
                    transmitCurrent(true);
                }
            }
            Iterator<Map.Entry<String, Inbound>> it =
                    inbound.entrySet().iterator();
            while (it.hasNext()) {
                if (now - it.next().getValue().updatedAt
                        > 180000) {
                    it.remove();
                }
            }
            Iterator<Map.Entry<String, Long>> done =
                    completed.entrySet().iterator();
            while (done.hasNext()) {
                if (now - done.next().getValue() > 600000) {
                    done.remove();
                }
            }
        }

        /**
         * Feed one received frame. Returns true when it was a
         * BBS frame for this station (handled here, never
         * chat); false for anything else. Overheard BBS for
         * other stations is not ACKed and not delivered.
         */
        public boolean receive(byte[] bytes) {
            Jl1Protocol.Frame frame =
                    Jl1Protocol.decodeFrame(bytes);
            if (frame == null || !isBbsType(frame.type)) {
                return false;
            }
            // Preserve the full header + raw ext-trailer
            // (gateway/session-binding/role TLVs ride along
            // untouched); fragments below are core bytes.
            lastInboundHeader = BbsLink.Header.of(frame);
            if (Jl1Protocol.sameStation(frame.src, identity)) {
                return true; // own echo (exact station)
            }
            // Addressed to me: exact CALL-SSID, or the bare
            // call as legacy alias for my handheld identity.
            // Another SSID of my call is another station.
            if (!Jl1Protocol.addressedTo(frame.dst, identity)) {
                return true;
            }
            if (Jl1Protocol.isBroadcastIdentity(frame.src)) {
                return true;
            }
            if ((frame.flags
                    & Jl1Protocol.FLAG_ENCRYPTED) != 0) {
                return true; // BBS is public-only, ENC off
            }
            if (frame.type == TYPE_ACK) {
                handleAck(frame);
                return true;
            }
            byte[] core = frame.corePayload();
            if (core.length > MAX_FRAGMENT
                    || frame.fragCount > MAX_FRAGMENTS) {
                return true;
            }
            String key = frame.src + "|" + frame.type + "|"
                    + frame.msgId;
            if (completed.containsKey(key)) {
                sendAck(frame, (1 << frame.fragCount) - 1);
                return true;
            }
            Inbound part = inbound.get(key);
            if (part == null) {
                if (inbound.size() >= 8) {
                    String oldestKey = null;
                    long oldestAt = Long.MAX_VALUE;
                    for (Map.Entry<String, Inbound> e
                            : inbound.entrySet()) {
                        if (e.getValue().updatedAt < oldestAt) {
                            oldestAt = e.getValue().updatedAt;
                            oldestKey = e.getKey();
                        }
                    }
                    if (oldestKey != null) {
                        inbound.remove(oldestKey);
                    }
                }
                part = new Inbound();
                part.type = frame.type;
                part.fragCount = frame.fragCount;
                inbound.put(key, part);
            }
            if (part.fragCount != frame.fragCount
                    || part.type != frame.type) {
                return true;
            }
            part.fragments.put(
                    Integer.valueOf(frame.fragIndex), core);
            part.updatedAt = now();
            int bitmap = 0;
            for (Integer index : part.fragments.keySet()) {
                bitmap |= 1 << index.intValue();
            }
            sendAck(frame, bitmap);
            if (part.fragments.size() == part.fragCount) {
                int total = 0;
                for (byte[] fragment
                        : part.fragments.values()) {
                    total += fragment.length;
                }
                inbound.remove(key);
                if (total > MAX_MESSAGE_BYTES) return true;
                byte[] all = new byte[total];
                int pos = 0;
                for (int i = 0; i < part.fragCount; i++) {
                    byte[] fragment = part.fragments.get(
                            Integer.valueOf(i));
                    System.arraycopy(fragment, 0, all, pos,
                            fragment.length);
                    pos += fragment.length;
                }
                completed.put(key, Long.valueOf(now()));
                if (events != null) {
                    events.onMessage(frame.src, frame.type,
                            new String(all, UTF8), frame.msgId);
                }
            }
            return true;
        }

        private void handleAck(Jl1Protocol.Frame frame) {
            // ACK source bare-call tolerant: sent to the bare
            // gateway call, ACK from its SSID station counts.
            if (!busy() || !Jl1Protocol.identityMatches(
                    outDst, frame.src)) return;
            Jl1Protocol.AckPayload ack =
                    Jl1Protocol.decodeAckPayload(
                            frame.corePayload());
            if (ack == null || ack.msgId != outMsgId) return;
            if ((ack.bitmap & (1 << outIndex)) == 0) return;
            if (outIndex >= outFragments.length - 1) {
                int msgId = outMsgId;
                cancel();
                if (events != null) {
                    events.onDelivery(msgId, true);
                }
            } else {
                outIndex++;
                outAttempt = 0;
                transmitCurrent(false);
            }
        }

        private void sendAck(Jl1Protocol.Frame frame,
                             int bitmap) {
            if (!ackInbound) return;
            Jl1Protocol.Frame ack = new Jl1Protocol.Frame(
                    TYPE_ACK, identity, frame.src,
                    Jl1Protocol.encodeAckPayload(frame.msgId,
                            bitmap, null, 255));
            ack.sessionId = frame.sessionId;
            sender.send(Jl1Protocol.encodeFrame(ack), TYPE_ACK,
                    frame.src, frame.msgId, -1);
            // ACKs are fire-and-forget; no timer to start.
        }
    }

    // ------------------------------------------------ session

    /**
     * Visitor session state: chosen gateway, server link id
     * and the one pending operation. The host fetches the
     * grant, sends the request JSON through Transport, and
     * on a response first verifies the exact wire bytes via
     * HTTPS, then {@link #applyVerified(Response)}.
     */
    public static final class Session {
        public String gateway = "";
        public String link = "";
        public String prompt = "BULLETINS >";
        public boolean more;
        public boolean connected;

        private String pendingRequest = "";
        private String pendingOperation = "";
        private long pendingSinceMs;

        public boolean pending() {
            return !pendingRequest.isEmpty();
        }

        public String pendingOperation() {
            return pendingOperation;
        }

        public void beginPending(String request,
                                 String operation,
                                 long nowMs) {
            pendingRequest = request == null ? "" : request;
            pendingOperation = operation == null ? ""
                    : operation;
            pendingSinceMs = nowMs;
        }

        public void clearPending() {
            pendingRequest = "";
            pendingOperation = "";
            pendingSinceMs = 0;
        }

        public boolean pendingTimedOut(long nowMs) {
            return pending()
                    && nowMs - pendingSinceMs
                            > OPERATION_TIMEOUT_MS;
        }

        /**
         * True when this response belongs to the pending
         * operation from the chosen gateway and may go to
         * receipt verification. Anything else is ignored.
         */
        public boolean accepts(String from, Response r) {
            return r != null && pending()
                    && r.request.equals(pendingRequest)
                    && Jl1Protocol.identityMatches(gateway, from);
        }

        /**
         * Apply a receipt-verified response. Error responses
         * keep the link (Studio parity); closed ends it.
         */
        public void applyVerified(Response r) {
            clearPending();
            if (r.error) return;
            prompt = r.prompt.isEmpty() ? prompt : r.prompt;
            more = r.more;
            if (r.closed) {
                connected = false;
                link = "";
                more = false;
            } else {
                connected = true;
                link = r.link;
            }
        }

        /** Shared terminal state vocabulary (BbsLink.State). */
        public BbsLink.State state(boolean timedOut) {
            return BbsLink.state(connected, pending(),
                    "connect".equals(pendingOperation),
                    timedOut);
        }

        /** Forget link + pending (stop, mode/identity change). */
        public void reset() {
            clearPending();
            connected = false;
            link = "";
            more = false;
            prompt = "BULLETINS >";
        }
    }
}
