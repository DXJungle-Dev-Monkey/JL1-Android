package nl.dxjungle.jl1;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * App-side estimate of the composed on-air text length, mirroring
 * the Monkey Talkie firmware compose path (jl1_compose /
 * jl1_queue_enc) so the composer can warn and block before the
 * radio refuses. Plain: "<identity> <words>[ <location>]" in one
 * 64-byte fragment; the location is dropped whole when it does not
 * fit (words never cut), and only identity+words over 64 refuses.
 * A broadcast CQ token comes off (frame kind carries it).
 * ENC: readable prefix + encrypted words, payload cap 120
 * (1 + prefix + 12 nonce + words + 16 tag), location leaves the
 * prefix first when it does not fit. Audio mode composes in the
 * app: words + location, location always appended, cap 64.
 * Pure functions, unit-tested. Byte counts are UTF-8: an emoji
 * counts 4, an accented letter 2.
 */
public final class ComposeLength {
    public static final int MAX_PLAIN = 64;
    public static final int MAX_ENC_PAYLOAD = 120;

    public static final class Result {
        /** Composed bytes that would go on air (ENC: payload). */
        public int composed;
        public int limit;
        /** Bytes over the limit; 0 when it fits. */
        public int over;
        /** Location chosen but dropped for room (still sent). */
        public boolean locationDropped;

        public boolean fits() { return over == 0; }

        public String counter() { return composed + "/" + limit; }

        /** Clear refusal for the composer, "" when it fits. */
        public String refusal() {
            if (fits()) return "";
            return "Not sent — " + over + " byte"
                    + (over == 1 ? "" : "s") + " too long ("
                    + composed + "/" + limit
                    + " incl. callsign/location; an emoji counts "
                    + "as 4, an accented letter as 2). "
                    + "Shorten it and resend.";
        }
    }

    private ComposeLength() { }

    public static int utf8Bytes(String s) {
        return s == null ? 0
                : s.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String trimSpaces(String s) {
        if (s == null) return "";
        int a = 0, b = s.length();
        while (a < b && s.charAt(a) == ' ') a++;
        while (b > a && s.charAt(b - 1) == ' ') b--;
        return s.substring(a, b);
    }

    /** Body after the firmware's CQ-token / identity-prefix strip. */
    private static String body(String identity, String words,
                               boolean broadcast, boolean[] cqOut) {
        String text = trimSpaces(words);
        boolean cq = false;
        if (broadcast && text.length() >= 2
                && text.substring(0, 2).equalsIgnoreCase("CQ")
                && (text.length() == 2 || text.charAt(2) == ' ')) {
            cq = true;
            text = trimSpaces(text.substring(2));
        }
        if (cqOut != null) cqOut[0] = cq;
        String ident = identity == null ? "" : identity.trim();
        if (!ident.isEmpty() && leadsWith(text, ident)) {
            text = trimSpaces(text.substring(ident.length()));
        } else if (!ident.isEmpty()) {
            // Older app's bare-callsign prefix is replaced, not doubled.
            int dash = ident.indexOf('-');
            if (dash > 0) {
                String bare = ident.substring(0, dash);
                if (leadsWith(text, bare)) {
                    text = trimSpaces(text.substring(bare.length()));
                }
            }
        }
        return text;
    }

    private static boolean leadsWith(String text, String token) {
        return text.equals(token) || text.startsWith(token + " ");
    }

    /**
     * Monkey Talkie BT mode. {@code location} is the suffix the
     * radio would append ("JO22NC"; GPS only on beacons, so
     * normal messages never carry coordinates),
     * or null/"" for Off / no position known.
     */
    public static Result radio(String identity, String words,
                               boolean broadcast, String location,
                               boolean encOn) {
        boolean[] cq = new boolean[1];
        String body = body(identity, words, broadcast, cq);
        String ident = identity == null ? "" : identity.trim();
        String loc = location == null ? "" : location.trim();
        Result r = new Result();
        if (encOn) {
            r.limit = MAX_ENC_PAYLOAD;
            String prefix = (cq[0] ? "CQ " : "") + ident;
            int wordsBytes = utf8Bytes(body);
            int withLoc = 1 + utf8Bytes(prefix)
                    + (loc.isEmpty() ? 0 : 1 + utf8Bytes(loc))
                    + 1 + 12 + wordsBytes + 16;
            if (!loc.isEmpty() && withLoc > r.limit) {
                r.locationDropped = true;
                r.composed = withLoc - 1 - utf8Bytes(loc);
            } else {
                r.composed = withLoc;
            }
        } else {
            r.limit = MAX_PLAIN;
            int core = utf8Bytes(ident)
                    + (body.isEmpty() ? 0 : 1 + utf8Bytes(body));
            if (!loc.isEmpty() && core + 1 + utf8Bytes(loc) <= r.limit) {
                r.composed = core + 1 + utf8Bytes(loc);
            } else {
                r.composed = core;
                r.locationDropped = !loc.isEmpty() && core <= r.limit;
            }
        }
        r.over = Math.max(0, r.composed - r.limit);
        return r;
    }

    /**
     * Audio mode plain: the app sends words + appended location
     * (never dropped), one 64-byte fragment.
     */
    public static Result audio(String words, String location) {
        String body = trimSpaces(words);
        String loc = location == null ? "" : location.trim();
        Result r = new Result();
        r.limit = MAX_PLAIN;
        r.composed = utf8Bytes(body)
                + (loc.isEmpty() || body.isEmpty()
                        ? 0 : 1 + utf8Bytes(loc));
        r.over = Math.max(0, r.composed - r.limit);
        return r;
    }

    /**
     * Location suffix for a loc mode, radio STATUS values.
     * GPS coordinates only ride on beacons (user decision
     * 2026-12-26, saves bytes): normal chat/directed/CQ count
     * identity+words+grid only, even in Grid+GPS mode.
     */
    public static String locationSuffix(int locMode, String grid,
                                        boolean hasPos,
                                        double lat, double lon) {
        return locationSuffix(locMode, grid, hasPos, lat, lon, false);
    }

    public static String locationSuffix(int locMode, String grid,
                                        boolean hasPos,
                                        double lat, double lon,
                                        boolean beacon) {
        if (locMode <= 0 || grid == null || grid.trim().isEmpty()) {
            return "";
        }
        String g = grid.trim().toUpperCase(Locale.US);
        if (beacon && locMode >= 2 && hasPos) {
            return g + " " + SendLocation.formatCoordinates(lat, lon);
        }
        return g;
    }
}
