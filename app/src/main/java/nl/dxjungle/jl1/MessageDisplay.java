package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What a chat bubble shows versus what went over the air.
 *
 * Long-standing DX Jungle wish: the UI suppresses system info and
 * shows only the message. Callsign + grid stay in the protocol
 * text (PSK Reporter and distance need them — see SendLocation),
 * but the bubble body is the clean message:
 *
 *   "CQ PD1XYZ-7 JO22NC"                     -> "CQ"
 *   "PD1XYZ-7 QRV VOICE JO22NC"              -> "QRV VOICE"
 *   "PD1XYZ QRV VOICE JO22NC 52.0907N 5.1214E" -> "QRV VOICE"
 *   "HELLO PD1XYZ JO22NC"                    -> "HELLO"
 *   "ACK PD1XYZ > 19XX01 msg 3"              -> (no bubble:
 *   the green check lands on the sent message, v0.2.15)
 *
 * The stripped callsign/grid/GPS are not lost: they are returned
 * here for the tap-for-details view. The wire format and PSK
 * reporting are untouched; this is display only.
 *
 * Cleaning follows the documented JL1 text conventions, nothing
 * more: the sender's callsign as first token (Quick Send) or
 * right after CQ/HELLO, and the location as last token(s)
 * (grid, optionally followed by a GPS pair). Genuine message
 * text is not mangled: a grid-like token mid-sentence stays, a
 * first token that is not the sender's callsign stays, and a
 * message that would become empty keeps its original text.
 *
 * Pure functions, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class MessageDisplay {
    private static final Pattern GRID6 =
            Pattern.compile("^[A-R]{2}[0-9]{2}[A-X]{2}$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern GRID4 =
            Pattern.compile("^[A-R]{2}[0-9]{2}$");
    private static final Pattern LAT =
            Pattern.compile("^[0-9]{1,2}(?:\\.[0-9]+)?[NS]$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern LON =
            Pattern.compile("^[0-9]{1,3}(?:\\.[0-9]+)?[EW]$",
                    Pattern.CASE_INSENSITIVE);

    /** Words a Quick Send template can start with (MainActivity). */
    private static final String[] TEMPLATE_STARTS = {
            "CQ", "QRV", "QSL", "ROGER", "PSE", "STANDBY", "CALL",
            "QSY", "SIGNAL", "REPORT", "ALL", "NEED", "QRT", "73",
            "BEER", "HELLO"
    };

    /** Clean bubble text plus the system info behind the tap. */
    public static final class Display {
        /** Bubble body: the message, nothing else. */
        public String text = "";
        /** Grid stripped from the text, upper case, or "". */
        public String grid = "";
        /** GPS pair stripped from the text ("52.0907N 5.1214E"), or "". */
        public String gps = "";
        /** True for a protocol ACK text (no own bubble). */
        public boolean ack;
    }

    private MessageDisplay() { }

    /** Clean bubble text for a message from {@code sender}. */
    public static String cleanText(String raw, String sender,
                                   boolean ack) {
        return display(raw, sender, ack).text;
    }

    /**
     * @param raw    message text as sent/received (system info in)
     * @param sender sender identity (callsign or identity@grid),
     *               may be ""/"?" when unknown
     * @param ack    true when this bubble is a protocol ACK
     */
    public static Display display(String raw, String sender,
                                  boolean ack) {
        Display d = new Display();
        String original = raw == null ? "" : raw.trim();
        if (original.isEmpty()) return d;
        // Firmware relay annotation "[via CALL h1]" is system
        // info, never message text (field 2026-12-28: it showed
        // raw in the row, grid and all, when a long log
        // message's continuation part carried it). Strip it
        // before tokenising so the trailing grid before it is
        // recognised as location too. The ↻ via detail is
        // shown separately by the caller.
        original = original.replaceFirst(
                "(?i)\\s*\\[\\s*via\\s+\\S+"
                        + "(?:\\s+h[0-9]{1,3})?\\s*\\]\\s*$",
                "").trim();
        if (original.isEmpty()) return d;
        if (ack) {
            // "ACK SRC > DST msg N" is pure system info; the
            // route lives in the details view.
            d.text = "ACK ✓";
            d.ack = true;
            return d;
        }
        List<String> tokens = new ArrayList<>();
        for (String t : original.split("\\s+")) tokens.add(t);
        boolean changed = false;

        // Own Quick Send over Bluetooth is marked with a star;
        // the template itself is the message.
        if (!tokens.isEmpty() && "★".equals(tokens.get(0))) {
            tokens.remove(0);
            changed = true;
        }
        // The acoustic CQ event prefixes "CQ: " to the CQ text,
        // which usually starts with CQ itself.
        if (!tokens.isEmpty() && "CQ:".equalsIgnoreCase(tokens.get(0))) {
            tokens.remove(0);
            changed = true;
            if (tokens.isEmpty() || !"CQ".equalsIgnoreCase(
                    stripPunctuation(tokens.get(0)))) {
                tokens.add(0, "CQ");
            }
        }

        // Trailing location: [grid] latN lonE, or just grid.
        // Only when something remains — a lone grid is a message.
        if (tokens.size() >= 3
                && LAT.matcher(stripPunctuation(
                        tokens.get(tokens.size() - 2))).matches()
                && LON.matcher(stripPunctuation(
                        tokens.get(tokens.size() - 1))).matches()) {
            d.gps = stripPunctuation(tokens.get(tokens.size() - 2))
                    + " " + stripPunctuation(tokens.get(tokens.size() - 1));
            tokens.remove(tokens.size() - 1);
            tokens.remove(tokens.size() - 1);
            changed = true;
            String grid = tokens.size() >= 2
                    ? gridToken(tokens.get(tokens.size() - 1)) : "";
            if (!grid.isEmpty()) {
                d.grid = grid;
                tokens.remove(tokens.size() - 1);
            }
        } else if (tokens.size() >= 2) {
            String grid = gridToken(tokens.get(tokens.size() - 1));
            if (!grid.isEmpty()) {
                d.grid = grid;
                tokens.remove(tokens.size() - 1);
                changed = true;
            }
        }

        // Same operator, any SSID: a text prefix PD1XYZ-7 is
        // system info also when the log names the sender by
        // the bare call (and vice versa).
        String senderCall = ChatRouting.baseCallsignOf(sender);
        boolean senderKnown = !senderCall.isEmpty()
                && !"?".equals(senderCall);

        // Leftover directed route "SRC > DST: text".
        if (tokens.size() >= 4 && ">".equals(tokens.get(1))
                && tokens.get(2).endsWith(":")
                && senderKnown
                && senderCall.equals(ChatRouting.baseCallsignOf(
                        stripPunctuation(tokens.get(0))))) {
            tokens.remove(0);
            tokens.remove(0);
            tokens.remove(0);
            changed = true;
        }

        // HELLO [callsign] [grid] [— info]: callsign/grid are
        // system info, the info part is the message.
        if (tokens.size() >= 2
                && "HELLO".equalsIgnoreCase(stripPunctuation(tokens.get(0)))) {
            String second = stripPunctuation(tokens.get(1));
            String grid = gridToken(tokens.get(1));
            if (!grid.isEmpty()) {
                if (d.grid.isEmpty()) d.grid = grid;
                tokens.remove(1);
                changed = true;
            } else if (isSenderToken(second, senderCall, senderKnown)
                    && tokens.size() >= 2) {
                noteIdentityGrid(d, second);
                tokens.remove(1);
                changed = true;
                if (tokens.size() >= 2) {
                    String g2 = gridToken(tokens.get(1));
                    if (!g2.isEmpty()) {
                        if (d.grid.isEmpty()) d.grid = g2;
                        tokens.remove(1);
                    }
                }
            }
        }

        // CQ [CQ …] [DE] callsign …: the callsign after CQ is
        // system info; "CQ" itself is the message.
        int cqEnd = 0;
        while (cqEnd < tokens.size()
                && "CQ".equalsIgnoreCase(stripPunctuation(tokens.get(cqEnd)))) {
            cqEnd++;
        }
        if (cqEnd > 0 && cqEnd < tokens.size()) {
            int at = cqEnd;
            if ("DE".equalsIgnoreCase(stripPunctuation(tokens.get(at)))
                    && at + 1 < tokens.size()
                    && isSenderToken(stripPunctuation(tokens.get(at + 1)),
                            senderCall, senderKnown)) {
                tokens.remove(at); // DE
                changed = true;
            }
            if (at < tokens.size()
                    && isSenderToken(stripPunctuation(tokens.get(at)),
                            senderCall, senderKnown)
                    && tokens.size() > 1) {
                noteIdentityGrid(d, stripPunctuation(tokens.get(at)));
                tokens.remove(at);
                changed = true;
            }
        }

        // Quick Send shape: sender callsign as first token.
        if (tokens.size() >= 2) {
            String first = stripPunctuation(tokens.get(0));
            boolean strip = senderKnown
                    && senderCall.equals(
                            ChatRouting.baseCallsignOf(first));
            if (!strip && !senderKnown && isCallsignLike(first)
                    && startsTemplate(tokens.get(1))) {
                // Sender unknown (should not happen on either
                // path): only strip when the rest is clearly a
                // Quick Send template, never free text.
                strip = true;
            }
            if (strip) {
                noteIdentityGrid(d, first);
                tokens.remove(0);
                changed = true;
                // Encrypted prefix shape (v0.2.21): callsign
                // then grid/GPS, then the words — the location
                // sits right after the callsign instead of at
                // the end. Strip it as system info too, keeping
                // the grid for the details view. Only when
                // words remain, so a lone location stays a
                // message.
                if (tokens.size() >= 3
                        && LAT.matcher(stripPunctuation(
                                tokens.get(0))).matches()
                        && LON.matcher(stripPunctuation(
                                tokens.get(1))).matches()) {
                    // "CALL 52.0907N 5.1214E words" (no grid)
                    d.gps = stripPunctuation(tokens.get(0)) + " "
                            + stripPunctuation(tokens.get(1));
                    tokens.remove(0);
                    tokens.remove(0);
                } else if (tokens.size() >= 2) {
                    String grid = gridToken(tokens.get(0));
                    if (!grid.isEmpty()) {
                        if (d.grid.isEmpty()) d.grid = grid;
                        tokens.remove(0);
                        if (tokens.size() >= 3
                                && LAT.matcher(stripPunctuation(
                                        tokens.get(0))).matches()
                                && LON.matcher(stripPunctuation(
                                        tokens.get(1))).matches()) {
                            d.gps = stripPunctuation(tokens.get(0))
                                    + " " + stripPunctuation(
                                            tokens.get(1));
                            tokens.remove(0);
                            tokens.remove(0);
                        }
                    }
                }
            }
        }

        if (tokens.isEmpty()) {
            // Never show an empty bubble for a real message.
            d.text = original;
            return d;
        }
        d.text = changed ? join(tokens) : original;
        return d;
    }

    /** Token is the sender (or, sender unknown, callsign-shaped). */
    private static boolean isSenderToken(String token, String senderCall,
                                         boolean senderKnown) {
        if (senderKnown) {
            return senderCall.equals(
                    ChatRouting.baseCallsignOf(token));
        }
        return isCallsignLike(token);
    }

    /**
     * Callsign-shaped: letters + a digit, e.g. PD1XYZ or 19XX01.
     * Only used when the sender is unknown, so free text that
     * merely mentions a station is never stripped when we know
     * who sent the message.
     */
    static boolean isCallsignLike(String token) {
        // SSID (PD1XYZ-7) is not part of the shape check, but
        // an out-of-range SSID (above 15) is not a callsign.
        if (Jl1Protocol.normalizeIdentity(token).isEmpty()
                && token != null && token.contains("-")) {
            return false;
        }
        String t = ChatRouting.baseCallsignOf(token);
        if (t.length() < 4 || t.length() > 10) return false;
        boolean letter = false, digit = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 'A' && c <= 'Z') letter = true;
            else if (c >= '0' && c <= '9') digit = true;
            else if (c != '/') return false;
        }
        return letter && digit;
    }

    private static boolean startsTemplate(String token) {
        String t = stripPunctuation(token).toUpperCase(Locale.US);
        for (String start : TEMPLATE_STARTS) {
            if (start.equals(t)) return true;
        }
        return false;
    }

    /** "PD1XYZ@JO22" carries its grid in the identity. */
    private static void noteIdentityGrid(Display d, String token) {
        if (!d.grid.isEmpty() || token == null) return;
        int at = token.indexOf('@');
        if (at > 0 && at + 1 < token.length()) {
            String grid = gridToken(token.substring(at + 1));
            if (!grid.isEmpty()) d.grid = grid;
        }
    }

    /** The token as an upper-case grid, or "" when it is not one. */
    private static String gridToken(String token) {
        String t = stripPunctuation(token);
        if (GRID6.matcher(t).matches()) return t.toUpperCase(Locale.US);
        // 4-character grids only in the upper-case form radios
        // send; lower-case would match too many ordinary words.
        if (GRID4.matcher(t).matches()) return t;
        return "";
    }

    private static String stripPunctuation(String token) {
        if (token == null) return "";
        int start = 0, end = token.length();
        while (start < end && ".,;:!?()[]".indexOf(token.charAt(start)) >= 0) start++;
        while (end > start && ".,;:!?()[]".indexOf(token.charAt(end - 1)) >= 0) end--;
        return token.substring(start, end);
    }

    private static String join(List<String> tokens) {
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString();
    }
}
