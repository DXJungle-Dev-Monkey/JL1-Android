// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * BBS terminal status LEDs (v0.2.43-test, DX Jungle —
 * dxjungle.nl): derives the one-screen terminal's LED row
 * from states the app genuinely knows — Bluetooth link to
 * the Monkey Talkie, BBS-frame firmware capability, the
 * public-room session, gateway contact (WELCOME / verified
 * reply received) and real TX/RX activity timestamps.
 * Nothing here invents a state: an LED is only lit when
 * its input fact is true. Pure functions, host-tested;
 * MainActivity feeds live values in and paints the result.
 *
 * The BBS itself runs on a Jungle PC / offgrid gateway
 * station (server side is not this app); app + radio are
 * only the on-air terminal client.
 */
public final class BbsTerminalState {

    /** How long TX/RX LEDs stay lit after activity. */
    public static final long ACTIVITY_MS = 4000L;

    public enum Led { OFF, WAIT, ON, BAD }

    /** The five terminal LEDs, in display order. */
    public static final class Leds {
        public final Led radio;    // BT link to the radio
        public final Led gateway;  // gateway heard/answered
        public final Led session;  // connected session
        public final Led tx;       // transmitting / queued
        public final Led rx;       // reply received recently

        Leds(Led radio, Led gateway, Led session,
             Led tx, Led rx) {
            this.radio = radio;
            this.gateway = gateway;
            this.session = session;
            this.tx = tx;
            this.rx = rx;
        }
    }

    private BbsTerminalState() { }

    /**
     * @param btReady        Bluetooth link ready (HELLO done)
     * @param hasBbsCaps     firmware advertises BBS frames
     * @param connecting     CONNECT sent, no WELCOME yet
     * @param connected      session connected (WELCOME seen
     *                       or legacy session established)
     * @param gatewayHeard   a gateway reply was received for
     *                       this visit (welcome/resp/verified)
     * @param commandPending a command waits for its reply
     * @param txOutcome      BbsRadio.TX_OUTCOME_* of the last
     *                       outbound fragment, or UNKNOWN
     * @param lastTxAtMs     last outbound BBS activity, 0 =
     *                       never this visit
     * @param lastRxAtMs     last gateway reply received,
     *                       0 = never this visit
     * @param nowMs          current time
     */
    public static Leds leds(boolean btReady,
                            boolean hasBbsCaps,
                            boolean connecting,
                            boolean connected,
                            boolean gatewayHeard,
                            boolean commandPending,
                            int txOutcome,
                            long lastTxAtMs,
                            long lastRxAtMs,
                            long nowMs) {
        Led radio = !btReady ? Led.OFF
                : hasBbsCaps ? Led.ON : Led.BAD;
        Led gateway = connected || gatewayHeard ? Led.ON
                : connecting ? Led.WAIT : Led.OFF;
        Led session = connected ? Led.ON
                : connecting ? Led.WAIT : Led.OFF;
        boolean txBad = txOutcome
                == BbsRadio.TX_OUTCOME_REFUSED
                || txOutcome
                == BbsRadio.TX_OUTCOME_FAILED_IN_RADIO
                || txOutcome == BbsRadio.TX_OUTCOME_GARBLED;
        boolean txActive = commandPending || connecting
                || txOutcome == BbsRadio.TX_OUTCOME_SENDING
                || txOutcome == BbsRadio.TX_OUTCOME_ACCEPTED
                || recent(lastTxAtMs, nowMs);
        Led tx = txBad && recent(lastTxAtMs, nowMs)
                ? Led.BAD
                : txActive ? Led.ON : Led.OFF;
        Led rx = recent(lastRxAtMs, nowMs)
                ? Led.ON : Led.OFF;
        return new Leds(radio, gateway, session, tx, rx);
    }

    private static boolean recent(long atMs, long nowMs) {
        return atMs > 0 && nowMs >= atMs
                && nowMs - atMs <= ACTIVITY_MS;
    }

