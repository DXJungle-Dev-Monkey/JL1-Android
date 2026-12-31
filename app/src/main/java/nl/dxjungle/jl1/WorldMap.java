// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * Rough offline world map (v0.2.46-test, DX Jungle —
 * dxjungle.nl): hand-simplified continent polygons in
 * {lon, lat} degrees, embedded in code so the 🌍 tab
 * needs no tiles and no internet. Deliberately coarse —
 * "roughly where am I", not navigation. StationMapView
 * projects these with the exact same MapMath projection
 * as markers, grid and range rings, so coastlines pan
 * and zoom together with everything else.
 */
public final class WorldMap {

    private WorldMap() { }

    /** Each polygon is a flat {lon, lat, lon, lat, ...}. */
    public static final double[][] POLYGONS = {
        // North + Central America
        {-168,66,-165,60,-158,58,-152,60,-140,70,-125,71,
         -115,69,-105,68,-95,69,-85,66,-80,73,-75,72,-68,66,
         -65,60,-60,52,-65,45,-70,42,-74,39,-76,35,-80,32,
         -81,26,-84,30,-89,30,-94,29,-97,26,-97,22,-94,18,
         -90,21,-87,21,-88,16,-83,9,-79,9,-83,15,-87,13,
         -92,15,-97,16,-102,18,-105,20,-110,24,-114,29,
         -117,33,-122,37,-124,42,-124,48,-130,54,-135,58,
         -145,60,-155,71,-165,68},
        // Greenland
        {-58,64,-52,60,-44,60,-40,63,-32,68,-22,70,-20,76,
         -30,82,-50,80,-58,76,-55,70},
        // South America
        {-79,9,-72,12,-64,10,-55,6,-50,0,-44,-3,-35,-8,
         -39,-13,-40,-20,-48,-26,-52,-33,-58,-39,-65,-41,
         -65,-45,-67,-50,-68,-55,-71,-54,-74,-50,-73,-44,
         -73,-37,-71,-30,-70,-20,-70,-18,-75,-15,-79,-8,
         -80,-4,-77,4},
        // Africa
        {-17,15,-16,21,-13,27,-10,31,-6,35,0,36,10,37,11,34,
         20,32,30,31,34,28,35,24,38,21,40,15,43,12,48,11,
         51,12,48,5,42,-2,40,-10,38,-18,35,-24,32,-29,26,-34,
         19,-35,17,-32,15,-27,12,-18,13,-12,9,-4,9,4,4,6,-3,5,
         -8,5,-13,8,-17,12},
        // Madagascar
        {44,-16,49,-14,50,-18,47,-24,45,-25,44,-20},
        // Europe (incl. Scandinavia, Iberia, Italy, Greece)
        {-9,37,-9,43,-2,44,-1,46,-4,48,-1,50,2,51,3,52,
         6,53.5,8,54,8,57,10,59,5,59,5,61,8,63,12,66,16,68,
         22,70,28,71,31,70,35,67,40,65,45,60,40,55,35,50,
         30,46,28,41,23,40,22,37,19,40,15,38,16,40,18,40,
         14,42,12,44,8,44,3,43,0,39,-2,37},
        // Britain + Ireland + Iceland
        {-5,50,-3,53,-5,55,-3,58,-1,57,0,53,1,51},
        {-10,52,-6,52,-6,55,-10,54},
        {-22,64,-14,64,-14,66,-22,66},
        // Asia (Arabia, India, SE Asia, Siberia, Pacific)
        {26,40,36,36,44,29,48,30,50,24,55,24,59,22,57,27,
         61,25,66,25,72,20,77,8,80,13,84,19,88,22,92,21,
         94,17,98,10,100,6,104,8,107,12,110,20,114,22,
         118,25,122,31,126,34,129,33,135,35,140,37,142,42,
         150,45,156,51,162,60,178,65,178,70,160,70,140,72,
         120,73,100,77,80,73,60,69,45,68,35,67,30,60,28,50,
         26,42},
        // Japan
        {130,31,133,34,137,35,140,36,141,40,142,44,140,44,
         139,38,136,35,132,33},
        // Indonesia / Philippines / New Guinea
        {95,5,100,0,104,-3,106,-6,102,-4,97,2},
        {109,1,113,4,117,6,119,1,116,-3,110,-3},
        {105,-6,110,-7,114,-8,114,-9,106,-8},
        {120,18,122,16,121,13,122,10,120,13},
        {131,-1,136,-2,141,-3,146,-6,150,-9,147,-9,142,-8,
         137,-7,132,-4},
        // Australia + New Zealand
        {113,-22,114,-28,115,-34,118,-35,124,-33,130,-32,
         136,-35,140,-38,145,-38,150,-37,153,-32,153,-27,
         151,-24,149,-20,146,-19,143,-15,142,-11,141,-13,
         136,-12,135,-15,132,-11,130,-13,126,-14,122,-17,
         118,-20,114,-21},
        {167,-45,172,-41,174,-37,176,-38,174,-41,169,-46},
        // Antarctica strip
        {-180,-72,-120,-73,-60,-70,0,-70,60,-68,120,-66,
         180,-70,180,-85,-180,-85},
    };

    /** True when lat/lon falls inside a land polygon. */
    public static boolean isLand(double lat, double lon) {
        for (double[] poly : POLYGONS) {
            if (inside(poly, lat, lon)) return true;
        }
        return false;
    }

    private static boolean inside(double[] poly,
                                  double lat, double lon) {
        boolean in = false;
        int n = poly.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = poly[2 * i], yi = poly[2 * i + 1];
            double xj = poly[2 * j], yj = poly[2 * j + 1];
            if ((yi > lat) != (yj > lat)
                    && lon < (xj - xi) * (lat - yi)
                            / (yj - yi) + xi) {
                in = !in;
            }
        }
        return in;
    }

    /** Total polygon vertices (compactness guard). */
    public static int vertexCount() {
        int n = 0;
        for (double[] poly : POLYGONS) n += poly.length / 2;
        return n;
    }
}
