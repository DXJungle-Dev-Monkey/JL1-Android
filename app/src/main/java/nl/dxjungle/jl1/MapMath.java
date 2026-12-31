// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.util.Locale;

/**
 * Offline station-map maths (v0.2.42-test, DX Jungle —
 * dxjungle.nl): a local equirectangular projection for the
 * 🌍 tab. No map tiles, no internet — the map is drawn from
 * the positions stations actually sent (GPS coordinates, or
 * a Maidenhead grid centre marked ≈). Pure functions,
 * host-tested; StationMapView only paints what this returns.
 */
public final class MapMath {

    private MapMath() { }

    /** Kilometres per degree of latitude (mean). */
    public static final double KM_PER_DEG_LAT = 111.19;

    /**
     * Project lat/lon to canvas pixels around a centre.
     * Longitude degrees shrink by cos(centre latitude), so
     * shapes stay honest at Dutch latitudes. Returns {x, y}.
     */
    public static double[] project(double lat, double lon,
                                   double centreLat,
                                   double centreLon,
                                   double pxPerDegLat,
                                   double widthPx,
                                   double heightPx) {
        double dLon = wrapLon(lon - centreLon);
        double x = widthPx / 2.0 + dLon
                * Math.cos(Math.toRadians(clampLat(centreLat)))
                * pxPerDegLat;
        double y = heightPx / 2.0
                - (lat - centreLat) * pxPerDegLat;
        return new double[]{x, y};
    }

    /** Inverse of {@link #project}: pixels back to {lat, lon}. */
    public static double[] unproject(double x, double y,
                                     double centreLat,
                                     double centreLon,
                                     double pxPerDegLat,
                                     double widthPx,
                                     double heightPx) {
        double lat = centreLat
                - (y - heightPx / 2.0) / pxPerDegLat;
        double cos = Math.cos(
                Math.toRadians(clampLat(centreLat)));
        double lon = centreLon
                + (x - widthPx / 2.0) / (pxPerDegLat * cos);
        return new double[]{clampLat(lat), wrapLon(lon)};
    }

    /**
     * Scale (px per degree of latitude) that fits all points
     * plus the centre into the canvas with padding. A single
     * point (or none) gets a friendly neighbourhood scale
     * (~55 km tall) instead of zooming to a dot.
     */
    public static double fitScale(double[][] points,
                                  double centreLat,
                                  double centreLon,
                                  double widthPx,
                                  double heightPx,
                                  double padPx) {
        double usableW = Math.max(40.0, widthPx - 2 * padPx);
        double usableH = Math.max(40.0, heightPx - 2 * padPx);
        double cos = Math.cos(
                Math.toRadians(clampLat(centreLat)));
        double maxDLat = 0.0, maxDLon = 0.0;
        if (points != null) {
            for (double[] p : points) {
                if (p == null || p.length < 2) continue;
                maxDLat = Math.max(maxDLat,
                        Math.abs(p[0] - centreLat));
                maxDLon = Math.max(maxDLon,
                        Math.abs(wrapLon(p[1] - centreLon)));
            }
        }
        // At least ~0.08° each way (~9 km) so one station
        // nearby still shows some map around it, without
        // the old 0.25° floor zooming a local station out
        // to a dot (field feedback 2026-12-31).
        maxDLat = Math.max(maxDLat, 0.08);
        maxDLon = Math.max(maxDLon, 0.08);
        double scaleH = usableH / (2.0 * maxDLat);
        double scaleW = usableW / (2.0 * maxDLon * cos);
        return Math.min(scaleH, scaleW);
    }

    /**
     * Default map centre (v0.2.44-test): own position in
     * the middle when known; otherwise the centroid of
     * the plotted stations so fit shows them all; the
     * Netherlands fallback only when nothing is known.
     * Returns {lat, lon}.
     */
    public static double[] fitCentre(double[][] points,
                                     boolean ownKnown,
                                     double ownLat,
                                     double ownLon) {
        if (ownKnown) return new double[]{ownLat, ownLon};
        double lat = 0, lon = 0;
        int n = 0;
        if (points != null) {
            for (double[] pt : points) {
                if (pt == null || pt.length < 2) continue;
                lat += pt[0];
                lon += pt[1];
                n++;
            }
        }
        if (n == 0) return new double[]{52.1, 5.1};
        return new double[]{lat / n, lon / n};
    }

