// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Legacy text repeat ("RP") parsing + dedup matching
 * (v0.2.25). By DX Jungle — dxjungle.nl (Dev-Monkey).
 *
 * <p>Before the ext-trailer relay headers (Jl1Ext) existed,
 * repeaters re-sent a heard message as plain chat text:
 *
 * <pre>
 *   RP -- PD1XYZ-7: QRV VOICE JO22NC
 *   RP: PD1XYZ: QRV VOICE
 *   RP PD1XYZ-7: QRV VOICE
 *   [RP] PD1XYZ-7 &gt; 19XX01-7: hello
 *   RPT de PD1XYZ: hello
 * </pre>
 *
 * Originator rule: the origin (full CALL-SSID identity) is
 * the station the repeat is plotted on — station list, chat
 * peer, distance, PSK Reporter spot — never the repeater
 * (frame sender), which appears only in the ↻ relay details.
 * The repeater becomes a station in its own right only
 * through its own HELLO beacon / CQ / chat. Origin matching
 * against the original bubble is same-operator tolerant
 * (origin PD1XYZ matches a bubble sent as PD1XYZ-7 and vice
 * versa), while stations/chats stay separate per SSID.
 *
 * The frame sender is the repeater, the identity after RP is
 * the origin, and the rest is the original text. Showing that
 * as a fresh bubble from the repeater duplicates the original
 * (or the operator's own sent message) and rings the unread
 * bell for old news. Instead the app matches it against the
 * existing bubble on origin + normalised text and marks that
 * bubble with ↻ + who repeated it and how often. Only when
 * the original was never heard does the repeat become a
 * bubble of its own — attributed to the origin, marked ↻.
 *
 * <p>Parsing is deliberately strict so ordinary chat that
 * merely starts with the letters RP is never mangled: the RP
 * marker must stand alone, the origin must be callsign-shaped
 * (letters + a digit, e.g. PD1XYZ or 19XX01, optionally
 * identity@name), and a colon (or " -- " / " - ") must
 * separate origin from text. Nested repeats
 * ("RP -- 19XX01: RP -- PD1XYZ: text") unwrap to the innermost
 * origin, counting the layers.
 *
 * <p>Pure Java 8, no Android imports, unit-tested.
 */
public final class RpRepeat {

    /**
     * RP marker + origin + separator. Groups: 1 origin,
     * 2 optional directed destination, 3 inner text.
     * The marker alternatives cover the shapes repeaters in
     * the field actually send; the separator after the origin
     * is required (colon, or dash form without destination).
     */
    private static final Pattern RP = Pattern.compile(
            "^(?:\\[\\s*)?(?:RP|RPT)(?:\\s*\\])?"
                    + "(?:\\s*--|\\s*-|\\s*:)?\\s+"
                    + "(?:de\\s+|from\\s+)?"
                    + "([A-Za-z0-9/]{2,16}(?:-[0-9]{1,2})?"
                    + "(?:@[A-Za-z0-9_.-]{1,20})?)"
                    + "(?:\\s+[A-Ra-r]{2}[0-9]{2}(?:[A-Xa-x]{2})?)?"
                    + "(?:\\s*>\\s*([A-Za-z0-9/]{2,16}"
                    + "(?:-[0-9]{1,2})?"
                    + "(?:@[A-Za-z0-9_.-]{1,20})?))?"
                    + "\\s*(?::|--)\\s*(.+)$",
            Pattern.DOTALL);

    /** Same, colon directly after RP with no space: "RP:PD1XYZ: x". */
    private static final Pattern RP_TIGHT = Pattern.compile(
            "^RP:\\s*"
                    + "([A-Za-z0-9/]{2,16}(?:-[0-9]{1,2})?"
                    + "(?:@[A-Za-z0-9_.-]{1,20})?)"
                    + "\\s*:\\s*(.+)$",
            Pattern.DOTALL);

    /**
     * Firmware event-log relay annotation (v0.2.27): the radio
     * strips the ext trailer and appends "[via CALL-1 h1]" to
     * the logged text, so the Bluetooth path sees no trailer
     * object — only this suffix. Groups: 1 inner text,
     * 2 relay identity, 3 optional hop count.
     */
    private static final Pattern VIA_ANNOTATION = Pattern.compile(
            "^(.+?)\\s*\\[\\s*via\\s+"
                    + "([A-Za-z0-9/]{2,16}(?:-[0-9]{1,2})?"
                    + "(?:@[A-Za-z0-9_.-]{1,20})?)"
                    + "(?:\\s+h([0-9]{1,3}))?\\s*\\]\\s*$",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private RpRepeat() {
    }

    /** One parsed legacy repeat. */
    public static final class Parsed {
        /** Original sender identity (upper case). */
        public String origin = "";
        /** Directed destination inside the repeat, or "". */
        public String dst = "";
        /** Original message text (RP wrapper stripped). */
        public String text = "";
        /** Repeater identity (the frame sender), or "". */
        public String via = "";
        /** RP layers unwrapped (1 = single repeat). */
        public int layers = 1;
        /** Relay hop count from "[via X h1]", 0 = unknown. */
        public int hop;

        /** Bubble sub-line for this repeat. */
        public String label() {
            return "↻" + (via.isEmpty() ? "" : " via " + via)
                    + (hop > 0 ? " h" + hop : "");
        }

        /** Via text for the bubble label, hop included. */
        public String viaLabel() {
            return via + (hop > 0 ? " h" + hop : "");
        }
    }

    /**
     * Parse {@code text} as a legacy RP repeat sent by
     * {@code sender} (the repeater), or null when it is not
     * one. The origin must be callsign-shaped and differ from
     * a plain word; a repeat of one's own text by oneself
     * still parses (via == origin) so the caller can mark the
     * own bubble instead of duplicating it.
     */
    public static Parsed parse(String text, String sender) {
        if (text == null) return null;
        String body = text.trim();
        // The acoustic CQ path prefixes "CQ: "; a repeated CQ
        // keeps that shape in the inner text, handled below by
        // normalisation, but an outer "CQ: RP -- ..." wrapper
        // is stripped here so the RP marker is found.
        if (body.regionMatches(true, 0, "CQ:", 0, 3)) {
            String rest = body.substring(3).trim();
            if (looksLikeRp(rest)) body = rest;
        }
        Parsed parsed = parseOnce(body, sender);
        if (parsed == null) return null;
        // Unwrap nested repeats to the innermost origin.
        int layers = 1;
        Parsed inner = parseOnce(parsed.text, parsed.origin);
        while (inner != null && layers < 4) {
            layers++;
            parsed.origin = inner.origin;
            if (parsed.dst.isEmpty()) parsed.dst = inner.dst;
            parsed.text = inner.text;
            inner = parseOnce(parsed.text, parsed.origin);
        }
        parsed.layers = layers;
        return parsed;
    }

    /**
     * Parse the firmware's "[via CALL-1 h1]" event-log suffix
     * (Bluetooth path): {@code sender} is the preserved origin
     * identity, the annotation names the relay. Null when the
     * text carries no such suffix or the relay is not a valid
     * callsign-shaped identity. Field bug 2026-12-26: without
     * this, an own message repeated by the home station landed
     * as a separate left bubble "text GRID [via CALL-1 h1]"
     * instead of a ↻ on the original own bubble.
     */
    public static Parsed parseVia(String text, String sender) {
        if (text == null || sender == null) return null;
        Matcher m = VIA_ANNOTATION.matcher(text.trim());
        if (!m.matches()) return null;
        String inner = m.group(1).trim();
        String via = Jl1Protocol.normalizeIdentity(m.group(2));
        String origin = Jl1Protocol.normalizeIdentity(sender);
        if (inner.isEmpty() || via.isEmpty() || origin.isEmpty()
                || !isCallsignLike(via)
                || Jl1Protocol.isBroadcastIdentity(via)) {
            return null;
        }
        Parsed parsed = new Parsed();
        parsed.origin = origin;
        parsed.text = inner;
        parsed.via = via;
        parsed.hop = m.group(3) == null ? 0
                : Integer.parseInt(m.group(3));
        parsed.layers = Math.max(1, parsed.hop);
        return parsed;
    }

    /** Text with a trailing "[via X hN]" annotation removed. */
    public static String stripVia(String text) {
        if (text == null) return "";
        Matcher m = VIA_ANNOTATION.matcher(text.trim());
        return m.matches() ? m.group(1).trim() : text;
    }

    private static boolean looksLikeRp(String text) {
        String t = text.trim().toUpperCase(Locale.US);
        return t.startsWith("RP ") || t.startsWith("RP:")
                || t.startsWith("RP-") || t.startsWith("[RP]")
                || t.startsWith("RPT ");
    }

    private static Parsed parseOnce(String body, String sender) {
        Matcher m = RP.matcher(body);
        String origin;
        String dst = "";
        String inner;
        if (m.matches()) {
            origin = m.group(1);
            dst = m.group(2) == null ? "" : m.group(2);
            inner = m.group(3);
        } else {
            Matcher tight = RP_TIGHT.matcher(body);
            if (!tight.matches()) return null;
            origin = tight.group(1);
            inner = tight.group(2);
        }
        if (!isCallsignLike(origin) || inner == null
                || inner.trim().isEmpty()) {
            return null;
        }
        String normalizedOrigin =
                Jl1Protocol.normalizeIdentity(origin);
        if (normalizedOrigin.isEmpty()
                || Jl1Protocol.isBroadcastIdentity(
                        normalizedOrigin)) {
            return null;
        }
        String normalizedDst = dst.isEmpty() ? ""
                : Jl1Protocol.normalizeIdentity(dst);
        if (!dst.isEmpty() && normalizedDst.isEmpty()) {
            return null; // e.g. SSID above 15: not a repeat
        }
        Parsed parsed = new Parsed();
        parsed.origin = normalizedOrigin;
        parsed.dst = normalizedDst;
        parsed.text = inner.trim();
        parsed.via = sender == null ? ""
                : Jl1Protocol.normalizeIdentity(sender);
        return parsed;
    }

    /** Letters + a digit (PD1XYZ-7, 19XX01); plain words fail.
     *  The SSID is not part of the shape check. */
    static boolean isCallsignLike(String identity) {
        String call = ChatRouting.baseCallsignOf(identity);
        if (call.length() < 3 || call.length() > 16) return false;
        boolean letter = false;
        boolean digit = false;
        for (int i = 0; i < call.length(); i++) {
            char c = call.charAt(i);
            if (c >= 'A' && c <= 'Z') letter = true;
            else if (c >= '0' && c <= '9') digit = true;
            else if (c != '/') return false;
        }
        return letter && digit;
    }

    /**
     * Normalised text for origin+text matching: system info
     * (callsign/grid/GPS, CQ wrapper) stripped the same way
     * bubbles are cleaned, case folded, whitespace collapsed,
     * edge punctuation dropped. Emoji and accents survive.
     */
    public static String normalize(String text, String origin) {
        String clean = MessageDisplay.cleanText(
                stripVia(text == null ? "" : text), origin, false);
        String s = clean.trim().toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ");
        // "CQ: ..." acoustic wrapper vs plain "CQ ..." inner,
        // and the radio-composed CQ frame text ("CQ CALL words
        // GRID") vs the own bubble's bare typed words: field
        // 2026-12-26, relay copy "CQ words GRID [via CALL-1 h1]"
        // landed as a separate own bubble instead of ↻ on the
        // original. Strip the CQ marker on both sides alike.
        if (s.startsWith("cq: ")) s = "cq " + s.substring(4);
        if (s.startsWith("cq ")) s = s.substring(3);
        int start = 0;
        int end = s.length();
        while (start < end
                && ".,;:!?-–— ".indexOf(s.charAt(start)) >= 0) {
            start++;
        }
        while (end > start
                && ".,;:!?-–— ".indexOf(s.charAt(end - 1)) >= 0) {
            end--;
        }
        return s.substring(start, end);
    }

    /**
     * Dedup key: origin operator + normalised text. Same
     * operator, any SSID: a repeat naming PD1XYZ dedupes
     * against the original sent as PD1XYZ-7 (stations/chats
     * themselves stay separate per SSID).
     */
    public static String dedupKey(String origin, String text) {
        return ChatRouting.baseCallsignOf(origin) + "|"
                + normalize(text, origin);
    }

    /**
     * True when a bubble (sender {@code bubbleFrom}, wire
     * {@code bubbleText}, typed {@code bubbleRawText} or null)
     * is the original of this repeat: same origin station and
     * same normalised text. The raw typed text matters for
     * own messages, whose bubble carries callsign/grid the
     * repeater may not have repeated verbatim.
     */
    public static boolean matches(Parsed parsed,
                                  String bubbleFrom,
                                  String bubbleText,
                                  String bubbleRawText) {
        if (parsed == null) return false;
        // Same operator, any SSID: the repeater may name the
        // bare call while the bubble was sent as CALL-7 (or
        // the other way round) — still the same original.
        if (!ChatRouting.sameOperator(parsed.origin, bubbleFrom)) {
            return false;
        }
        String wanted = normalize(parsed.text, parsed.origin);
        if (wanted.isEmpty()) return false;
        if (wanted.equals(normalize(bubbleText, parsed.origin))) {
            return true;
        }
        return bubbleRawText != null && !bubbleRawText.isEmpty()
                && wanted.equals(normalize(bubbleRawText,
                        parsed.origin));
    }

    /** One existing bubble as a repeat-match candidate. */
    public static final class Candidate {
        public String from = "";
        public String dst = "";
        public String text = "";
        public String rawText;
        public int msgId = -1;
        public long at;

        public Candidate(String from, String dst, String text,
                         String rawText, int msgId, long at) {
            this.from = from == null ? "" : from;
            this.dst = dst == null ? "" : dst;
            this.text = text == null ? "" : text;
            this.rawText = rawText;
            this.msgId = msgId;
            this.at = at;
        }
    }

    /** Repeat window: same for legacy RP, via and trailer. */
    public static final long REPEAT_WINDOW_MS = 30 * 60 * 1000L;

    /**
     * Destination compatibility for a repeat match
     * (v0.2.37 audit): a repeat that names a directed
     * destination must not merge into a broadcast bubble
     * with the same text, or the other way round. Unknown
     * destination on either side stays compatible (legacy
     * RP often carries none).
     */
    public static boolean dstCompatible(String repeatDst,
                                        String bubbleDst) {
        String r = repeatDst == null ? "" : repeatDst.trim();
        String b = bubbleDst == null ? "" : bubbleDst.trim();
        if (r.isEmpty() || b.isEmpty()) return true;
        boolean rBroadcast = "*".equals(r) || r.startsWith("@");
        boolean bBroadcast = "*".equals(b) || b.startsWith("@");
        if (rBroadcast || bBroadcast) {
            return rBroadcast && bBroadcast;
        }
        return ChatRouting.sameOperator(r, b);
    }

    /**
     * Index of the bubble a repeat belongs to, or -1
     * (v0.2.37): exact msgId wins over any text match —
     * two passes, so a newer same-text bubble cannot steal
     * the repeat of an older exact-id bubble — and the id
     * pass still requires origin, destination and text to
     * agree, so an id collision cannot merge unrelated
     * bubbles. Text pass: newest origin+text+dst match
     * inside the window, so a genuinely re-sent identical
     * text keeps its own bubble and its repeat merges
     * there; a repeat older than the window is a new
     * message, not a merge into history.
     */
    public static int findIndex(java.util.List<Candidate> bubbles,
                                Parsed parsed, long now,
                                int msgId) {
        return findIndex(bubbles, parsed, now, msgId, -1);
    }

    /**
     * As {@link #findIndex(List, Parsed, long, int)}, but
     * never matching the bubble at {@code excludeIndex}:
     * a long log message whose head already became a bubble
     * and whose continuation part completes the relay text
     * must merge into the original, not into itself
     * (field 2026-12-28).
     */
    public static int findIndex(java.util.List<Candidate> bubbles,
                                Parsed parsed, long now,
                                int msgId, int excludeIndex) {
        if (bubbles == null || parsed == null) return -1;
        if (msgId > 0) {
            for (int i = bubbles.size() - 1; i >= 0; i--) {
                if (i == excludeIndex) continue;
                Candidate c = bubbles.get(i);
                if (c.msgId == msgId
                        && dstCompatible(parsed.dst, c.dst)
                        && matches(parsed, c.from, c.text,
                                c.rawText)) {
                    return i;
                }
            }
        }
        for (int i = bubbles.size() - 1; i >= 0; i--) {
            if (i == excludeIndex) continue;
            Candidate c = bubbles.get(i);
            if (now - c.at <= REPEAT_WINDOW_MS
                    && dstCompatible(parsed.dst, c.dst)
                    && matches(parsed, c.from, c.text,
                            c.rawText)) {
                return i;
            }
        }
        return -1;
    }
}
