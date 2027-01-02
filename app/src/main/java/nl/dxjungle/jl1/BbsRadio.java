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
    /**
     * Fragment cap on a small-MTU link (field 2026-12-26:
     * MTU 23, a 64-byte fragment = ~86-byte link frame
     * garbled over Bluetooth on every attempt, radio queued
     * nothing; smaller chat frames worked). 32-byte
     * fragments keep the link frame ~54 bytes; the gateway
     * accepts any fragment size.
     */
    public static final int MAX_FRAGMENT_BT_SMALL_MTU = 32;

    /** BBS fragment size for the negotiated BLE MTU. */
    public static int fragmentSizeForMtu(int mtu) {
        return mtu < 100 ? MAX_FRAGMENT_BT_SMALL_MTU
                : MAX_FRAGMENT_BT;
    }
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

    // ------------------------------------------------ TX honesty
    //
    // Field lesson (v0.2.27): "Connecting · Public room" +
    // "Radio delivery unconfirmed" told the operator
    // nothing — the radio never visibly keyed, yet the app
    // sounded as if something had gone on air. Link
    // STATUS_OK for a sub-op 5 frame only means the radio
    // accepted the frame into its TX queue; it is NOT proof
    // of RF transmission. These pure builders keep the
    // stages apart in status + terminal: handing to radio /
    // queue accepted / radio tx-status (STATUS append byte:
    // 0 idle, 1 sending, 2 sent ok, 3 failed-dropped,
    // 4 acked, absent on older firmware) / refused
    // with reason / gateway ACK (0xD) / retries exhausted.
    // ARQ itself is unchanged (stop-and-wait, MAX_ATTEMPTS x
    // ACK_TIMEOUT_MS per fragment).

    /** No radio outcome seen yet for this attempt. */
    public static final int TX_OUTCOME_UNKNOWN = -1;
    /** Radio accepted the frame into its TX queue. */
    public static final int TX_OUTCOME_ACCEPTED = 0;
    /** Radio refused the frame; nothing was queued. */
    public static final int TX_OUTCOME_REFUSED = 1;
    /** Radio tx-status 2: TX sent OK. */
    public static final int TX_OUTCOME_SENT_OK = 2;
    /** Radio tx-status 3: TX failed/dropped in the radio. */
    public static final int TX_OUTCOME_FAILED_IN_RADIO = 3;
    /** Radio tx-status 1: sending. */
    public static final int TX_OUTCOME_SENDING = 4;
    /** Radio tx-status 0: idle (not keying). */
    public static final int TX_OUTCOME_IDLE = 5;
    /** Radio tx-status 4: gateway ACK seen by the radio. */
    public static final int TX_OUTCOME_ACKED = 6;
    /** Frame garbled over Bluetooth (bad-frame 0x80):
     *  the radio queued nothing, nothing was transmitted. */
    public static final int TX_OUTCOME_GARBLED = 7;

    /** "CONNECT fragment 1/2 · attempt 1/4" */
    public static String txFragmentLabel(String label,
                                         int fragIndex,
                                         int fragCount,
                                         int attempt,
                                         int maxAttempts) {
        return (label == null || label.isEmpty()
                ? "BBS" : label)
                + " fragment " + (fragIndex + 1) + "/"
                + Math.max(1, fragCount)
                + " · attempt " + attempt + "/"
                + maxAttempts;
    }

    /** Frame is being handed to the radio; not on air. */
    public static String txHandingText(String label,
                                       int fragIndex,
                                       int fragCount,
                                       int attempt,
                                       int maxAttempts,
                                       String gateway) {
        return txFragmentLabel(label, fragIndex, fragCount,
                attempt, maxAttempts)
                + ": handing frame to radio for gateway "
                + gateway + " — not on air yet";
    }

    /**
     * Link STATUS_OK: queue acceptance only, RF unproven.
     * This is the exact point the old UI overstated.
     */
    public static String txAcceptedText(String label,
                                        int fragIndex,
                                        int fragCount,
                                        int attempt,
                                        int maxAttempts,
                                        String gateway) {
        return txFragmentLabel(label, fragIndex, fragCount,
                attempt, maxAttempts)
                + ": radio accepted frame into its TX queue"
                + " — RF transmission not confirmed yet;"
                + " waiting for gateway ACK (0xD) from "
                + gateway;
    }

    /** Radio refused the frame, with its reason. */
    public static String txRefusedText(String label,
                                       int fragIndex,
                                       int fragCount,
                                       int attempt,
                                       int maxAttempts,
                                       String reason) {
        String why = reason == null || reason.trim().isEmpty()
                ? "no reason given" : reason.trim();
        return txFragmentLabel(label, fragIndex, fragCount,
                attempt, maxAttempts)
                + ": radio refused BBS frame (" + why
                + ") — nothing was queued"
                + (attempt < maxAttempts
                        ? "; retrying shortly"
                        : "; no attempts left");
    }

    /**
     * One radio tx-status reading (STATUS append byte
     * 0/1/2/3) for the fragment in flight.
     */
    public static String txStatusText(String label,
                                      int fragIndex,
                                      int fragCount,
                                      int attempt,
                                      int maxAttempts,
                                      String gateway,
                                      int txStatus) {
        String head = txFragmentLabel(label, fragIndex,
                fragCount, attempt, maxAttempts) + ": ";
        switch (txStatus) {
            case 1:
                return head + "radio is sending"
                        + " (tx-status 1) — waiting for"
                        + " gateway ACK (0xD) from " + gateway;
            case 2:
                return head + "radio reports TX sent OK"
                        + " (tx-status 2) — waiting for"
                        + " gateway ACK (0xD) from " + gateway;
            case 3:
                return head + "radio reports TX failed/"
                        + "dropped in the radio (tx-status 3)"
                        + " — no gateway ACK expected"
                        + (attempt < maxAttempts
                                ? "; ARQ retry follows at the"
                                        + " ACK timeout"
                                : "; no attempts left");
            case 4:
                return head + "radio reports gateway ACK"
                        + " received (tx-status 4) — waiting"
                        + " for the gateway reply from "
                        + gateway;
            case 0:
                return head + "radio TX idle (tx-status 0)"
                        + " — frame was accepted but the radio"
                        + " is not keying; waiting for gateway"
                        + " ACK (0xD) from " + gateway;
            default:
                return head + "radio tx-status " + txStatus
                        + " (unknown value) — waiting for"
                        + " gateway ACK (0xD) from " + gateway;
        }
    }

    /** Older firmware: no tx-status byte to read. */
    public static String txStatusUnknownText(String label,
                                             int fragIndex,
                                             int fragCount,
                                             int attempt,
                                             int maxAttempts,
                                             String gateway) {
        return txFragmentLabel(label, fragIndex, fragCount,
                attempt, maxAttempts)
                + ": radio firmware does not report tx-status"
                + " yet — queue acceptance is all the app can"
                + " see; waiting for gateway ACK (0xD) from "
                + gateway;
    }

    /** Fragment ACKed by the gateway (0xD received). */
    public static String txAckFragmentText(String label,
                                           int fragIndex,
                                           int fragCount,
                                           String gateway) {
        return (label == null || label.isEmpty()
                ? "BBS" : label)
                + " fragment " + (fragIndex + 1) + "/"
                + Math.max(1, fragCount)
                + " ACKed by gateway " + gateway + " (0xD)"
                + (fragIndex < fragCount - 1
                        ? " — sending next fragment"
                        : " — all fragments ACKed, waiting"
                                + " for the gateway reply");
    }

    /**
     * Retries exhausted: say what the radio did, that no
     * ACK (0xD) came, and the likely gateway-side causes —
     * never the old vague "delivery unconfirmed".
     * {@code outcome} is a TX_OUTCOME_* value for the last
     * attempt; {@code reason} is the refusal reason when
     * refused.
     */
    public static String txDeliveryFailedText(
            String label, int fragIndex, int fragCount,
            int attempts, String gateway,
            boolean publicRoom, int outcome, String reason) {
        String head = (label == null || label.isEmpty()
                ? "BBS" : label)
                + " fragment " + (fragIndex + 1) + "/"
                + Math.max(1, fragCount) + " ";
        String noAck = "no ACK (0xD) from gateway "
                + gateway + " after " + attempts
                + " attempt" + (attempts == 1 ? "" : "s");
        boolean connect = label != null
                && label.startsWith("CONNECT");
        String again = connect
                ? "tap Connect again"
                : "check the room (LIST) before sending"
                        + " again";
        String gatewaySide = publicRoom
                ? "gateway may not support the public room"
                        + " (public1) yet, or does not hear"
                        + " the radio"
                : "gateway may not hear the radio, or may"
                        + " not answer BBS frames";
        switch (outcome) {
            case TX_OUTCOME_REFUSED: {
                String why = reason == null
                        || reason.trim().isEmpty()
                        ? "no reason given" : reason.trim();
                return head + "was refused by the radio ("
                        + why + ") — nothing went on air, "
                        + gateway + " never saw it (" + noAck
                        + "). Check radio/BT/firmware, then "
                        + again + ".";
            }
            case TX_OUTCOME_FAILED_IN_RADIO:
                return head + "was accepted by the radio but"
                        + " TX failed/dropped in the radio"
                        + " (tx-status 3), and " + noAck
                        + ". Check the radio TX path/"
                        + "frequency, then " + again + ".";
            case TX_OUTCOME_SENT_OK:
                return head + "was sent by the radio"
                        + " (tx-status 2) but " + noAck
                        + " — " + gatewaySide
                        + ". Check gateway/frequency, then "
                        + again + ".";
            case TX_OUTCOME_GARBLED:
                return head + "arrived garbled over Bluetooth"
                        + " (bad-frame 0x80) — the radio queued"
                        + " nothing and nothing was transmitted"
                        + " (" + noAck + "). Move closer to the"
                        + " radio or reconnect, then " + again
                        + ".";
            case TX_OUTCOME_ACKED:
                return head + "was acked according to the"
                        + " radio (tx-status 4) but the app saw"
                        + " " + noAck + " — the gateway reply"
                        + " may still arrive; " + gatewaySide
                        + ".";
            case TX_OUTCOME_SENDING:
                return head + "was accepted by the radio and"
                        + " tx-status last reported sending"
                        + " (1), but " + noAck
                        + " — RF transmission is not"
                        + " confirmed; " + gatewaySide + ".";
            case TX_OUTCOME_IDLE:
                return head + "was accepted by the radio but"
                        + " tx-status ended idle (0) without"
                        + " sent-ok (2) — and " + noAck
                        + "; " + gatewaySide + ".";
            default:
                return head + "was accepted by the radio"
                        + " (TX queue) but " + noAck
                        + " — RF transmission is not confirmed"
                        + " (this firmware reports no"
                        + " tx-status); " + gatewaySide + ".";
        }
    }

    /**
     * True when a delivery failure proves no gateway reply
     * can still arrive for a CONNECT, so the attempt may
     * end at once instead of sitting in "Connecting…"
     * until the session timeout: the frame was refused /
     * dropped in the radio, or a non-final fragment never
     * got ACKed (stop-and-wait: the rest was never sent,
     * the gateway only holds a partial CONNECT). A final
     * fragment that may have gone on air keeps waiting —
     * its ACK may simply be lost and WELCOME may follow.
     */
    public static boolean deliveryFailureEndsConnect(
            int fragIndex, int fragCount, int outcome) {
        return outcome == TX_OUTCOME_REFUSED
                || outcome == TX_OUTCOME_GARBLED
                || outcome == TX_OUTCOME_FAILED_IN_RADIO
                || fragIndex < fragCount - 1;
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

            /**
             * Retries exhausted on one fragment (v0.2.28):
             * which fragment, how many attempts. The default
             * keeps the plain onDelivery(false) contract;
             * hosts that override this get the detail (and
             * no second onDelivery call) so the status can
             * say exactly what never got ACKed.
             */
            default void onDeliveryFailed(int msgId,
                                          int fragIndex,
                                          int fragCount,
                                          int attempts) {
                onDelivery(msgId, false);
            }

            /** One fragment ACKed by the gateway (0xD). */
            default void onAckFragment(int msgId,
                                       int fragIndex,
                                       int fragCount) {
            }

            /**
             * A BBS frame arrived but was ignored, with the
             * exact reason (v0.2.45-test field debug: tells
             * "received but dropped" apart from "nothing
             * received at all" in the terminal).
             */
            default void onIgnored(String reason) {
            }

            /**
             * One inbound data fragment stored (v0.2.48-test
             * field debug: a WELCOME the radio ACKed but the
             * app never showed must be visible fragment by
             * fragment, or its absence proves the frames
             * never crossed the Bluetooth link intact).
             */
            default void onRxFragment(String from, int type,
                                      int msgId, int fragIndex,
                                      int fragCount, int bytes,
                                      int have) {
            }

            /** Inbound fragments reassembled whole. */
            default void onReassembled(String from, int type,
                                       int msgId, int bytes) {
            }

            /**
             * A gateway 0xC fragment arrived while our last
             * request fragment was still un-ACKed (field
             * 2027-01-01): the gateway can only answer after
             * reassembling the whole request, so the response
             * itself proves delivery. Retransmission stops;
             * the host logs it and waits for the reply.
             */
            default void onImplicitAck(int msgId,
                                       int fragIndex,
                                       int fragCount,
                                       String from) {
            }

            /**
             * Gateway traffic (0xC/0xD) heard while a fragment
             * awaits its ACK, but not an implicit ACK (e.g. an
             * older response): the ACK timer was reset so we
             * never retransmit into a gateway that is
             * demonstrably transmitting (half-duplex).
             */
            default void onGatewayActivity(String from,
                                           int type) {
            }

            /**
             * Reassembly progress with the exact missing
             * fragment numbers (1-based CSV, "" = none), so a
             * WELCOME whose first fragments were missed is
             * visible as have/missing, not a silent wait.
             * Only received fragments are ACKed (bitmap), so
             * the gateway retries exactly the missing ones.
             */
            default void onRxProgress(String from, int type,
                                      int msgId, int have,
                                      int fragCount,
                                      String missing) {
            }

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
        private int rxBbsFrames;
        private int rxIgnoredFrames;

        // Outbound (one message, window 1).
        private int outMsgId = -1;
        private String outDst = "";
        private int outType;
        private byte[][] outFragments;
        private int outIndex;
        private int outAttempt; // attempts sent for outIndex
        private long outSentAt; // 0 = queued, not yet on air
        private boolean outWaitingTx;
        // Earliest time the next fragment may go out. After a
        // gateway ACK we pace the next fragment (field
        // 2027-01-01: fragment 2 needed 4 attempts -- the
        // gateway radio's VOX hang / RX suppression after its
        // ACK transmission clipped the next fragment's
        // preamble). tick() releases it.
        private long outReadyAt;
        static final long INTER_FRAGMENT_PACE_MS = 1200;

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
        // Response keys (src|type|msgId) already known when
        // the current request was queued: completed or still
        // reassembling. A 0xC carrying one of these keys is a
        // replay/duplicate of an OLDER answer (field
        // 2027-01-01: firmware replayed a WELCOME fragment
        // while LIST fragment 2 awaited its ACK; treating it
        // as an implicit ACK deadlocked both sides). Only a
        // genuinely new response key proves delivery.
        private final java.util.Set<String> knownResponses =
                new java.util.HashSet<String>();
        private final java.util.Set<String> replayLogged =
                new java.util.HashSet<String>();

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

        /** BBS frames fed to receive() so far. */
        public int rxBbsFrames() { return rxBbsFrames; }

        /** Of those, how many were ignored (see onIgnored). */
        public int rxIgnoredFrames() { return rxIgnoredFrames; }

        private void ignored(String reason) {
            rxIgnoredFrames++;
            if (events != null) events.onIgnored(reason);
        }

        /** Drop outbound state without a delivery event. */
        public void cancel() {
            outMsgId = -1;
            outFragments = null;
            outWaitingTx = false;
            outReadyAt = 0;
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
            knownResponses.clear();
            replayLogged.clear();
            knownResponses.addAll(inbound.keySet());
            knownResponses.addAll(completed.keySet());
            int msgId = nextMsgId;
            nextMsgId = (nextMsgId + 1) & 0xffff;
            if (nextMsgId == 0) nextMsgId = 1;
            outMsgId = msgId;
            outDst = target;
            outType = type;
            outFragments = fragments;
            outIndex = 0;
            outAttempt = 0;
            outReadyAt = 0;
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
            if (busy() && outReadyAt > 0 && now >= outReadyAt) {
                outReadyAt = 0;
                transmitCurrent(false);
            }
            if (busy() && !outWaitingTx && outReadyAt == 0
                    && now - outSentAt > ACK_TIMEOUT_MS) {
                if (outAttempt >= MAX_ATTEMPTS) {
                    int msgId = outMsgId;
                    int fragIndex = outIndex;
                    int fragCount = outFragments.length;
                    int attempts = outAttempt;
                    cancel();
                    if (events != null) {
                        events.onDeliveryFailed(msgId,
                                fragIndex, fragCount,
                                attempts);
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
                if (bytes != null && bytes.length > 2
                        && (bytes[2] & 0x0f) >= 0xb
                        && (bytes[2] & 0x0f) <= 0xd) {
                    rxBbsFrames++;
                    ignored("RX BBS frame ignored: "
                            + "undecodable (CRC/identity/"
                            + "length), bytes="
                            + bytes.length);
                }
                return false;
            }
            rxBbsFrames++;
            // Preserve the full header + raw ext-trailer
            // (gateway/session-binding/role TLVs ride along
            // untouched); fragments below are core bytes.
            lastInboundHeader = BbsLink.Header.of(frame);
            if (Jl1Protocol.sameStation(frame.src, identity)) {
                ignored("RX BBS type=0x"
                        + Integer.toHexString(frame.type)
                        + " ignored: own echo src="
                        + frame.src);
                return true; // own echo (exact station)
            }
            // Addressed to me: exact CALL-SSID, or the bare
            // call as legacy alias for my handheld identity.
            // Another SSID of my call is another station.
            if (!Jl1Protocol.addressedTo(frame.dst, identity)) {
                ignored("RX BBS type=0x"
                        + Integer.toHexString(frame.type)
                        + " ignored: dst=" + frame.dst
                        + " is not me (" + identity + ")");
                return true;
            }
            if (Jl1Protocol.isBroadcastIdentity(frame.src)) {
                ignored("RX BBS ignored: broadcast src");
                return true;
            }
            if ((frame.flags
                    & Jl1Protocol.FLAG_ENCRYPTED) != 0) {
                ignored("RX BBS ignored: ENC flag set "
                        + "(BBS is public-only)");
                return true; // BBS is public-only, ENC off
            }
            if (frame.type == TYPE_ACK) {
                noteGatewayActivity(frame);
                handleAck(frame);
                return true;
            }
            if (frame.type == TYPE_RESPONSE) {
                noteGatewayActivity(frame);
                maybeImplicitAck(frame);
            }
            byte[] core = frame.corePayload();
            if (core.length > MAX_FRAGMENT
                    || frame.fragCount > MAX_FRAGMENTS) {
                ignored("RX BBS type=0x"
                        + Integer.toHexString(frame.type)
                        + " ignored: fragment too large ("
                        + core.length + " bytes, fragCount "
                        + frame.fragCount + ")");
                return true;
            }
            String key = frame.src + "|" + frame.type + "|"
                    + frame.msgId;
            if (completed.containsKey(key)) {
                ignored("RX BBS type=0x"
                        + Integer.toHexString(frame.type)
                        + " fragment " + (frame.fragIndex + 1)
                        + "/" + frame.fragCount
                        + " ignored: duplicate of completed"
                        + " msgId " + frame.msgId
                        + " (re-ACKed)");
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
                ignored("RX BBS type=0x"
                        + Integer.toHexString(frame.type)
                        + " ignored: fragment shape changed"
                        + " mid-message (msgId " + frame.msgId
                        + ", was " + part.fragCount
                        + " fragments, now "
                        + frame.fragCount + ")");
                return true;
            }
            part.fragments.put(
                    Integer.valueOf(frame.fragIndex), core);
            part.updatedAt = now();
            if (events != null) {
                events.onRxFragment(frame.src, frame.type,
                        frame.msgId, frame.fragIndex,
                        frame.fragCount, core.length,
                        part.fragments.size());
            }
            int bitmap = 0;
            for (Integer index : part.fragments.keySet()) {
                bitmap |= 1 << index.intValue();
            }
            if (events != null) {
                StringBuilder missing = new StringBuilder();
                for (int i = 0; i < part.fragCount; i++) {
                    if (!part.fragments.containsKey(
                            Integer.valueOf(i))) {
                        if (missing.length() > 0) {
                            missing.append(',');
                        }
                        missing.append(i + 1);
                    }
                }
                events.onRxProgress(frame.src, frame.type,
                        frame.msgId, part.fragments.size(),
                        part.fragCount, missing.toString());
            }
            // ACK bitmap covers only fragments actually held:
            // the gateway retries exactly the missing ones.
            sendAck(frame, bitmap);
            if (part.fragments.size() == part.fragCount) {
                int total = 0;
                for (byte[] fragment
                        : part.fragments.values()) {
                    total += fragment.length;
                }
                inbound.remove(key);
                if (total > MAX_MESSAGE_BYTES) {
                    ignored("RX BBS type=0x"
                            + Integer.toHexString(frame.type)
                            + " ignored: reassembled message"
                            + " too large (" + total
                            + " bytes, max "
                            + MAX_MESSAGE_BYTES + ")");
                    return true;
                }
                if (events != null) {
                    events.onReassembled(frame.src,
                            frame.type, frame.msgId, total);
                }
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

        /**
         * Gateway heard transmitting while we await an ACK:
         * reset the ACK timer (unless the frame is the ACK
         * itself, handled by handleAck) so a retransmission
         * never collides with the gateway's own transmission.
         */
        private void noteGatewayActivity(
                Jl1Protocol.Frame frame) {
            if (!busy() || outWaitingTx) return;
            if (!Jl1Protocol.identityMatches(outDst, frame.src)) {
                return;
            }
            if (frame.type == TYPE_RESPONSE
                    && outType == TYPE_REQUEST
                    && outIndex >= outFragments.length - 1) {
                return;  // implicit ACK path below
            }
            // 0xD also counts: even an ACK whose bitmap does
            // not advance us proves the gateway is on air.
            outSentAt = now();
            if (events != null) {
                events.onGatewayActivity(frame.src, frame.type);
            }
        }

        /**
         * 0xC from the gateway while our final request
         * fragment is un-ACKed = implicit ACK (see Events).
         * Only the final fragment qualifies: stop-and-wait
         * means the gateway cannot hold later fragments, so
         * a response arriving earlier must belong to an
         * older request and must not cancel this one.
         */
        private void maybeImplicitAck(Jl1Protocol.Frame frame) {
            if (!busy() || outType != TYPE_REQUEST) return;
            if (outIndex < outFragments.length - 1) return;
            if (!Jl1Protocol.identityMatches(outDst, frame.src)) {
                return;
            }
            String key = frame.src + "|" + frame.type + "|"
                    + frame.msgId;
            if (completed.containsKey(key)
                    || knownResponses.contains(key)) {
                // Replay/duplicate of an older answer, not
                // proof the gateway holds this request:
                // keep retransmitting (the duplicate itself
                // is re-ACKed by the reassembly path below).
                if (replayLogged.add(key)) {
                    ignored("RX BBS response msgId "
                            + frame.msgId + " fragment "
                            + (frame.fragIndex + 1) + "/"
                            + frame.fragCount
                            + " is a replay/duplicate of an"
                            + " older answer -- not an"
                            + " implicit ACK, retransmission"
                            + " continues");
                }
                return;
            }
            int msgId = outMsgId;
            int fragIndex = outIndex;
            int fragCount = outFragments.length;
            cancel();
            if (events != null) {
                events.onImplicitAck(msgId, fragIndex, fragCount,
                        frame.src);
                events.onDelivery(msgId, true);
            }
        }

        private void handleAck(Jl1Protocol.Frame frame) {
            // ACK source bare-call tolerant: sent to the bare
            // gateway call, ACK from its SSID station counts.
            if (!busy()) {
                ignored("RX BBS ACK (0xD) from " + frame.src
                        + " ignored: no outbound message "
                        + "waiting");
                return;
            }
            if (!Jl1Protocol.identityMatches(
                    outDst, frame.src)) {
                ignored("RX BBS ACK (0xD) ignored: src="
                        + frame.src + " does not match "
                        + "gateway " + outDst);
                return;
            }
            byte[] core = frame.corePayload();
            Jl1Protocol.AckPayload ack =
                    Jl1Protocol.decodeAckPayload(core);
            if (ack == null) {
                ignored("RX BBS ACK (0xD) from " + frame.src
                        + " ignored: ACK payload too short ("
                        + core.length + " bytes, need 8)");
                return;
            }
            // Spec layout is big-endian (PROTOCOL.md ACK
            // payload). Field 2026-12-31: gateway ACKed every
            // CONNECT fragment yet the app never advanced --
            // accept an unambiguous byte-swapped (little-
            // endian) ackFor/bitmap too, and say so, so a
            // gateway encoder bug cannot wedge the room.
            int ackFor = ack.msgId;
            int bitmap = ack.bitmap;
            boolean swapped = false;
            if (ackFor != outMsgId) {
                int leMsg = ((core[1] & 0xff) << 8)
                        | (core[0] & 0xff);
                int leBitmap = (core[2] & 0xff)
                        | ((core[3] & 0xff) << 8)
                        | ((core[4] & 0xff) << 16)
                        | ((core[5] & 0xff) << 24);
                if (leMsg == outMsgId
                        && (leBitmap & (1 << outIndex)) != 0) {
                    ackFor = leMsg;
                    bitmap = leBitmap;
                    swapped = true;
                }
            }
            if (ackFor != outMsgId) {
                ignored("RX BBS ACK (0xD) from " + frame.src
                        + " ignored: ackFor=" + ack.msgId
                        + " (byte-swapped "
                        + (((core[1] & 0xff) << 8)
                                | (core[0] & 0xff))
                        + ") != waiting msgId " + outMsgId
                        + ", bitmap=0x"
                        + Integer.toHexString(ack.bitmap));
                return;
            }
            if ((bitmap & (1 << outIndex)) == 0) {
                ignored("RX BBS ACK (0xD) from " + frame.src
                        + " ignored: bitmap=0x"
                        + Integer.toHexString(bitmap)
                        + " has no bit " + outIndex
                        + " for msgId " + outMsgId);
                return;
            }
            if (swapped && events != null) {
                events.onIgnored("RX BBS ACK (0xD) from "
                        + frame.src + " accepted: ackFor/"
                        + "bitmap were byte-swapped "
                        + "(little-endian); spec is "
                        + "big-endian -- gateway encoder "
                        + "should be fixed");
            }
            if (events != null) {
                events.onAckFragment(outMsgId, outIndex,
                        outFragments.length);
            }
            if (outIndex >= outFragments.length - 1) {
                int msgId = outMsgId;
                cancel();
                if (events != null) {
                    events.onDelivery(msgId, true);
                }
            } else {
                outIndex++;
                outAttempt = 0;
                // Pace: let the gateway radio drop VOX hang /
                // reopen RX before the next preamble arrives.
                outReadyAt = now() + INTER_FRAGMENT_PACE_MS;
                outWaitingTx = true;
                outSentAt = 0;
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
