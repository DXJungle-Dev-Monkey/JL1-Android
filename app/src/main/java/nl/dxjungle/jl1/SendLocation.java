package nl.dxjungle.jl1;

import java.util.Locale;

/**
 * Send location, the same convention as the Monkey Talkie 950 Pro
 * (MENU 0 4 7 7) and the JL1 protocol: Off (the default — a location is
 * never sent without this choice), Grid, or Grid+GPS. The Maidenhead
 * grid is what we send, appended to the message text
 * ({@code CQ PD1XYZ JO22NC}, {@code PD1XYZ QRV VOICE JO22NC});
 * GPS coordinates are an optional extra after the square, 4 decimals
 * ({@code CQ PD1XYZ JO22NC 52.0907N 5.1214E}), only with a fix.
 * Pure functions, unit-tested; the phone position itself comes from
 * Android's LocationManager in MainActivity.
 */
public final class SendLocation {
    public enum Mode {
        OFF("Off"), GRID("Grid"), GRID_GPS("Grid+GPS");
        public final String label;
        Mode(String label) { this.label = label; }
        public static Mode fromOrdinal(int ordinal) {
            Mode[] all = values();
            return ordinal >= 0 && ordinal < all.length ? all[ordinal] : OFF;
        }
    }

    /** Fresh-install callsign until the user sets their own. */
    public static final String DEFAULT_CALLSIGN = "NOCALL";

    /** A phone fix older than this no longer counts as a fix. */
    public static final long MAX_FIX_AGE_MS = 10 * 60 * 1000L;

    /**
     * The grid we send/report, and where it came from. An explicitly
     * saved manual grid always wins — the user typed it, so it is the
     * truth until they clear it. The phone position is the fallback
     * when no manual grid is saved. (Before v0.2.5 the phone fix won,
     * so saving a manual grid appeared to do nothing.)
     */
    public static String effectiveGrid(String manualGrid, boolean hasPhoneFix,
                                       double phoneLat, double phoneLon) {
        String manual = manualGrid == null ? "" : manualGrid.trim();
        if (!manual.isEmpty()) return manual;
        return hasPhoneFix ? maidenhead(phoneLat, phoneLon) : "";
    }

    /** "manual", "phone" or "" — shown next to the grid in Settings. */
    public static String gridSource(String manualGrid, boolean hasPhoneFix,
                                    double phoneLat, double phoneLon) {
        if (manualGrid != null && !manualGrid.trim().isEmpty()) return "manual";
        return hasPhoneFix && !maidenhead(phoneLat, phoneLon).isEmpty()
                ? "phone" : "";
    }

    /** Last-known locations can be hours old; only fresh fixes count. */
    public static boolean isFreshFix(long fixTimeMs, long nowMs) {
        return fixTimeMs > 0 && nowMs - fixTimeMs <= MAX_FIX_AGE_MS
                && fixTimeMs - nowMs <= MAX_FIX_AGE_MS;
    }

    private SendLocation() { }

    public static boolean isNoCall(String call) {
        return call != null && DEFAULT_CALLSIGN.equalsIgnoreCase(call.trim());
    }

    /** 6-character Maidenhead locator, capitals, as the radio sends it. */
    public static String maidenhead(double lat, double lon) {
        if (Double.isNaN(lat) || Double.isNaN(lon)
                || lat < -90 || lat > 90 || lon < -180 || lon > 180) return "";
        double lo = lon + 180.0;
        double la = lat + 90.0;
        if (lo >= 360.0) lo = 359.999999;
        if (la >= 180.0) la = 179.999999;
        char[] g = new char[6];
        g[0] = (char) ('A' + (int) (lo / 20.0));
        g[1] = (char) ('A' + (int) (la / 10.0));
        g[2] = (char) ('0' + (int) ((lo % 20.0) / 2.0));
        g[3] = (char) ('0' + (int) (la % 10.0));
        g[4] = (char) ('A' + (int) (((lo % 2.0) / (5.0 / 60.0))));
        g[5] = (char) ('A' + (int) (((la % 1.0) / (2.5 / 60.0))));
        return new String(g);
    }

    /** Coordinates as the radio appends them: 52.0907N 5.1214E. */
    public static String formatCoordinates(double lat, double lon) {
        return String.format(Locale.US, "%.4f%s %.4f%s",
                Math.abs(lat), lat >= 0 ? "N" : "S",
                Math.abs(lon), lon >= 0 ? "E" : "W");
    }

    /**
     * Append the chosen location to outgoing message text. Grid comes
     * first and is the primary value; coordinates only follow in
     * Grid+GPS mode with a phone fix. Without a grid nothing is
     * appended; without a fix Grid+GPS sends just the grid.
     */
    public static String appendLocation(String text, Mode mode, String grid,
                                        boolean hasFix, double lat, double lon) {
        if (mode == null || mode == Mode.OFF) return text;
        String g = grid == null ? "" : grid.trim().toUpperCase(Locale.US);
        if (g.isEmpty()) return text;
        StringBuilder sb = new StringBuilder(text);
        if (sb.length() > 0) sb.append(' ');
        sb.append(g);
        if (mode == Mode.GRID_GPS && hasFix) {
            sb.append(' ').append(formatCoordinates(lat, lon));
        }
        return sb.toString();
    }
}