    /**
     * Normalise a typed terminal command for the radio room:
     * trims, upper-cases the command word only (POST text
     * keeps its case), and maps the friendly aliases the
     * operator asked for onto the EXISTING public1 commands
     * — LOGIN/CONNECT are handled by the connect button, so
     * here they pass through as CONNECT for the caller to
     * route; QUIT/EXIT become BYE, LS becomes LIST. No new
     * server commands are invented.
     */
    public static String normaliseCommand(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        int split = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                split = i;
                break;
            }
        }
        String word = (split < 0 ? trimmed
                : trimmed.substring(0, split))
                .toUpperCase(java.util.Locale.ROOT);
        String rest = split < 0 ? ""
                : trimmed.substring(split).trim();
        if (word.equals("QUIT") || word.equals("EXIT")
                || word.equals("Q")) {
            word = "BYE";
        } else if (word.equals("LS")) {
            word = "LIST";
        } else if (word.equals("LOGIN")) {
            word = "CONNECT";
        }
        return rest.isEmpty() ? word : word + " " + rest;
    }

    /** True when the command means "connect" (no login). */
    public static boolean isConnectCommand(String normalised) {
        return "CONNECT".equals(normalised);
    }

    // ---- Connect stages (v0.2.43-test) ----
    // Field feedback: CONNECT did not show what it was
    // doing. Every stage below is a real transition in the
    // existing client (queued in the app, handed to the
    // radio, on air waiting, gateway ACK fragment, WELCOME,
    // refused/failed, timeout) — never invented progress.
    public enum ConnectStage {
        IDLE, QUEUED, HANDING, WAITING, ACKED,
        WELCOME, FAILED, TIMEOUT, CANCELLED
    }

    /** One honest terminal/status line for a stage. */
    public static String connectStageLine(
            ConnectStage stage, String gateway,
            String identity, long elapsedMs) {
        long sec = Math.max(0, elapsedMs) / 1000;
        String gw = gateway == null || gateway.isEmpty()
                ? "gateway" : gateway;
        switch (stage) {
            case QUEUED:
                return "→ CONNECT queued for " + gw
                        + " via your Monkey Talkie…";
            case HANDING:
                return "→ CONNECT handed to the radio, "
                        + "keying up… (" + sec + " s)";
            case WAITING:
                return "⏳ CONNECT on air — waiting for "
                        + "gateway " + gw + "… (" + sec
                        + " s)";
            case ACKED:
                return "✓ Gateway " + gw + " ACKed — "
                        + "waiting for WELCOME… (" + sec
                        + " s)";
            case WELCOME:
                return "✓ WELCOME — connected"
                        + (identity == null
                                || identity.isEmpty()
                                ? "" : " as " + identity)
                        + " via " + gw;
            case FAILED:
                return "✗ CONNECT failed — see the line "
                        + "above; gateway on, same "
                        + "frequency, ENC off?";
            case TIMEOUT:
                return "✗ No answer from gateway " + gw
                        + " after " + sec + " s — is the "
                        + "gateway on and in range?";
            case CANCELLED:
                return "✕ CONNECT cancelled";
            default:
                return "";
        }
    }

    /** Connect attempt still running (button shows busy)? */
    public static boolean connectBusy(ConnectStage stage) {
        return stage == ConnectStage.QUEUED
                || stage == ConnectStage.HANDING
                || stage == ConnectStage.WAITING
                || stage == ConnectStage.ACKED;
    }

    // ---- + options state (v0.2.43-test) ----
    // The composer + menu (chat-style) carries the BBS
    // commands. An option is only enabled when it can
    // really run; the hint says why not, so nothing looks
    // dead. Radio room: CONNECT needs the BT radio,
    // session commands need a live session, MORE needs
    // the gateway's more-flag, BYE doubles as cancel
    // while connecting. Internet: commands need login.
    public static boolean optionEnabled(
            String option, boolean internetRoute,
            boolean btReady, boolean connecting,
            boolean connected, boolean pending,
            boolean more, boolean loggedIn) {
        if (option == null) return false;
        if ("CLEAR".equals(option)
                || "SETTINGS".equals(option)
                || "ROUTE".equals(option)) {
            return true;
        }
        if (internetRoute) {
            if ("CONNECT".equals(option)) return !pending;
            if ("BYE".equals(option)) return loggedIn;
            return loggedIn && !pending;
        }
        switch (option) {
            case "CONNECT":
                return btReady && !connecting && !connected;
            case "BYE":
                return connected || connecting;
            case "MORE":
                return connected && !pending && more;
            case "LIST": case "READ": case "POST":
            case "HELP":
                return connected && !pending;
            default:
                return false;
        }
    }

    /** Why an option is off ("" when it can run). */
    public static String optionHint(
            String option, boolean internetRoute,
            boolean btReady, boolean connecting,
            boolean connected, boolean pending,
            boolean more, boolean loggedIn) {
        if (optionEnabled(option, internetRoute, btReady,
                connecting, connected, pending, more,
                loggedIn)) {
            return "";
        }
        if (internetRoute) {
            return pending ? "busy…" : "log in first";
        }
        if (!btReady) return "connect the Monkey Talkie";
        if (connecting) return "connecting…";
        if (pending) return "waiting for reply…";
        if ("MORE".equals(option) && connected) {
            return "no more output";
        }
        if (connected) return "";
        return "connect first";
    }

    // ---- Debug lines (v0.2.44-test) ----
    /**
     * One debug line for the terminal: time, route and
     * event, recognisable and copyable so the operator
     * can compare app behaviour with the gateway side.
     * Secrets are stripped by {@link #sanitizeDebug} —
     * a password or grant token must never reach the
     * terminal, however the event was built.
     */
    public static String debugLine(String time, String route,
                                   String event) {
        return "· [" + (time == null ? "--:--:--" : time)
                + "] dbg " + (route == null ? "?" : route)
                + " " + sanitizeDebug(event);
    }

    /** Strip password/token values from a debug event. */
    public static String sanitizeDebug(String event) {
        if (event == null) return "";
        String out = event;
        out = out.replaceAll(
                "(?i)(password|passwd|pwd|token|secret)"
                        + "(\\s*[:=]\\s*)\\S+",
                "$1$2***");
        out = out.replaceAll(
                "(?i)\"token\"\\s*:\\s*\"[^\"]*\"",
                "\"token\":\"***\"");
        return out;
    }
}