    /** Marker distance label: "≈12 km" / "3.4 km". */
    public static String distanceLabel(double km,
                                       boolean precise) {
        String d;
        if (precise && km < 1.0) {
            d = Math.round(km * 100.0) * 10 + " m";
        } else if (precise && km < 10.0) {
            d = String.format(Locale.US, "%.1f km", km);
        } else {
            d = Math.round(km) + " km";
        }
        return (precise ? "" : "≈") + d;
    }

    /**
     * Nice range-ring radii (km) for a map whose half-height
     * spans {@code halfHeightKm}: 1/2/5 steps, at most four
     * rings, smallest first. Empty when the span is silly.
     */
    public static double[] ringRadiiKm(double halfHeightKm) {
        if (!(halfHeightKm > 0.5)) return new double[0];
        double[] steps = {1, 2, 5, 10, 20, 50, 100, 200, 500,
                1000, 2000, 5000};
        java.util.List<Double> rings =
                new java.util.ArrayList<>();
        for (double step : steps) {
            if (step <= halfHeightKm) rings.add(step);
        }
        int from = Math.max(0, rings.size() - 4);
        double[] out = new double[rings.size() - from];
        for (int i = from; i < rings.size(); i++) {
            out[i - from] = rings.get(i);
        }
        return out;
    }

    /** Lat/lon grid-line step (degrees) for a scale. */
    public static double gridStepDeg(double pxPerDegLat) {
        double[] steps = {0.05, 0.1, 0.25, 0.5, 1, 2, 5, 10,
                20, 45};
        for (double step : steps) {
            if (step * pxPerDegLat >= 56.0) return step;
        }
        return 45.0;
    }

    /**
     * "≈12 km · 073° ENE" — distance plus serious heading,
     * ≈ when either end is only a grid centre.
     */
    public static String distanceHeading(double km,
                                         double bearingDeg,
                                         boolean precise) {
        String dist = Distance.format(km, bearingDeg, precise);
        int deg = (int) Math.round(
                ((bearingDeg % 360.0) + 360.0) % 360.0) % 360;
        // Distance.format ends with "· ENE"; insert degrees.
        int dot = dist.lastIndexOf('·');
        if (dot < 0) return dist;
        return dist.substring(0, dot).trim() + " · "
                + String.format(Locale.US, "%03d°", deg)
                + dist.substring(dot + 1);
    }

    /** Empty-map tap actions (v0.2.46-test immersive UI). */
    public static final int TAP_TOGGLE_CHROME = 0;
    public static final int TAP_CLOSE_DETAIL = 1;

    /**
     * What a tap on empty map does: close the station
     * detail card first when one is open, otherwise toggle
     * the overlay chrome (controls/info boxes) on/off.
     * Marker taps always open the detail and show chrome.
     */
    public static int emptyTapAction(boolean detailOpen) {
        return detailOpen ? TAP_CLOSE_DETAIL
                : TAP_TOGGLE_CHROME;
    }

    /** Chrome visibility after an empty-map tap. */
    public static boolean chromeAfterEmptyTap(
            boolean chromeVisible, boolean detailOpen) {
        return detailOpen ? chromeVisible : !chromeVisible;
    }

    /** "Heard on map" needs a real heard position. */
    public static boolean heardOnMapEnabled(boolean hasPos) {
        return hasPos;
    }

    /**
     * Centre for focusing one heard station (v0.2.47-test):
     * midpoint of station and own position when own is
     * known, so both stay in frame; the station itself
     * otherwise. Returns {lat, lon}.
     */
    public static double[] focusCentre(double stationLat,
                                       double stationLon,
                                       boolean ownKnown,
                                       double ownLat,
                                       double ownLon) {
        if (!ownKnown) {
            return new double[]{stationLat, stationLon};
        }
        double dLon = wrapLon(stationLon - ownLon);
        return new double[]{(stationLat + ownLat) / 2.0,
                wrapLon(ownLon + dLon / 2.0)};
    }

    static double clampLat(double lat) {
        return Math.max(-85.0, Math.min(85.0, lat));
    }

    static double wrapLon(double lon) {
        double wrapped = ((lon + 540.0) % 360.0) - 180.0;
        return wrapped == -180.0 && lon > 0 ? 180.0 : wrapped;
    }
}
