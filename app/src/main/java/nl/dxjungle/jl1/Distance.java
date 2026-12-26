package nl.dxjungle.jl1;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Distance from the user to a heard station, from the location the
 * station sent with its message. Same convention as the Monkey Talkie
 * and this app's own Send location: a Maidenhead grid appended to the
 * message text ({@code CQ PD1XYZ-7 JO22NC}), optionally followed by GPS
 * coordinates ({@code CQ PD1XYZ-7 JO22NC 52.0907N 5.1214E}), or in
 * the readable prefix of an encrypted message
 * ({@code PD1XYZ-7 JO22NC <words>}). The callsign may carry an
 * APRS SSID (-7 handheld); the grid plotted is the originator's,
 * also when the message arrived via a repeater.
 *
 * Pure functions, unit-tested. A grid is only precise to a few
 * kilometres (a 6-character square is roughly 5 x 6 km), so grid-based
 * distances are rounded to whole kilometres and marked with "≈";
 * GPS coordinates may be shown more precisely.
 */
public final class Distance {
    private static final Pattern GRID6 =
            Pattern.compile("^[A-R]{2}[0-9]{2}[A-X]{2}$", Pattern.CASE_INSENSITIVE);
    private static final Pattern GRID4 =
            Pattern.compile("^[A-R]{2}[0-9]{2}$");
    private static final Pattern LAT =
            Pattern.compile("^([0-9]{1,2}(?:\\.[0-9]+)?)([NS])$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LON =
            Pattern.compile("^([0-9]{1,3}(?:\\.[0-9]+)?)([EW])$", Pattern.CASE_INSENSITIVE);
    private static final String[] COMPASS = {
            "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
    };

    /** A location parsed from message text (or a station grid). */
    public static final class Parsed {
        public final double lat, lon;
        /** True for GPS coordinates, false for a grid square centre. */
        public final boolean precise;
        /** The grid as sent, upper case, or "" for coordinates only. */
        public final String grid;

        Parsed(double lat, double lon, boolean precise, String grid) {
            this.lat = lat;
            this.lon = lon;
            this.precise = precise;
            this.grid = grid;
        }
    }

    private Distance() { }

    /**
     * Parse the location appended to a message, if any. The location
     * sits at the end of the text (that is where Send location and the
     * Monkey Talkie put it), so only the trailing tokens are read:
     * "[grid] latN lonE" or just "grid". That keeps ordinary words
     * that happen to look like a 4-character grid from matching.
     * Returns null when the message carries no location.
     */
    public static Parsed parse(String text) {
        if (text == null) return null;
        String[] tokens = text.trim().split("\\s+");
        if (tokens.length == 0) return null;
        // GPS coordinates as the last two tokens win over the grid.
        if (tokens.length >= 2) {
            Double lat = coordinate(tokens[tokens.length - 2], LAT, 90.0);
            Double lon = coordinate(tokens[tokens.length - 1], LON, 180.0);
            if (lat != null && lon != null) {
                String grid = tokens.length >= 3 ? gridToken(tokens[tokens.length - 3]) : "";
                return new Parsed(lat, lon, true, grid);
            }
        }
        String grid = gridToken(tokens[tokens.length - 1]);
        if (!grid.isEmpty()) {
            double[] centre = gridCentre(grid);
            if (centre != null) return new Parsed(centre[0], centre[1], false, grid);
        }
        return parsePrefix(tokens);
    }

    /**
     * Location in the readable prefix: "CQ|HELLO [DE]
     * CALL[-SSID] grid [latN lonE] words...", or the bare
     * encrypted-message prefix on its own, "CALL[-SSID] grid
     * [latN lonE]" with nothing after it. A grid-like word
     * mid-sentence ("PD1XYZ JO22NC IS HOME") deliberately
     * does not match: only the documented prefix shapes do.
     * The callsign token must be callsign-shaped (letters +
     * a digit, valid SSID).
     */
    private static Parsed parsePrefix(String[] tokens) {
        int at = 0;
        if (tokens.length >= 3
                && ("CQ".equalsIgnoreCase(stripPunctuation(tokens[0]))
                        || "HELLO".equalsIgnoreCase(
                                stripPunctuation(tokens[0])))) {
            at = 1;
            if (tokens.length >= 4
                    && "DE".equalsIgnoreCase(
                            stripPunctuation(tokens[at]))) {
                at++;
            }
        }
        if (tokens.length < at + 2
                || !isCallsignToken(tokens[at])) return null;
        if (at == 0 && tokens.length > at + 2
                && !(tokens.length == at + 4
                        && coordinate(tokens[at + 2], LAT, 90.0)
                                != null
                        && coordinate(tokens[at + 3], LON, 180.0)
                                != null)) {
            return null; // bare prefix only, no trailing words
        }
        String grid = gridToken(tokens[at + 1]);
        if (grid.isEmpty()) return null;
        // Optional GPS pair right after the grid.
        if (tokens.length >= at + 4) {
            Double lat = coordinate(tokens[at + 2], LAT, 90.0);
            Double lon = coordinate(tokens[at + 3], LON, 180.0);
            if (lat != null && lon != null) {
                return new Parsed(lat, lon, true, grid);
            }
        }
        double[] centre = gridCentre(grid);
        return centre == null ? null
                : new Parsed(centre[0], centre[1], false, grid);
    }

    /** Callsign-shaped token, APRS SSID allowed (PD1XYZ-7). */
    private static boolean isCallsignToken(String token) {
        String t = stripPunctuation(token);
        String station = Jl1Protocol.identityCallsign(t);
        if (station.isEmpty()) return false;
        String base = Jl1Protocol.baseCallsign(t);
        if (base.length() < 3 || base.length() > 12) return false;
        boolean letter = false, digit = false;
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c >= 'A' && c <= 'Z') letter = true;
            else if (c >= '0' && c <= '9') digit = true;
            else if (c != '/') return false;
        }
        return letter && digit;
    }

    /** Parse a bare station grid (HELLO payload, Stations list). */
    public static Parsed parseGrid(String grid) {
        if (grid == null) return null;
        String g = gridToken(grid.trim());
        if (g.isEmpty()) return null;
        double[] centre = gridCentre(g);
        return centre == null ? null : new Parsed(centre[0], centre[1], false, g);
    }

    /** The token as an upper-case grid, or "" when it is not one. */
    private static String gridToken(String token) {
        String t = stripPunctuation(token);
        if (GRID6.matcher(t).matches()) return t.toUpperCase(Locale.US);
        // 4-character grids only in the upper-case form radios send;
        // lower-case would match too many ordinary words.
        if (GRID4.matcher(t).matches()) return t;
        return "";
    }

    private static String stripPunctuation(String token) {
        int start = 0, end = token.length();
        while (start < end && ".,;:!?()[]".indexOf(token.charAt(start)) >= 0) start++;
        while (end > start && ".,;:!?()[]".indexOf(token.charAt(end - 1)) >= 0) end--;
        return token.substring(start, end);
    }

    private static Double coordinate(String token, Pattern pattern, double limit) {
        java.util.regex.Matcher m = pattern.matcher(stripPunctuation(token));
        if (!m.matches()) return null;
        double value = Double.parseDouble(m.group(1));
        if (value > limit) return null;
        String hemisphere = m.group(2).toUpperCase(Locale.US);
        if (hemisphere.equals("S") || hemisphere.equals("W")) value = -value;
        return value;
    }

    /** Centre of a 4- or 6-character Maidenhead square: {lat, lon}. */
    public static double[] gridCentre(String grid) {
        if (grid == null) return null;
        String g = grid.trim().toUpperCase(Locale.US);
        if (!GRID6.matcher(g).matches() && !GRID4.matcher(g).matches()) return null;
        double lon = -180.0 + (g.charAt(0) - 'A') * 20.0 + (g.charAt(2) - '0') * 2.0;
        double lat = -90.0 + (g.charAt(1) - 'A') * 10.0 + (g.charAt(3) - '0') * 1.0;
        if (g.length() == 6) {
            lon += (g.charAt(4) - 'A') * (5.0 / 60.0) + (2.5 / 60.0);
            lat += (g.charAt(5) - 'A') * (2.5 / 60.0) + (1.25 / 60.0);
        } else {
            lon += 1.0;
            lat += 0.5;
        }
        return new double[]{lat, lon};
    }

    /** Great-circle distance in kilometres. */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double earthKm = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earthKm * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Initial bearing in degrees, 0 = north, clockwise. */
    public static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    public static String compass(double bearingDeg) {
        int index = (int) Math.round(bearingDeg / 22.5) % 16;
        return COMPASS[index];
    }

    /**
     * "12.4 km · NE" for GPS, "≈12 km · NE" for a grid. Rounding
     * matches the precision of the location we were given.
     */
    public static String format(double km, double bearingDeg, boolean precise) {
        String distance;
        if (precise && km < 1.0) {
            distance = Math.round(km * 100.0) * 10 + " m";
        } else if (precise && km < 10.0) {
            distance = String.format(Locale.US, "%.1f km", km);
        } else {
            distance = Math.round(km) + " km";
        }
        return (precise ? "" : "≈") + distance + " · " + compass(bearingDeg);
    }

    /**
     * The label to show with a message/station, or "" when either side
     * has no known position — then nothing is shown at all.
     *
     * @param heard     parsed location from the message, may be null
     * @param ownKnown  whether the user's own position is known
     * @param ownPrecise true for a phone fix, false for a manual grid
     */
    public static String label(Parsed heard, boolean ownKnown,
                               double ownLat, double ownLon, boolean ownPrecise) {
        if (heard == null || !ownKnown) return "";
        double km = distanceKm(ownLat, ownLon, heard.lat, heard.lon);
        double bearing = bearingDeg(ownLat, ownLon, heard.lat, heard.lon);
        return format(km, bearing, heard.precise && ownPrecise);
    }
}
